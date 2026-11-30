package cn.zhenyuan.carmember;
import tools.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.time.*;
import static cn.zhenyuan.carmember.Inputs.*;
import static cn.zhenyuan.carmember.ApiProblem.require;

/** 签到、入会礼、邀请关系和沉睡会员召回模块。 */
@Component
class MarketingFeature implements Feature {
    private final JdbcTemplate db;
    MarketingFeature(JdbcTemplate db){this.db=db;}
    public String module(){return "marketing";}
    /** 执行营销活动并防止重复奖励、自邀请和邀请关系成环。 */
    public void execute(String key,Accounts.Actor actor,JsonNode n) {
        String campaign=str(n,"campaignId",40);
        var c=row(db,"SELECT * FROM campaigns WHERE id=? AND active=1",campaign);
        String kind=c.get("kind").toString(); int points=((Number)c.get("reward_points")).intValue();
        switch(key) {
            case "join" -> {
                require(kind.equals("signin") || kind.equals("welcome"),"请选择签到或入会礼");
                String event=kind.equals("signin")?LocalDate.now(ZoneId.of("Asia/Shanghai")).toString():"welcome";
                reward(campaign,actor.id(),event,points);
            }
            case "refer" -> {
                require(kind.equals("referral"),"请选择邀请活动");
                String ref=str(n,"referrer",40);require(!ref.equals(actor.id()),"不能邀请自己");member(db,ref);
                require(db.queryForObject("SELECT COUNT(*) FROM referrals WHERE member_id=?",Integer.class,actor.id())==0,"已登记邀请人");
                String next=ref;
                while(next!=null) {
                    require(!actor.id().equals(next),"邀请关系不能形成循环");
                    var parents=db.queryForList("SELECT referrer_id FROM referrals WHERE member_id=?",String.class,next);
                    next=parents.isEmpty()?null:parents.get(0);
                }
                db.update("INSERT INTO referrals VALUES(?,?,?)",actor.id(),ref,now()); reward(campaign,ref,actor.id(),points);
            }
            case "wake" -> {
                require(kind.equals("wake"),"请选择召回活动");long cutoff=now()-86400000L*num(n,"days",1,3650);
                var ids=db.queryForList("SELECT a.id FROM accounts a WHERE a.roleName='member' AND NOT EXISTS(SELECT 1 FROM sales s WHERE s.member_id=a.id AND s.created_at>?) AND NOT EXISTS(SELECT 1 FROM workorders w WHERE w.memberId=a.id AND w.createdAt>?) AND NOT EXISTS(SELECT 1 FROM campaign_log l WHERE l.member_id=a.id AND l.campaign_id=?) AND NOT EXISTS(SELECT 1 FROM member_details d WHERE d.member_id=a.id AND d.enabled=0) ORDER BY a.id LIMIT 200",String.class,cutoff,cutoff,campaign);
                for(String id:ids){reward(campaign,id,"wake",points);ContactFeature.notify(db,id,"门店活动",c.get("name").toString());}
            }
            default -> throw new ApiProblem(400,"未知活动操作");
        }
    }
    /** 写入唯一活动事件并通过积分流水发放奖励。 */
    private void reward(String campaign,String member,String event,int points) {
        String id=Accounts.id("L");
        db.update("INSERT INTO campaign_log VALUES(?,?,?,?,?)",id,campaign,member,event,now());
        WalletFeature.post(db,member,"points",points,"营销活动奖励",id);
    }
}

