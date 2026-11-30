package cn.zhenyuan.carmember;

import tools.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import static cn.zhenyuan.carmember.Inputs.*;
import static cn.zhenyuan.carmember.ApiProblem.require;

/** 会员批量导入、资料维护和工作账号创建模块。 */
@Component
class MembershipFeature implements Feature {
    private final JdbcTemplate db; private final WebAccounts web;
    MembershipFeature(JdbcTemplate db,WebAccounts web) {this.db=db;this.web=web;}
    public String module(){return "members";}
    /** 执行最多 200 人的导入、会员状态维护或员工建号。 */
    public void execute(String key,Accounts.Actor actor,JsonNode n) {
        switch(key) {
            case "import" -> {
                String[] lines=str(n,"rows",12000).split("\\R"); require(lines.length<=200,"每批最多 200 位会员");
                for(String line:lines) {
                    String[] cells=line.strip().split("[,，]",-1);
                    require(cells.length==2 && !cells[0].isBlank() && cells[0].length()<=24 && cells[1].strip().matches("1[0-9]{10}"),"每行填写 姓名,手机号");
                    String id=Accounts.id("M");
                    db.update("INSERT INTO accounts VALUES(?,?,?,'member')",id,"offline:"+id,cells[0].strip());
                    db.update("INSERT INTO member_details(member_id,mobile) VALUES(?,?)",id,cells[1].strip());
                }
            }
            case "profile" -> {
                String id=str(n,"memberId",40);
                row(db,"SELECT id FROM accounts WHERE id=? AND roleName='member'",id);
                String phone=str(n,"mobile",11);require(phone.matches("1[0-9]{10}"),"请输入 11 位手机号");
                int enabled=num(n,"enabled",0,1);
                if(db.queryForObject("SELECT COUNT(*) FROM member_details WHERE member_id=?",Integer.class,id)==0)
                    db.update("INSERT INTO member_details(member_id,mobile,enabled) VALUES(?,?,?)",id,phone,enabled);
                else db.update("UPDATE member_details SET mobile=?,enabled=?,version=version+1 WHERE member_id=?",phone,enabled,id);
                if(enabled==0) db.update("DELETE FROM sessions WHERE accountId=?",id);
            }
            case "employee" -> {
                require(n.path("password").isTextual(),"请输入初始密码");
                web.create(str(n,"login",50),str(n,"name",24),n.path("password").asString(),choice(n,"role","staff","admin"));
            }
            default -> throw new ApiProblem(400,"未知会员操作");
        }
    }
}

