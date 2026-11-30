package cn.zhenyuan.carmember;

import java.util.Map;
import tools.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** 后台工作账号的改密、角色状态调整和密码重置接口。 */
@RestController
@RequestMapping("/api/manage")
class WorkAccountApi {
    private final Accounts accounts;
    private final WebAccounts users;
    private final JdbcTemplate jdbc;
    WorkAccountApi(Accounts accounts, WebAccounts users, JdbcTemplate jdbc) {
        this.accounts = accounts; this.users = users; this.jdbc = jdbc;
    }

    /** 修改当前账号密码并返回替换旧会话的新令牌。 */
    @PostMapping("/password")
    Object password(@RequestHeader(value="Authorization",required=false) String header, @RequestBody JsonNode body) {
        ApiProblem.require(body != null && body.isObject() && body.path("currentPassword").isTextual()
            && body.path("newPassword").isTextual(), "请填写当前密码和新密码");
        return Map.of("token", users.changePassword(header, body.path("currentPassword").asString(), body.path("newPassword").asString()));
    }

    /**
     * 调整工作账号角色或启用状态。
     *
     * <p>使用乐观锁，禁止管理员停用/降级自己，并保证至少保留一位启用管理员。</p>
     */
    @PutMapping("/accounts/{id}")
    @Transactional
    Object update(@RequestHeader(value="Authorization",required=false) String header,
            @PathVariable String id, @RequestBody JsonNode body) {
        ShopWrites.lock(jdbc);
        var actor = accounts.manage(header, "members"); actor.allow("admin");
        ApiProblem.require(body != null && body.isObject(), "请求内容必须是JSON对象");
        String role = Inputs.choice(body, "role", "admin", "staff");
        int enabled = Inputs.num(body, "enabled", 0, 1);
        ApiProblem.require(body.path("version").isIntegralNumber() && body.path("version").canConvertToLong()
            && body.path("version").asLong() >= 0, "账号版本无效");
        long version = body.path("version").asLong();
        var rows = jdbc.queryForList("SELECT a.roleName,w.version,w.enabled FROM accounts a JOIN web_login w ON w.account_id=a.id WHERE a.id=? FOR UPDATE", id);
        if (rows.isEmpty()) throw new ApiProblem(404, "工作账号不存在");
        var old = rows.get(0);
        if (((Number)old.get("version")).longValue() != version) throw new ApiProblem(409,"账号资料已变化，请刷新重试");
        if (actor.id().equals(id) && (enabled == 0 || !role.equals("admin"))) throw new ApiProblem(409,"不能停用自己或降低自己的管理权限");
        if ("admin".equals(old.get("roleName")) && ((Number)old.get("enabled")).intValue()==1 && (enabled==0 || !role.equals("admin"))) {
            int admins = jdbc.queryForObject("SELECT COUNT(*) FROM accounts a JOIN web_login w ON w.account_id=a.id WHERE a.roleName='admin' AND w.enabled=1",Integer.class);
            if (admins <= 1) throw new ApiProblem(409,"至少保留一位启用的管理员");
        }
        jdbc.update("UPDATE accounts SET roleName=? WHERE id=?",role,id);
        jdbc.update("UPDATE web_login SET enabled=?,version=version+1 WHERE account_id=? AND version=?",enabled,id,version);
        jdbc.update("DELETE FROM sessions WHERE accountId=?",id);
        SecurityAudit.write(jdbc,actor.id(),"account.update",id,"role="+role+", enabled="+enabled);
        return Map.of("ok",true,"version",version+1);
    }

    /** 由管理员设置临时密码，强制目标账号下次登录后改密并撤销旧会话。 */
    @PostMapping("/accounts/{id}/reset-password")
    @Transactional
    Object reset(@RequestHeader(value="Authorization",required=false) String header,
            @PathVariable String id, @RequestBody JsonNode body) {
        ShopWrites.lock(jdbc);
        var actor=accounts.manage(header,"members");actor.allow("admin");
        ApiProblem.require(!actor.id().equals(id),"修改自己的密码请使用修改密码入口");
        ApiProblem.require(body!=null && body.path("password").isTextual(),"请输入临时密码");
        String password=body.path("password").asString();
        ApiProblem.require(WebAccounts.validPassword(password),"临时密码须为12至128位，不能全为空白或含控制字符");
        int changed=jdbc.update("UPDATE web_login SET password_digest=?,must_change_password=1,version=version+1,failures=0,locked_until=0 WHERE account_id=?",PasswordDigests.encode(password),id);
        if(changed!=1)throw new ApiProblem(404,"工作账号不存在");
        jdbc.update("DELETE FROM sessions WHERE accountId=?",id);
        SecurityAudit.write(jdbc,actor.id(),"account.reset-password",id,"管理员重置临时密码并撤销所有会话");
        return Map.of("ok",true);
    }
}
