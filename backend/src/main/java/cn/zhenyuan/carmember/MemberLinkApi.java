package cn.zhenyuan.carmember;

import java.security.SecureRandom;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static cn.zhenyuan.carmember.Inputs.*;
import static cn.zhenyuan.carmember.ApiProblem.require;

/**
 * 线下会员绑定、实体卡批次生成及兑换码下载接口。
 *
 * <p>绑定流程不会自动合并两套已有资产；微信临时账号一旦产生业务数据，必须由
 * 店长人工核对。实体兑换码只以哈希形式存库，可下载操作会写入安全审计。</p>
 */
@RestController
@RequestMapping("/api")
class MemberLinkApi {
    private final Accounts accounts; private final JdbcTemplate db;
    MemberLinkApi(Accounts accounts,JdbcTemplate db){this.accounts=accounts;this.db=db;}
    /** 生成 128 位安全随机值并以十六进制表示。 */
    private static String random(){byte[] value=new byte[16];new SecureRandom().nextBytes(value);return HexFormat.of().formatHex(value);}

    /** 为尚未绑定微信的线下会员生成十分钟有效的绑定码。 */
    @Transactional @PostMapping("/manage/link-code") Object invite(@RequestHeader("Authorization") String h,@RequestBody Map<String,String> body) {
        accounts.lockShop();accounts.manage(h,"members").allow("admin");String member=body.getOrDefault("memberId","");
        Inputs.member(db,member);row(db,"SELECT id FROM accounts WHERE id=? AND openId LIKE 'offline:%'",member);
        String code=random();db.update("DELETE FROM member_claims WHERE member_id=? OR expires_at<=?",member,now());
        db.update("INSERT INTO member_claims VALUES(?,?,?)",Accounts.hash(code),member,now()+600000);
        return Map.of("code",code);
    }
    /** 将无业务数据的微信临时会员绑定到既有线下会员。 */
    @Transactional @PostMapping("/member/link") Object bind(@RequestHeader("Authorization") String h,@RequestBody Map<String,String> body) {
        accounts.lockShop();var me=accounts.resolve(h);me.allow("member");
        String target=row(db,"SELECT member_id FROM member_claims WHERE code_hash=? AND expires_at>?",Accounts.hash(body.getOrDefault("code","")),now()).get("member_id").toString();
        member(db,target);
        // 仅允许尚未开始营业操作的微信新账户绑定，避免两套资产被静默合并。
        for(String check:List.of("vehicles WHERE memberId","cards WHERE memberId","workorders WHERE memberId","vouchers WHERE member_id","ledger WHERE member_id","sales WHERE member_id","wx_recharges WHERE member_id","member_details WHERE member_id","addresses WHERE member_id","campaign_log WHERE member_id","referrals WHERE member_id","referrals WHERE referrer_id"))
            require(db.queryForObject("SELECT COUNT(*) FROM "+check+"=?",Integer.class,me.id())==0,"当前微信账号已有业务记录，请联系店长核对后办理");
        String open=db.queryForObject("SELECT openId FROM accounts WHERE id=?",String.class,me.id());
        db.update("UPDATE accounts SET openId=? WHERE id=?","linked:"+me.id(),me.id());
        changed(db.update("UPDATE accounts SET openId=? WHERE id=? AND openId LIKE 'offline:%'",open,target));
        db.update("DELETE FROM member_claims WHERE member_id=?",target);db.update("DELETE FROM sessions WHERE accountId IN (?,?)",me.id(),target);
        db.update("INSERT INTO member_details(member_id,enabled) VALUES(?,0)",me.id());
        return Map.of("token",accounts.issueSession(target));
    }
    /** 幂等生成实体卡批次并返回本次可交付的兑换码。 */
    @Transactional @PostMapping("/manage/physical") Object physical(@RequestHeader("Authorization") String h,@RequestBody tools.jackson.databind.JsonNode n) {
        accounts.lockShop();var actor=accounts.manage(h,"coupons");actor.allow("admin");String type=str(n,"typeId",40);int count=num(n,"quantity",1,100);
        String request=str(n,"requestId",80);
        var previous=db.queryForList("SELECT * FROM physical_batches WHERE actor_id=? AND request_key=?",actor.id(),request);
        if(!previous.isEmpty()) {
            var b=previous.get(0);require(type.equals(b.get("type_id")) && ((Number)b.get("quantity")).intValue()==count,"同一请求的参数已改变");
            return Map.of("batch",b.get("id"),"codes",codes(b.get("seed_key").toString(),count));
        }
        changed(db.update("UPDATE coupon_types SET stock=stock-? WHERE id=? AND active=1 AND stock>=?",count,type,count));
        String batch=Accounts.id("P"),seed=random();var codes=codes(seed,count);
        db.update("INSERT INTO physical_batches (id,actor_id,request_key,type_id,quantity,seed_key,created_at) VALUES(?,?,?,?,?,?,?)",batch,actor.id(),request,type,count,seed,now());
        for(String code:codes){db.update("INSERT INTO physical_cards(code_hash,batch_id,type_id) VALUES(?,?,?)",Accounts.hash(code),batch,type);}
        return Map.of("batch",batch,"codes",codes);
    }
    /** 从批次种子确定性派生兑换码，用于相同请求重试和受审计的重新下载。 */
    private static List<String> codes(String seed,int count){
        var codes=new ArrayList<String>();
        for(int i=0;i<count;i++)codes.add(Accounts.hash(seed+"/"+i).substring(0,32));
        return codes;
    }

    /** 重新下载指定批次兑换码，并记录安全审计事件。 */
    @Transactional @GetMapping("/manage/physical-batches/{id}/codes")
    Object download(@RequestHeader("Authorization") String h,@PathVariable String id){
        accounts.lockShop();var actor=accounts.manage(h,"coupons");actor.allow("admin");
        var batch=Inputs.row(db,"SELECT seed_key,quantity FROM physical_batches WHERE id=?",id);
        SecurityAudit.write(db,actor.id(),"coupons.download-codes",id,"管理员下载实体卡批次兑换码");
        return Map.of("batch",id,"codes",codes(batch.get("seed_key").toString(),((Number)batch.get("quantity")).intValue()));
    }
}

