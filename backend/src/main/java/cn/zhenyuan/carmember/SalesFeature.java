package cn.zhenyuan.carmember;

import tools.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.util.*;
import static cn.zhenyuan.carmember.Inputs.*;
import static cn.zhenyuan.carmember.ApiProblem.require;

/**
 * 商品订单创建、结算、库存扣减、售后和奖励计算模块。
 *
 * <p>所有金额字段以人民币分为单位。钱包/现金订单在本地结算；微信、支付宝等
 * 外部收单订单只由对应渠道服务确认最终支付或退款状态。</p>
 */
@Component
class SalesFeature implements Feature {
    private final JdbcTemplate db;
    SalesFeature(JdbcTemplate db){this.db=db;}
    public String module(){return "sales";}
    /** 执行到店买单、下单、结算、取消和售后状态流转。 */
    public void execute(String key,Accounts.Actor actor,JsonNode n) {
        if(key.equals("inStore")) {
            String store=str(n,"storeId",40),sale=Accounts.id("O");int due=num(n,"amountFen",1,9999999);
            row(db,"SELECT id FROM stores WHERE id=? AND active=1",store);
            db.update("INSERT INTO sales(id,member_id,actor_id,store_id,state,total_fen,created_at) VALUES(?,?,?,?,'held',?,?)",sale,actor.id(),actor.id(),store,due,now());
            db.update("INSERT INTO store_charges VALUES(?,?)",sale,"到店扫码买单");return;
        }
        if(key.equals("order") || key.equals("hold")) {create(actor,n);return;}
        String id=str(n,"saleId",40);
        var sale=row(db,"SELECT * FROM sales WHERE id=?",id);
        String owner=sale.get("member_id").toString(),state=sale.get("state").toString();
        if(actor.role().equals("member")) require(actor.id().equals(owner),"请选择本人的订单");
        var lines=db.queryForList("SELECT * FROM sale_lines WHERE sale_id=?",id);
        switch(key) {
            case "cancel" -> {require(state.equals("held"),"仅可取消待结算订单");db.update("UPDATE sales SET state='canceled' WHERE id=?",id);}
            case "checkout","pay" -> settle(id,owner,state,sale,lines,actor,n);
            case "refund" -> {
                require(state.equals("paid"),"仅已支付订单可申请售后");
                db.update("UPDATE sales SET state='refund_pending' WHERE id=?",id);
                ContactFeature.notify(db,owner,"已收到售后申请","订单 "+id);
            }
            case "review" -> {
                require(state.equals("refund_pending"),"订单未申请售后");
                boolean approve=choice(n,"decision","approve","reject").equals("approve");
                if(approve) {
                    require(!Set.of("wechat","alipay","wx-mini").contains(sale.get("tender")),"请使用渠道退款，成功后自动退库存");
                    reverseRewards(id,owner);
                    if("wallet".equals(sale.get("tender"))) WalletFeature.post(db,owner,"balance",((Number)sale.get("paid_fen")).longValue(),"订单退款",id);
                    for(var line:lines) db.update("UPDATE goods SET stock=stock+? WHERE id=?",line.get("quantity"),line.get("goods_id"));
                    if(sale.get("voucher_id")!=null) {
                        db.update("UPDATE vouchers SET remaining=remaining+? WHERE id=?",sale.get("voucher_used"),sale.get("voucher_id"));
                        voucherLog(sale.get("voucher_id").toString(),actor.id(),"sale_refund",((Number)sale.get("voucher_used")).intValue());
                    }
                }
                db.update("UPDATE sales SET state=? WHERE id=?",approve?"refunded":"paid",id);
                ContactFeature.notify(db,owner,"售后处理结果",approve?"已同意退款":"已驳回申请");
            }
            default -> throw new ApiProblem(400,"未知订单操作");
        }
    }
    /** 创建待结算销售单和商品明细，返回销售单编号。 */
    String create(Accounts.Actor actor,JsonNode n) {
        boolean self=actor.role().equals("member"); String owner=self?actor.id():str(n,"memberId",40);
        member(db,owner);String store=str(n,"storeId",40);row(db,"SELECT id FROM stores WHERE id=? AND active=1",store);
        String address=null,aid=n.path("addressId").asString("").strip();
        if(!aid.isEmpty()) {var a=row(db,"SELECT * FROM addresses WHERE id=? AND member_id=?",aid,owner);address=a.get("recipient")+" "+a.get("mobile")+" "+a.get("address");}
        String sale=Accounts.id("O");
        db.update("INSERT INTO sales(id,member_id,actor_id,store_id,state,total_fen,created_at,shipping_address) VALUES(?,?,?,?,'held',0,?,?)",sale,owner,actor.id(),store,now(),address);
        String[] items=str(n,"items",5000).split("[,，\\n]");require(items.length<=50,"每单最多 50 项");
        long total=0;Set<String> ids=new HashSet<>();
        for(String pair:items) {
            String[] parts=pair.strip().split("\\*",-1);
            require(parts.length==2 && parts[1].matches("[1-9][0-9]{0,2}") && ids.add(parts[0]),"商品格式为 商品编号*数量，每个商品一行");
            int count=Integer.parseInt(parts[1]);var g=row(db,"SELECT * FROM goods WHERE id=? AND active=1",parts[0]);
            require(((Number)g.get("stock")).intValue()>=count,"商品库存不足");int price=((Number)g.get("price_fen")).intValue();
            total+=(long)price*count;
            db.update("INSERT INTO sale_lines VALUES(?,?,?,?,?,?)",Accounts.id("I"),sale,parts[0],g.get("name"),price,count);
        }
        var rates=db.queryForList("SELECT g.discount_percent FROM grades g JOIN member_details m ON g.id=m.grade_id WHERE m.member_id=? AND g.active=1",Integer.class,owner);
        long due=total*(rates.isEmpty()?100:rates.get(0))/100;
        if(!self) due-=num(n,"discountFen",0,(int)Math.min(Integer.MAX_VALUE,due));
        db.update("UPDATE sales SET total_fen=? WHERE id=?",due,sale);
        return sale;
    }
    private void settle(String id,String owner,String state,Map<String,Object> sale,List<Map<String,Object>> lines,Accounts.Actor actor,JsonNode n) {
        require(state.equals("held"),"订单已结算或已取消");
        String tender=actor.role().equals("member")?"wallet":choice(n,"tender","cash","wallet");
        long due=((Number)sale.get("total_fen")).longValue();
        String voucher=n.path("voucherId").asString("").strip();int used=0;
        if(!voucher.isEmpty()) {
            var v=row(db,"SELECT * FROM vouchers WHERE id=? AND member_id=? AND state='active' AND expires_at>? AND remaining>0",voucher,owner,now());
            require(!v.get("kind").equals("punch") && due>0,"计次券请在核销台使用");
            int balance=((Number)v.get("remaining")).intValue();
            used=v.get("kind").equals("discount")?balance:(int)Math.min(balance,due);
            due=Math.max(0,due-used);
            db.update("UPDATE vouchers SET remaining=remaining-? WHERE id=?",used,voucher);voucherLog(voucher,actor.id(),"sale",used);
        }
        if(tender.equals("wallet")) WalletFeature.post(db,owner,"balance",-due,"商品结算",id);
        for(var line:lines) changed(db.update("UPDATE goods SET stock=stock-? WHERE id=? AND active=1 AND stock>=?",line.get("quantity"),line.get("goods_id"),line.get("quantity")));
        db.update("UPDATE sales SET state='paid',paid_fen=?,tender=?,voucher_id=?,voucher_used=? WHERE id=?",due,tender,voucher.isEmpty()?null:voucher,used,id);
        rewards(id,owner,due);
        ContactFeature.notify(db,owner,"订单已结算","订单 "+id);
    }
    /** 冲回订单支付时发放的积分奖励。 */
    void reverseRewards(String id,String owner){
        var rewards=db.queryForList("SELECT points FROM earnings WHERE sale_id=?",Long.class,id);
                    if(!rewards.isEmpty() && rewards.get(0)>0)
                        db.update("INSERT INTO ledger VALUES(?,?,?,?,?,?,?)",Accounts.id("L"),owner,"points",-rewards.get(0),"退款冲回赠送积分",id,now());
    }
    /** 按会员等级和推荐关系记录积分及佣金结果。 */
    void rewards(String id,String owner,long due){
        var grades=db.queryForList("SELECT g.points_factor FROM grades g JOIN member_details m ON m.grade_id=g.id WHERE m.member_id=? AND g.active=1",Integer.class,owner);
        long points=(due/100)*(grades.isEmpty()?0:grades.get(0));
        if(points>0) db.update("INSERT INTO ledger VALUES(?,?,?,?,?,?,?)",Accounts.id("L"),owner,"points",points,"消费赠送",id,now());
        var refs=db.queryForList("SELECT referrer_id FROM referrals WHERE member_id=?",String.class,owner);
        int rate=db.queryForObject("SELECT COALESCE(MAX(percent_value),0) FROM commission_rules WHERE active=1 AND NOT EXISTS(SELECT 1 FROM module_switch WHERE module_id='commission' AND enabled=0)",Integer.class);
        String ref=refs.isEmpty()?null:refs.get(0);
        db.update("INSERT INTO earnings VALUES(?,?,?,?,?)",id,owner,points,ref,ref==null?0:due*rate/100);
    }
    private void voucherLog(String id,String actor,String action,int amount) {
        db.update("INSERT INTO voucher_log VALUES(?,?,?,?,?,?,?)",Accounts.id("L"),id,actor,null,action,amount,now());
    }
}

