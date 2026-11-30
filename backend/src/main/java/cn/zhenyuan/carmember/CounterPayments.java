package cn.zhenyuan.carmember;

import java.util.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import tools.jackson.databind.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static cn.zhenyuan.carmember.Inputs.*;
import static cn.zhenyuan.carmember.ApiProblem.require;

/**
 * 聚合收单订单账本服务。
 *
 * <p>实际扣款在签约渠道执行，本应用只在渠道返回并核对订单号、币种和金额后
 * 更新订单。支付码等敏感字段不会写入本地数据库。</p>
 */
@Service
class CounterBooks {
    private final JdbcTemplate db; private final Accounts accounts; private final SalesFeature sales;
    CounterBooks(JdbcTemplate db,Accounts accounts,SalesFeature sales){this.db=db;this.accounts=accounts;this.sales=sales;}
    /** 准备支付、查单或退款，提前锁定库存并返回渠道所需订单元数据。 */
    @Transactional public Map<String,Object> prepare(String h,String id,String action,String channel) {
        accounts.lockShop();var a=accounts.resolve(h);a.allow("admin","staff");
        require(a.role().equals("admin") || db.queryForObject("SELECT COUNT(*) FROM module_grants WHERE account_id=? AND module_id='sales' AND enabled=0",Integer.class,a.id())==0,"岗位未获授权");
        var sale=row(db,"SELECT * FROM sales WHERE id=?",id);
        if(action.equals("refund")) {
            a.allow("admin");require(Set.of("wechat","alipay").contains(sale.get("tender")),"非渠道支付订单");
            require(Set.of("refund_pending","refunding","refunded").contains(sale.get("state")),"请先申请售后");
            db.update("UPDATE sales SET state='refunding' WHERE id=? AND state='refund_pending'",id);
        } else if(action.equals("charge") && sale.get("state").equals("held")) {
            require(Set.of("wechat","alipay").contains(channel),"请选择收款渠道");
            require(((Number)sale.get("total_fen")).longValue()>0,"此订单无需渠道收款");
            require(db.queryForObject("SELECT COUNT(*) FROM counter_payments WHERE sale_id=?",Integer.class,id)==0,"此单已有支付记录");
            for(var line:db.queryForList("SELECT goods_id,quantity FROM sale_lines WHERE sale_id=?",id))
                changed(db.update("UPDATE goods SET stock=stock-? WHERE id=? AND active=1 AND stock>=?",line.get("quantity"),line.get("goods_id"),line.get("quantity")));
            db.update("INSERT INTO counter_payments(sale_id,channel_name) VALUES(?,?)",id,channel);
            db.update("UPDATE sales SET state='charging',tender=? WHERE id=?",channel,id);
        }
        return row(db,"SELECT s.id,s.total_fen,s.state,p.channel_name FROM sales s JOIN counter_payments p ON p.sale_id=s.id WHERE s.id=?",id);
    }
    /** 幂等应用渠道最终状态；金额不一致时拒绝入账。 */
    @Transactional public String apply(String id,JsonNode result) {
        accounts.lockShop();var sale=row(db,"SELECT * FROM sales WHERE id=?",id);String state=sale.get("state").toString();
        require(id.equals(result.path("orderId").asString("")) && "CNY".equals(result.path("currency").asString("")) && result.path("amountFen").isIntegralNumber() &&
           result.path("amountFen").asLong()==((Number)sale.get("total_fen")).longValue(),"渠道返回的订单或金额不一致");
        String outcome=result.path("status").asString("");
        if(state.equals("charging")&&outcome.equals("paid")) {
            String serial=str(result,"transactionId",100);
            db.update("UPDATE counter_payments SET channel_ref=? WHERE sale_id=?",serial,id);
            db.update("UPDATE sales SET state='paid',paid_fen=total_fen WHERE id=?",id);
            sales.rewards(id,sale.get("member_id").toString(),((Number)sale.get("total_fen")).longValue());
            return "paid";
        }
        if(state.equals("charging")&&outcome.equals("declined")) {
            restore(id);db.update("UPDATE sales SET state='canceled' WHERE id=?",id);return "canceled";
        }
        if(state.equals("refunding")&&outcome.equals("refunded")) {
            restore(id);sales.reverseRewards(id,sale.get("member_id").toString());
            db.update("UPDATE sales SET state='refunded' WHERE id=?",id);return "refunded";
        }
        return state;
    }
    private void restore(String id){for(var line:db.queryForList("SELECT goods_id,quantity FROM sale_lines WHERE sale_id=?",id))db.update("UPDATE goods SET stock=stock+? WHERE id=?",line.get("quantity"),line.get("goods_id"));}
}

/** 后台柜台收单网关接口，只允许调用配置的 HTTPS 渠道。 */
@RestController
@RequestMapping("/api/manage/counter")
class CounterPayments {
    private final CounterBooks books; private final Environment env; private final ObjectMapper json;
    private HttpClient client;
    private synchronized HttpClient client() {
        if(client==null)client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        return client;
    }
    CounterPayments(CounterBooks books,Environment env,ObjectMapper json){this.books=books;this.env=env;this.json=json;}
    /** 调用支付、查单或退款渠道，并用销售单编号构造幂等键。 */
    @PostMapping("/{action}") Object dispatch(@RequestHeader("Authorization") String h,@PathVariable String action,@RequestBody JsonNode n) {
        if(!env.getProperty("car.channels.counter",Boolean.class,false))throw new ApiProblem(503,"门店尚未开通柜台收单渠道");
        require(Set.of("charge","status","refund").contains(action),"收款操作无效");
        String base=env.getProperty("CAR_COUNTER_GATEWAY",""),token=env.getProperty("CAR_COUNTER_TOKEN","");
        if(!base.startsWith("https://") || token.isBlank())throw new ApiProblem(503,"尚未配置签约收单渠道");
        String id=str(n,"saleId",40),code=action.equals("charge")?str(n,"authCode",32):"";
        if(action.equals("charge"))require(code.matches("[0-9]{16,24}"),"付款码格式无效");
        var meta=books.prepare(h,id,action,n.path("channel").asString(""));
        String state=meta.get("state").toString();
        require(!action.equals("charge") || meta.get("channel_name").equals(n.path("channel").asString()),"请使用订单原支付渠道");
        if(Set.of("paid","canceled","refunded").contains(state))return Map.of("state",state);
        var payload=Map.of("orderId",id,"channel",meta.get("channel_name"),"currency","CNY","amountFen",meta.get("total_fen"),"authCode",code);
        try{
            var req=HttpRequest.newBuilder(URI.create(base.replaceAll("/+$","")+"/"+action)).timeout(Duration.ofSeconds(12))
                .header("Authorization","Bearer "+token).header("Idempotency-Key",action+"-"+id).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build();
            var res=client().send(req,HttpResponse.BodyHandlers.ofString());
            if(res.statusCode()/100!=2)throw new ApiProblem(502,"渠道未确认，请用原单查单");
            return Map.of("state",books.apply(id,json.readTree(res.body())));
        }catch(java.io.IOException e){throw new ApiProblem(502,"渠道状态待确认，请用原单查单");}
        catch(InterruptedException e){Thread.currentThread().interrupt();throw new ApiProblem(503,"收款待确认");}
    }
}

