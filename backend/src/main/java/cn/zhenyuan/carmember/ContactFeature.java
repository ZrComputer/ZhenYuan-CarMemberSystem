package cn.zhenyuan.carmember;

import tools.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import static cn.zhenyuan.carmember.Inputs.*;
import static cn.zhenyuan.carmember.ApiProblem.require;

/** 站内消息、保养提醒和会员收货地址功能模块。 */
@Component
class ContactFeature implements Feature {
    private final JdbcTemplate db; private final Accounts accounts;
    ContactFeature(JdbcTemplate db,Accounts accounts){this.db=db;this.accounts=accounts;}
    public String module(){return "contact";}
    /** 写入站内信，并按启用模板尝试创建外部通知任务。 */
    static void notify(JdbcTemplate db,String member,String title,String content) {
        db.update("INSERT INTO messages VALUES(?,?,?,?,0,?)",Accounts.id("N"),member,title,content,now());
        for(String t:db.queryForList("SELECT id FROM notify_templates WHERE active=1 AND scene=?",String.class,title))
            DeliveryFeature.enqueue(db,member,t,content);
    }
    /** 执行发消息、标记已读、保养提醒和地址维护动作。 */
    public void execute(String key,Accounts.Actor actor,JsonNode n) {
        switch(key) {
            case "send" -> {String id=str(n,"memberId",40);member(db,id);notify(db,id,str(n,"title",100),str(n,"body",1000));}
            case "read" -> changed(db.update("UPDATE messages SET is_read=1 WHERE id=? AND member_id=?",str(n,"id",40),actor.id()));
            case "remind" -> {
                String date=str(n,"date",10); try {LocalDate.parse(date);} catch(java.time.format.DateTimeParseException e){throw new ApiProblem(400,"日期格式应为 yyyy-MM-dd");}
                String car=str(n,"vehicleId",40);row(db,"SELECT id FROM vehicles WHERE id=?",car);
                db.update("INSERT INTO maintenance VALUES(?,?,?,?,0)",Accounts.id("R"),car,date,str(n,"note",160));
            }
            case "address" -> {
                String phone=str(n,"mobile",11);require(phone.matches("1[0-9]{10}"),"请输入 11 位手机号");
                db.update("INSERT INTO addresses VALUES(?,?,?,?,?)",Accounts.id("A"),actor.id(),str(n,"recipient",40),phone,str(n,"address",200));
            }
            case "removeAddress" -> changed(db.update("DELETE FROM addresses WHERE id=? AND member_id=?",str(n,"id",40),actor.id()));
            default -> throw new ApiProblem(400,"未知联系操作");
        }
    }
    /** 每分钟把最多 100 条到期保养计划转换为会员通知。 */
    @Scheduled(fixedDelay=60000) @Transactional public void dueReminders() {
        accounts.lockShop();
        if(db.queryForObject("SELECT COUNT(*) FROM module_switch WHERE module_id='contact' AND enabled=0",Integer.class)>0)return;
        var list=db.queryForList("SELECT r.id,r.note,v.plate,v.memberId FROM maintenance r JOIN vehicles v ON v.id=r.vehicle_id WHERE r.delivered=0 AND r.due_date<=? ORDER BY r.due_date LIMIT 100",LocalDate.now(ZoneId.of("Asia/Shanghai")).toString());
        for(var r:list){notify(db,r.get("memberId").toString(),"保养提醒",r.get("plate")+" · "+r.get("note"));db.update("UPDATE maintenance SET delivered=1 WHERE id=?",r.get("id"));}
    }
}

