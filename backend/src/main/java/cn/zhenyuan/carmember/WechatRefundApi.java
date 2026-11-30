package cn.zhenyuan.carmember;

import java.util.Map;
import com.wechat.pay.java.core.notification.RequestParam;
import com.wechat.pay.java.service.refund.model.*;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** 微信小程序整单原路退款账本，保证退款创建和成功结算幂等。 */
@Service
class WechatRefundBooks {
    private final JdbcTemplate db;private final Accounts accounts;private final CounterBooks counter;
    WechatRefundBooks(JdbcTemplate db,Accounts accounts,CounterBooks counter){this.db=db;this.accounts=accounts;this.counter=counter;}
    /** 管理员为已申请售后的微信订单创建或读取退款记录。 */
    @Transactional public Map<String,Object> prepare(String header,String saleId){
        accounts.lockShop();var actor=accounts.manage(header,"sales");actor.allow("admin");
        var sale=Inputs.row(db,"SELECT * FROM sales WHERE id=? FOR UPDATE",saleId);
        ApiProblem.require("wx-mini".equals(sale.get("tender")),"请选择小程序微信支付订单");
        ApiProblem.require(java.util.Set.of("refund_pending","refunding","refunded").contains(sale.get("state")),"请先处理会员售后申请");
        String trade=Inputs.row(db,"SELECT trade_no FROM wx_sale_ids WHERE sale_id=?",saleId).get("trade_no").toString();
        var old=db.queryForList("SELECT * FROM payment_refunds WHERE sale_id=?",saleId);
        if(old.isEmpty()){
            long amount=((Number)sale.get("paid_fen")).longValue();ApiProblem.require(amount>0,"订单实付金额无效");
            String id=Accounts.hash("refund/"+saleId).substring(0,32);long now=Inputs.now();
            db.update("INSERT INTO payment_refunds (id,sale_id,trade_no,amount_fen,state,actor_id,created_at,updated_at) VALUES (?,?,?,?,'created',?,?,?)",id,saleId,trade,amount,actor.id(),now,now);
            db.update("UPDATE sales SET state='refunding' WHERE id=? AND state='refund_pending'",saleId);
            SecurityAudit.write(db,actor.id(),"payment.refund-request",saleId,"小程序订单整单原路退款");
        }
        return Inputs.row(db,"SELECT * FROM payment_refunds WHERE sale_id=?",saleId);
    }
    /** 核对原交易号、币种和全额金额后应用微信退款状态。 */
    @Transactional public void apply(Refund refund){
        accounts.lockShop();
        var row=Inputs.row(db,"SELECT * FROM payment_refunds WHERE id=? FOR UPDATE",refund.getOutRefundNo());
        long amount=((Number)row.get("amount_fen")).longValue();
        ApiProblem.require(row.get("trade_no").equals(refund.getOutTradeNo()) && refund.getAmount()!=null
            && "CNY".equals(refund.getAmount().getCurrency()) && Long.valueOf(amount).equals(refund.getAmount().getRefund())
            && Long.valueOf(amount).equals(refund.getAmount().getTotal()),"退款订单或金额不匹配");
        ApiProblem.require(refund.getStatus()!=null,"微信未返回退款状态");
        String status=refund.getStatus().name();
        if("SUCCESS".equals(row.get("state")))return;
        if(status.equals("SUCCESS")){
            var result=tools.jackson.databind.json.JsonMapper.builder().build().createObjectNode()
                .put("orderId",row.get("sale_id").toString()).put("currency","CNY").put("amountFen",amount).put("status","refunded");
            counter.apply(row.get("sale_id").toString(),result);
        }
        db.update("UPDATE payment_refunds SET state=?,provider_refund_id=?,updated_at=? WHERE id=?",status,refund.getRefundId(),Inputs.now(),refund.getOutRefundNo());
    }
    /** 查询已存在的退款记录，并再次校验管理员权限。 */
    public Map<String,Object> existing(String header,String saleId){
        var actor=accounts.manage(header,"sales");actor.allow("admin");
        var rows=db.queryForList("SELECT * FROM payment_refunds WHERE sale_id=?",saleId);
        if(rows.isEmpty())throw new ApiProblem(404,"该订单尚未发起微信退款");
        return rows.get(0);
    }
}

/** 管理员微信退款、主动同步及退款回调接口。 */
@RestController
@RequestMapping("/api")
class WechatRefundApi {
    private final WechatGateway gateway;private final WechatRefundBooks books;
    WechatRefundApi(WechatGateway gateway,WechatRefundBooks books){this.gateway=gateway;this.books=books;}
    /** 创建整单退款；重复调用返回同一退款状态。 */
    @PostMapping("/manage/wechat-refunds/{saleId}")
    Object create(@RequestHeader(value="Authorization",required=false) String header,@PathVariable String saleId){
        var service=gateway.refunds();var record=books.prepare(header,saleId);
        if("SUCCESS".equals(record.get("state")))return Map.of("state","SUCCESS");
        var request=new CreateRequest();request.setOutTradeNo(record.get("trade_no").toString());
        request.setOutRefundNo(record.get("id").toString());request.setReason("会员售后整单退款");
        String notify=gateway.required("WX_PAY_NOTIFY_URL").replace("/payments/wechat/notify","/payments/wechat/refund-notify");
        ApiProblem.require(notify.startsWith("https://") && notify.endsWith("/payments/wechat/refund-notify"),"微信支付回调地址不符合系统约定");
        request.setNotifyUrl(notify);
        var amount=new AmountReq();amount.setCurrency("CNY");amount.setRefund(((Number)record.get("amount_fen")).longValue());amount.setTotal(amount.getRefund());request.setAmount(amount);
        Refund refund=service.create(request);books.apply(refund);return Map.of("state",refund.getStatus().name());
    }
    /** 主动向微信查询退款并同步本地状态。 */
    @PostMapping("/manage/wechat-refunds/{saleId}/sync")
    Object sync(@RequestHeader(value="Authorization",required=false) String header,@PathVariable String saleId){
        var record=books.existing(header,saleId);var refund=query(record.get("id").toString());return Map.of("state",refund.getStatus().name());
    }
    private Refund query(String id){var request=new QueryByOutRefundNoRequest();request.setOutRefundNo(id);Refund refund=gateway.refunds().queryByOutRefundNo(request);books.apply(refund);return refund;}
    /** 验签并处理五分钟时效内的退款通知。 */
    @PostMapping("/payments/wechat/refund-notify")
    ResponseEntity<Void> callback(@RequestHeader("Wechatpay-Serial") String serial,@RequestHeader("Wechatpay-Timestamp") String timestamp,
            @RequestHeader("Wechatpay-Nonce") String nonce,@RequestHeader("Wechatpay-Signature") String signature,@RequestBody String body){
        long time;try{time=Long.parseLong(timestamp);}catch(NumberFormatException error){throw new ApiProblem(400,"退款通知时间无效");}
        ApiProblem.require(Math.abs(System.currentTimeMillis()/1000-time)<=300,"退款通知时间过期");
        var request=new RequestParam.Builder().serialNumber(serial).timestamp(timestamp).nonce(nonce).signature(signature).body(body).build();
        var notification=gateway.parser().parse(request,RefundNotification.class);
        query(notification.getOutRefundNo());
        return ResponseEntity.noContent().build();
    }
}
