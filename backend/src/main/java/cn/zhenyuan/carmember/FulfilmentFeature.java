package cn.zhenyuan.carmember;
import tools.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import static cn.zhenyuan.carmember.Inputs.*;
import static cn.zhenyuan.carmember.ApiProblem.require;

/** 已支付订单的发货、收货、开票和评价功能模块。 */
@Component
class FulfilmentFeature implements Feature {
    private final JdbcTemplate db;
    FulfilmentFeature(JdbcTemplate db){this.db=db;}
    public String module(){return "fulfilment";}
    /** 执行履约动作，并对会员请求强制校验订单所有权。 */
    public void execute(String key,Accounts.Actor actor,JsonNode n) {
        String sale=str(n,"saleId",40);
        var order=row(db,"SELECT member_id,state FROM sales WHERE id=?",sale);String member=order.get("member_id").toString();
        require(order.get("state").equals("paid"),"订单尚未支付或正在售后");
        if(actor.role().equals("member"))require(member.equals(actor.id()),"请选择本人的订单");
        switch(key){
            case "ship" -> {
                db.update("INSERT INTO shipments VALUES(?,?,?,?,'sent')",sale,str(n,"carrier",80),str(n,"tracking",80),now());
                ContactFeature.notify(db,member,"发货通知","物流单号 "+n.path("tracking").asString());
            }
            case "receive" -> changed(db.update("UPDATE shipments SET state='received' WHERE sale_id=? AND state='sent'",sale));
            case "invoice" -> db.update("INSERT INTO invoices VALUES(?,?,?,?,'requested',NULL)",sale,member,str(n,"title",100),str(n,"taxId",80));
            case "invoiceDone" -> changed(db.update("UPDATE invoices SET state='issued',invoice_no=? WHERE sale_id=? AND state='requested'",str(n,"invoiceNo",80),sale));
            case "comment" -> {
                String goods=str(n,"goodsId",40);
                row(db,"SELECT id FROM sale_lines WHERE sale_id=? AND goods_id=?",sale,goods);
                db.update("INSERT INTO reviews VALUES(?,?,?,?,?,?,1)",Accounts.id("R"),sale,goods,member,num(n,"stars",1,5),str(n,"text",500));
            }
            default -> throw new ApiProblem(400,"未知履约操作");
        }
    }
}

