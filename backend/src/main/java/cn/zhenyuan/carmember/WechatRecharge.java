package cn.zhenyuan.carmember;

import tools.jackson.databind.JsonNode;
import com.wechat.pay.java.core.notification.NotificationParser;
import com.wechat.pay.java.core.notification.RequestParam;
import com.wechat.pay.java.service.payments.jsapi.JsapiServiceExtension;
import com.wechat.pay.java.service.payments.jsapi.model.*;
import com.wechat.pay.java.service.payments.model.Transaction;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static cn.zhenyuan.carmember.ApiProblem.require;
import static cn.zhenyuan.carmember.Inputs.*;

/** 微信充值与小程序订单支付的本地账本，负责所有权、金额和重复入账检查。 */
@Service
class RechargeBooks {
    private final JdbcTemplate db; private final Accounts accounts; private final CounterBooks counter;
    RechargeBooks(JdbcTemplate db,Accounts accounts,CounterBooks counter){this.db=db;this.accounts=accounts;this.counter=counter;}
    /** 以“会员 + 请求编号”派生交易号，幂等预留充值记录。 */
    @Transactional public Map<String,Object> reserve(String header,JsonNode n) {
        accounts.lockShop();var me=accounts.resolve(header);me.allow("member");int amount=num(n,"amount",1,9999999);
        String id=Accounts.hash(me.id()+"/"+str(n,"requestId",80)).substring(0,32);
        var old=db.queryForList("SELECT * FROM wx_recharges WHERE id=?",id);
        String plan=n.path("planId").asString("").strip();
        if(old.isEmpty()) {db.update("INSERT INTO wx_recharges(id,member_id,amount_fen,state,created_at) VALUES(?,?,?,'pending',?)",id,me.id(),amount,now());
            if(!plan.isEmpty()){
                var offer=row(db,"SELECT bonus_fen FROM recharge_plans WHERE id=? AND active=1 AND amount_fen=?",plan,amount);
                db.update("INSERT INTO recharge_bonus VALUES(?,?,?)",id,plan,offer.get("bonus_fen"));
            }
        } else {
            var saved=db.queryForList("SELECT plan_id FROM recharge_bonus WHERE trade_no=?",String.class,id);
            require(plan.equals(saved.isEmpty()?"":saved.get(0)),"充值方案已变化");
        }
        var rec=owned(header,id);require(((Number)rec.get("amount_fen")).intValue()==amount,"同一请求的金额已变化");return rec;
    }
    /** 查询当前会员拥有的充值记录。 */
    Map<String,Object> owned(String header,String id) {
        var me=accounts.resolve(header);me.allow("member");
        return row(db,"SELECT r.*,a.openId FROM wx_recharges r JOIN accounts a ON a.id=r.member_id WHERE r.id=? AND r.member_id=?",id,me.id());
    }
    /** 为当前会员的销售单预留库存并切换到微信待支付状态。 */
    @Transactional public Map<String,Object> sale(String h,String id) {
        accounts.lockShop();var me=accounts.resolve(h);me.allow("member");
        var s=row(db,"SELECT s.*,a.openId FROM sales s JOIN accounts a ON a.id=s.member_id WHERE s.id=? AND s.member_id=?",id,me.id());
        String trade=Accounts.hash("wx-sale/"+id).substring(0,32);
        if("held".equals(s.get("state"))){
            long amount=((Number)s.get("total_fen")).longValue(); require(amount>0 && amount<=Integer.MAX_VALUE,"该金额不支持微信支付");
            for(var line:db.queryForList("SELECT goods_id,quantity FROM sale_lines WHERE sale_id=?",id))
                changed(db.update("UPDATE goods SET stock=stock-? WHERE id=? AND active=1 AND stock>=?",line.get("quantity"),line.get("goods_id"),line.get("quantity")));
            db.update("INSERT INTO counter_payments(sale_id,channel_name) VALUES(?,'wx-mini')",id);
            db.update("INSERT INTO wx_sale_ids VALUES(?,?)",trade,id);
            db.update("UPDATE sales SET state='charging',tender='wx-mini' WHERE id=?",id);
        } else require("wx-mini".equals(s.get("tender")) && Set.of("charging","paid").contains(s.get("state")),"请选择待微信支付订单");
        return Map.of("id",trade,"openId",s.get("openId"),"amount_fen",s.get("total_fen"),"state",s.get("state"));
    }
    Map<String,Object> ownedSale(String h,String id) {
        var me=accounts.resolve(h);me.allow("member");
        return row(db,"SELECT s.state,x.trade_no AS id FROM wx_sale_ids x JOIN sales s ON s.id=x.sale_id WHERE s.id=? AND s.member_id=?",id,me.id());
    }
    /** 关闭交易；销售单恢复库存，充值单标记关闭。 */
    @Transactional public void closed(String trade) {
        accounts.lockShop();
        var r=db.queryForList("SELECT x.sale_id,s.total_fen FROM wx_sale_ids x JOIN sales s ON s.id=x.sale_id WHERE x.trade_no=?",trade);
        if(!r.isEmpty()){var n=tools.jackson.databind.json.JsonMapper.builder().build().createObjectNode();n.put("orderId",r.get(0).get("sale_id").toString()).put("currency","CNY").put("amountFen",((Number)r.get(0).get("total_fen")).longValue()).put("status","declined");counter.apply(n.get("orderId").asString(),n);}
        else db.update("UPDATE wx_recharges SET state='closed' WHERE id=? AND state='pending'",trade);
    }
    /**
     * 核对 AppID、商户号、付款人、币种和金额后幂等入账。
     */
    @Transactional public void credit(Transaction tx,String app,String merchant) {
        accounts.lockShop();
        require(app.equals(tx.getAppid()) && merchant.equals(tx.getMchid()) && tx.getTradeState()==Transaction.TradeStateEnum.SUCCESS,"支付信息不匹配");
        var online=db.queryForList("SELECT x.sale_id,a.openId FROM wx_sale_ids x JOIN sales s ON s.id=x.sale_id JOIN accounts a ON a.id=s.member_id WHERE x.trade_no=?",tx.getOutTradeNo());
        if(!online.isEmpty()){
            var o=online.get(0);require(tx.getPayer()!=null && o.get("openId").equals(tx.getPayer().getOpenid()) && tx.getAmount()!=null,"付款人不匹配");
            var n=tools.jackson.databind.json.JsonMapper.builder().build().createObjectNode().put("orderId",o.get("sale_id").toString()).put("currency",tx.getAmount().getCurrency()).put("amountFen",tx.getAmount().getTotal().intValue()).put("status","paid").put("transactionId",tx.getTransactionId());
            counter.apply(o.get("sale_id").toString(),n);return;
        }
        var r=row(db,"SELECT r.*,a.openId FROM wx_recharges r JOIN accounts a ON a.id=r.member_id WHERE r.id=?",tx.getOutTradeNo());
        require(tx.getAmount()!=null && "CNY".equals(tx.getAmount().getCurrency()) && ((Number)r.get("amount_fen")).intValue()==tx.getAmount().getTotal() &&
          tx.getPayer()!=null && r.get("openId").equals(tx.getPayer().getOpenid()),"支付金额或付款人不匹配");
        if("paid".equals(r.get("state"))){require(tx.getTransactionId().equals(r.get("transaction_id")),"支付流水不匹配");return;}
        db.update("UPDATE wx_recharges SET state='paid',transaction_id=? WHERE id=?",tx.getTransactionId(),tx.getOutTradeNo());
        db.update("INSERT INTO ledger VALUES(?,?,?,?,?,?,?)",Accounts.id("L"),r.get("member_id"),"balance",r.get("amount_fen"),"微信充值",tx.getOutTradeNo(),now());
        for(int bonus:db.queryForList("SELECT amount_fen FROM recharge_bonus WHERE trade_no=?",Integer.class,tx.getOutTradeNo())) {
            if(bonus>0)db.update("INSERT INTO ledger VALUES(?,?,?,?,?,?,?)",Accounts.id("L"),r.get("member_id"),"balance",bonus,"充值赠额",tx.getOutTradeNo(),now());
        }
    }
}

/** 会员微信预支付、主动查单、关闭订单和支付回调接口。 */
@RestController
@RequestMapping("/api")
class WechatRecharge {
    private final Environment env; private final RechargeBooks books; private final WechatGateway payments; private JsapiServiceExtension gateway; private NotificationParser parser;
    WechatRecharge(Environment env,RechargeBooks books,WechatGateway payments) {this.env=env;this.books=books;this.payments=payments;}
    private String cfg(String k){String v=env.getProperty(k,"");if(v.isBlank())throw new ApiProblem(503,"门店尚未开通微信支付");return v;}
    private synchronized void configure(){gateway=payments.payments();parser=payments.parser();}
    /** 创建会员钱包充值预支付单。 */
    @PostMapping("/member/recharge") Object start(@RequestHeader("Authorization") String h,@RequestBody JsonNode n) {
        configure();String url=cfg("WX_PAY_NOTIFY_URL");require(url.startsWith("https://"),"请配置 HTTPS 回调地址");
        return prepay(books.reserve(h,n),url,"汽车会员钱包充值");
    }
    /** 创建汽车用品销售单的小程序预支付单。 */
    @PostMapping("/member/wx-sale/{saleId}") Object paySale(@RequestHeader("Authorization") String h,@PathVariable String saleId) {
        configure();String url=cfg("WX_PAY_NOTIFY_URL");require(url.startsWith("https://"),"请配置 HTTPS 回调地址");
        return prepay(books.sale(h,saleId),url,"汽车用品订单");
    }
    private Object prepay(Map<String,Object> book,String url,String description){
        String id=book.get("id").toString();
        if("paid".equals(book.get("state")))return Map.of("id",id,"paid",true);
        var req=new PrepayRequest();req.setAppid(cfg("WX_APP_ID"));req.setMchid(cfg("WX_PAY_MCH_ID"));req.setNotifyUrl(url);
        req.setDescription(description);req.setOutTradeNo(id);
        var amount=new Amount();amount.setCurrency("CNY");amount.setTotal(((Number)book.get("amount_fen")).intValue());req.setAmount(amount);
        var payer=new Payer();payer.setOpenid(book.get("openId").toString());req.setPayer(payer);
        var pay=gateway.prepayWithRequestPayment(req);
        return Map.of("id",id,"payment",Map.of("timeStamp",pay.getTimeStamp(),"nonceStr",pay.getNonceStr(),"package",pay.getPackageVal(),"signType",pay.getSignType(),"paySign",pay.getPaySign()));
    }
    /** 查询充值支付结果，仅允许交易所属会员调用。 */
    @PostMapping("/member/recharge/{id}/sync") Object sync(@RequestHeader("Authorization") String h,@PathVariable String id) {
        var r=books.owned(h,id);if("paid".equals(r.get("state")))return Map.of("paid",true);
        return query(id);
    }
    /** 查询销售单微信支付结果，仅允许订单所属会员调用。 */
    @PostMapping("/member/wx-sale/{saleId}/sync") Object syncSale(@RequestHeader("Authorization") String h,@PathVariable String saleId) {
        var r=books.ownedSale(h,saleId);if("paid".equals(r.get("state")))return Map.of("paid",true);
        return query(r.get("id").toString());
    }
    /** 关闭当前会员尚未支付的销售单交易。 */
    @PostMapping("/member/wx-sale/{saleId}/close") Object cancelSale(@RequestHeader("Authorization") String h,@PathVariable String saleId) {
        var r=books.ownedSale(h,saleId);require("charging".equals(r.get("state")),"订单不在待支付状态");
        configure();String trade=r.get("id").toString();var close=new CloseOrderRequest();close.setOutTradeNo(trade);close.setMchid(cfg("WX_PAY_MCH_ID"));
        gateway.closeOrder(close);books.closed(trade);return Map.of("ok",true);
    }
    private Object query(String id) {
        configure();var req=new QueryOrderByOutTradeNoRequest();req.setOutTradeNo(id);req.setMchid(cfg("WX_PAY_MCH_ID"));
        var result=gateway.queryOrderByOutTradeNo(req);boolean paid=result.getTradeState()==Transaction.TradeStateEnum.SUCCESS;
        if(paid)books.credit(result,cfg("WX_APP_ID"),cfg("WX_PAY_MCH_ID"));else if(Set.of("CLOSED","REVOKED","PAYERROR").contains(result.getTradeState().name()))books.closed(id);return Map.of("paid",paid,"state",result.getTradeState().name());
    }
    /** 验签并处理五分钟时效内的微信支付通知。 */
    @PostMapping("/payments/wechat/notify")
    ResponseEntity<Void> callback(@RequestHeader("Wechatpay-Serial") String serial,@RequestHeader("Wechatpay-Timestamp") String timestamp,
        @RequestHeader("Wechatpay-Nonce") String nonce,@RequestHeader("Wechatpay-Signature") String signature,@RequestBody String body) {
        configure();long time;try{time=Long.parseLong(timestamp);}catch(NumberFormatException e){throw new ApiProblem(400,"支付通知时间无效");}
        require(Math.abs(System.currentTimeMillis()/1000-time)<=300,"通知时间过期");
        var request=new RequestParam.Builder().serialNumber(serial).timestamp(timestamp).nonce(nonce).signature(signature).body(body).build();
        var tx=parser.parse(request,Transaction.class);books.credit(tx,cfg("WX_APP_ID"),cfg("WX_PAY_MCH_ID"));return ResponseEntity.noContent().build();
    }
}

