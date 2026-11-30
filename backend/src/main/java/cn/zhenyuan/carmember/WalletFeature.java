package cn.zhenyuan.carmember;

import tools.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import static cn.zhenyuan.carmember.Inputs.*;
import static cn.zhenyuan.carmember.ApiProblem.require;

/** 会员余额、积分转赠和等级购买模块。 */
@Component
class WalletFeature implements Feature {
    private final JdbcTemplate db;
    WalletFeature(JdbcTemplate db){this.db=db;}
    public String module(){return "wallet";}
    /**
     * 追加资产流水并保证汇总余额不为负；balance 的单位为分，points 为整数积分。
     */
    static void post(JdbcTemplate db,String member,String asset,long delta,String reason,String ref) {
        Inputs.member(db,member);
        long balance=db.queryForObject("SELECT COALESCE(SUM(delta),0) FROM ledger WHERE member_id=? AND asset=?",Long.class,member,asset);
        require(balance+delta>=0,"余额或积分不足");
        if(delta!=0) db.update("INSERT INTO ledger VALUES(?,?,?,?,?,?,?)",Accounts.id("L"),member,asset,delta,reason,ref,now());
    }
    /** 执行管理员调账、会员积分转赠或等级购买。 */
    public void execute(String key,Accounts.Actor actor,JsonNode n) {
        String ref=Accounts.id("T");
        switch(key) {
            case "adjust" -> post(db,str(n,"memberId",40),choice(n,"asset","balance","points"),num(n,"delta",-9999999,9999999),str(n,"reason",120),ref);
            case "transfer" -> {
                String target=str(n,"target",40); require(!target.equals(actor.id()),"请选择其他会员");
                int amount=num(n,"amount",1,999999);
                post(db,actor.id(),"points",-amount,"转出积分",ref);post(db,target,"points",amount,"收到转赠",ref);
            }
            case "upgrade" -> {
                String grade=str(n,"gradeId",40);
                var g=row(db,"SELECT price_fen FROM grades WHERE id=? AND active=1",grade);
                var current=db.queryForList("SELECT grade_id FROM member_details WHERE member_id=?",actor.id());
                require(current.isEmpty() || !grade.equals(current.get(0).get("grade_id")),"已持有该等级");
                post(db,actor.id(),"balance",-((Number)g.get("price_fen")).longValue(),"购买会员等级",ref);
                if(current.isEmpty()) db.update("INSERT INTO member_details(member_id,grade_id) VALUES(?,?)",actor.id(),grade);
                else db.update("UPDATE member_details SET grade_id=?,version=version+1 WHERE member_id=?",grade,actor.id());
            }
            default -> throw new ApiProblem(400,"未知资产操作");
        }
    }
}

