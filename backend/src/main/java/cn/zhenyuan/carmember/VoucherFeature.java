package cn.zhenyuan.carmember;

import tools.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.util.*;
import static cn.zhenyuan.carmember.Inputs.*;
import static cn.zhenyuan.carmember.ApiProblem.require;

/**
 * 卡券领取、兑换、购买、激活、转赠、核销和批次撤销模块。
 *
 * <p>卡券库存与资产流水在 PortalService 开启的同一事务中提交；实体兑换码和
 * 临时核销码只以摘要形式查询。</p>
 */
@Component
class VoucherFeature implements Feature {
    private final JdbcTemplate db;
    VoucherFeature(JdbcTemplate db){this.db=db;}
    public String module(){return "coupons";}
    /** 追加卡券生命周期日志。 */
    private void log(String id,String actor,String target,String action,int amount) {
        db.update("INSERT INTO voucher_log VALUES(?,?,?,?,?,?,?)",Accounts.id("L"),id,actor,target,action,amount,now());
    }
    /** 执行卡券生命周期动作并校验库存、归属、有效期和剩余数量。 */
    public void execute(String key,Accounts.Actor actor,JsonNode n) {
        switch(key) {
            case "issue","claim","exchange","buy" -> {
                String type=str(n,"typeId",40);
                var t=row(db,"SELECT * FROM coupon_types WHERE id=? AND active=1",type);
                String[] members=key.equals("issue")?str(n,"recipients",5000).strip().split("[,，\\s]+"):new String[]{actor.id()};
                require(members.length<=100 && new HashSet<>(Arrays.asList(members)).size()==members.length,"每次可发给 1–100 位不同的会员");
                String batch=Accounts.id("B"); int points=((Number)t.get("cost_points")).intValue(),price=((Number)t.get("price_fen")).intValue();
                if(key.equals("claim")) {
                    require(points==0 && price==0,"此券需购买或兑换");
                    require(db.queryForObject("SELECT COUNT(*) FROM vouchers WHERE member_id=? AND type_id=?",Integer.class,actor.id(),type)==0,"已领取过此券");
                }
                if(key.equals("exchange")) {require(points>0,"此券未开放积分兑换");WalletFeature.post(db,actor.id(),"points",-points,"积分兑券",batch);}
                if(key.equals("buy")) {require(price>0,"此券未开放购买");WalletFeature.post(db,actor.id(),"balance",-price,"购买卡券",batch);}
                changed(db.update("UPDATE coupon_types SET stock=stock-? WHERE id=? AND stock>=?",members.length,type,members.length));
                db.update("INSERT INTO issue_batches VALUES(?,?,?)",batch,actor.id(),now());
                int amount=((Number)t.get("amount")).intValue();
                long expiry=now()+86400000L*((Number)t.get("valid_days")).longValue();
                for(String member:members) {
                    Inputs.member(db,member);String id=Accounts.id("Q");
                    db.update("INSERT INTO vouchers VALUES(?,?,?,?,?,?,?,?,'active')",id,member,type,batch,t.get("kind"),amount,amount,expiry);
                    log(id,actor.id(),member,key,amount);
                    ContactFeature.notify(db,member,"卡券到账",t.get("name").toString());
                }
            }
            case "activate" -> {
                String hash=Accounts.hash(str(n,"code",64));var card=row(db,"SELECT * FROM physical_cards WHERE code_hash=? AND claimed_by IS NULL",hash);
                String type=card.get("type_id").toString(),batch=Accounts.id("B"),id=Accounts.id("Q");
                var t=row(db,"SELECT * FROM coupon_types WHERE id=?",type);int amount=((Number)t.get("amount")).intValue();
                db.update("INSERT INTO issue_batches VALUES(?,?,?)",batch,actor.id(),now());
                db.update("INSERT INTO vouchers VALUES(?,?,?,?,?,?,?,?,'active')",id,actor.id(),type,batch,t.get("kind"),amount,amount,now()+86400000L*((Number)t.get("valid_days")).longValue());
                db.update("UPDATE physical_cards SET claimed_by=?,voucher_id=? WHERE code_hash=?",actor.id(),id,hash);log(id,actor.id(),actor.id(),"activate",amount);
            }
            case "transfer" -> {
                String id=str(n,"voucherId",40),phone=str(n,"mobile",11);
                var target=row(db,"SELECT member_id FROM member_details WHERE mobile=? AND enabled=1",phone).get("member_id").toString();
                require(!target.equals(actor.id()),"请选择其他会员");
                changed(db.update("UPDATE vouchers SET member_id=? WHERE id=? AND member_id=? AND state='active' AND expires_at>? AND remaining=face_value",target,id,actor.id(),now()));
                db.update("DELETE FROM show_codes WHERE voucher_id=?",id);
                log(id,actor.id(),target,"transfer",0);ContactFeature.notify(db,target,"收到转赠卡券","请到我的卡券查看");
            }
            case "redeem" -> {
                String code=str(n,"code",64);var ticket=row(db,"SELECT s.*,v.kind FROM show_codes s JOIN vouchers v ON v.id=s.voucher_id WHERE s.secret_hash=? AND s.expires_at>?",Accounts.hash(code),now());
                require(ticket.get("voucher_id")!=null,"请出示卡券核销码");
                String id=ticket.get("voucher_id").toString(),kind=ticket.get("kind").toString();
                int qty=kind.equals("punch")?wholeText(n,"amount",1,9999999):yuanFen(n,"amount",1,9999999);
                changed(db.update("UPDATE vouchers SET remaining=remaining-? WHERE id=? AND member_id=? AND state='active' AND remaining>=? AND expires_at>?",qty,id,ticket.get("owner_id"),qty,now()));
                db.update("DELETE FROM show_codes WHERE voucher_id=?",id);log(id,actor.id(),null,"redeem",qty);
            }
            case "void" -> {
                String batch=str(n,"batch",40);
                var list=db.queryForList("SELECT * FROM vouchers WHERE batch_id=?",batch);require(!list.isEmpty(),"批次不存在");
                for(var v:list) {
                    String id=v.get("id").toString();
                    require(db.queryForObject("SELECT COUNT(*) FROM voucher_log WHERE voucher_id=? AND event_name<>'issue'",Integer.class,id)==0,"仅可撤销尚未使用、转赠的人工发券批次");
                    changed(db.update("UPDATE vouchers SET state='void' WHERE id=? AND state='active' AND remaining=face_value",id));
                    db.update("UPDATE coupon_types SET stock=stock+1 WHERE id=?",v.get("type_id"));log(id,actor.id(),null,"void",0);
                }
            }
            default -> throw new ApiProblem(400,"未知卡券操作");
        }
    }
}

