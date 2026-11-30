package cn.zhenyuan.carmember;

import java.time.Duration;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import tools.jackson.databind.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import static cn.zhenyuan.carmember.Inputs.*;
import static cn.zhenyuan.carmember.ApiProblem.require;

/**
 * 短信/模板消息同意、排队和可靠投递模块。
 *
 * <p>每份通知同意只消费一次。外部请求携带任务编号作为幂等键，失败最多尝试
 * 五次；渠道 Token 只放入 Authorization 请求头，不写入任务表。</p>
 */
@Component
class DeliveryFeature implements Feature {
    private final JdbcTemplate db; private final TransactionTemplate tx; private final Accounts accounts;
    private final ObjectMapper json; private final Environment env;
    private HttpClient http;
    private synchronized HttpClient http() {
        if(http==null)http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
        return http;
    }
    DeliveryFeature(JdbcTemplate db,TransactionTemplate tx,Accounts accounts,ObjectMapper json,Environment env){
        this.db=db;this.tx=tx;this.accounts=accounts;this.json=json;this.env=env;
    }
    public String module(){return "delivery";}
    /** 执行会员授权、批量入队和失败任务重试动作。 */
    public void execute(String key,Accounts.Actor a,JsonNode n) {
        switch(key) {
            case "consent" -> {
                String template=str(n,"templateId",40);
                row(db,"SELECT id FROM notify_templates WHERE id=? AND active=1",template);
                db.update("INSERT INTO notify_consents VALUES(?,?,?,?)",Accounts.id("C"),a.id(),template,now());
            }
            case "campaign" -> {
                String template=str(n,"templateId",40);String text=str(n,"text",600);
                for(String id:str(n,"recipients",5000).split("[,，\\s]+")){member(db,id);enqueue(db,id,template,text);}
            }
            case "retry" -> changed(db.update("UPDATE delivery_jobs SET state='queued',attempts=0,next_at=? WHERE id=? AND state='failed'",now(),str(n,"id",40)));
            default -> throw new ApiProblem(400,"未知通知操作");
        }
    }
    /** 在模板启用、会员已同意且存在投递地址时创建排队任务。 */
    static void enqueue(JdbcTemplate db,String member,String template,String text) {
        var t=row(db,"SELECT * FROM notify_templates WHERE id=? AND active=1",template);
        var consent=db.queryForList("SELECT id FROM notify_consents WHERE member_id=? AND template_id=? ORDER BY created_at,id LIMIT 1",String.class,member,template);
        if(consent.isEmpty())return;
        String channel=t.get("channel").toString();
        var address=channel.equals("sms")?db.queryForList("SELECT mobile FROM member_details WHERE member_id=? AND mobile IS NOT NULL",String.class,member):
            db.queryForList("SELECT openId FROM accounts WHERE id=? AND openId NOT LIKE 'offline:%'",String.class,member);
        if(address.isEmpty())return;
        db.update("DELETE FROM notify_consents WHERE id=?",consent.get(0));
        db.update("INSERT INTO delivery_jobs(id,member_id,channel,destination,template_key,body_text,state,attempts,next_at) VALUES(?,?,?,?,?,?,'queued',0,?)",Accounts.id("N"),member,channel,address.get(0),t.get("template_key"),text,now());
    }
    /** 每 15 秒领取一条到期任务并调用签约消息网关。 */
    @Scheduled(fixedDelay=15000) public void deliver() {
        if(!env.getProperty("car.channels.message",Boolean.class,false))return;
        String base=env.getProperty("CAR_MESSAGE_GATEWAY",""),secret=env.getProperty("CAR_MESSAGE_TOKEN","");
        if(!base.startsWith("https://") || secret.isBlank())return;
        Map<String,Object> job=tx.execute(s->{
            accounts.lockShop();
            var jobs=db.queryForList("SELECT * FROM delivery_jobs WHERE state IN ('queued','sending') AND next_at<=? ORDER BY next_at,id LIMIT 1",now());
            if(jobs.isEmpty())return null;var j=jobs.get(0);db.update("UPDATE delivery_jobs SET state='sending',next_at=?,attempts=attempts+1 WHERE id=?",now()+120000,j.get("id"));return j;
        });
        if(job==null)return;
        String id=job.get("id").toString();
        try {
            var payload=Map.of("id",id,"channel",job.get("channel"),"recipient",job.get("destination"),"template",job.get("template_key"),"text",job.get("body_text"));
            var req=HttpRequest.newBuilder(URI.create(base)).timeout(Duration.ofSeconds(10)).header("Authorization","Bearer "+secret).header("Idempotency-Key",id)
                .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build();
            var res=http().send(req,HttpResponse.BodyHandlers.ofString());
            require(res.statusCode()/100==2 && json.readTree(res.body()).path("accepted").asBoolean(false),"渠道未确认接收");
            db.update("UPDATE delivery_jobs SET state='accepted' WHERE id=?",id);
        } catch(Exception e) {
            if(e instanceof InterruptedException) Thread.currentThread().interrupt();
            int attempt=((Number)job.get("attempts")).intValue()+1;
            db.update("UPDATE delivery_jobs SET state=?,next_at=? WHERE id=?",attempt>=5?"failed":"queued",now()+60000L*attempt,id);
        }
    }
}

