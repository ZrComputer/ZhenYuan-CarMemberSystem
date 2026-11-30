package cn.zhenyuan.carmember;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 后台工作账号的创建、密码认证、锁定与改密服务。
 *
 * <p>连续八次认证失败后锁定五分钟。认证失败统一返回 null，调用方不得向客户端
 * 区分账号不存在、密码错误、停用或锁定，以减少账号枚举风险。</p>
 */
@Service
public class WebAccounts {

    private final JdbcTemplate jdbc;
    private final Accounts accounts;

    public WebAccounts(JdbcTemplate jdbc, Accounts accounts) {
        this.jdbc = jdbc;
        this.accounts = accounts;
    }

    /** 创建必须在首次登录后改密的 staff 或 admin 工作账号。 */
    @Transactional
    public void create(String login, String name, String password, String role) {
        ShopWrites.lock(jdbc);
        ApiProblem.require(login.matches("[a-zA-Z0-9_.-]{3,50}")
            && validPassword(password), "账号需3至50位，密码需12至128位且不能全为空白或含控制字符");
        ApiProblem.require(java.util.Set.of("staff", "admin").contains(role), "岗位无效");
        ApiProblem.require(!name.isBlank() && name.codePointCount(0, name.length()) <= 24
            && name.codePoints().noneMatch(Character::isISOControl), "员工姓名格式不正确");
        String id = Accounts.id("W");
        jdbc.update("INSERT INTO accounts (id, openId, name, roleName) VALUES (?, ?, ?, ?)",
            id, "web:" + id, name, role);
        jdbc.update("INSERT INTO web_login (account_id, login_name, password_digest, must_change_password) VALUES (?, ?, ?, 1)",
            id, login, PasswordDigests.encode(password));
    }

    /** 验证账号密码并签发会话；任何认证失败均返回 null。 */
    @Transactional
    public String authenticate(String login, String password) {
        ShopWrites.lock(jdbc);
        if (login == null || password == null
                || login.isBlank() || login.length() > 64
                || password.isEmpty() || password.length() > 128) {
            return null;
        }

        var rows = jdbc.queryForList(
            "SELECT * FROM web_login WHERE login_name = ? FOR UPDATE",
            login
        );

        if (rows.isEmpty()) {
            return null;
        }

        var row = rows.get(0);
        if (((Number) row.get("enabled")).intValue() != 1) return null;
        long now = System.currentTimeMillis();

        long lockedUntil =
            ((Number) row.get("locked_until")).longValue();

        if (lockedUntil > now) {
            return null;
        }

        String stored = row.get("password_digest").toString();

        if (!PasswordDigests.matches(password, stored)) {
            int failures =
                ((Number) row.get("failures")).intValue() + 1;

            boolean lock = failures >= 8;

            jdbc.update(
                """
                UPDATE web_login
                SET failures = ?, locked_until = ?
                WHERE login_name = ?
                """,
                lock ? 0 : failures,
                lock ? now + 300_000L : 0L,
                login
            );

            return null;
        }

        jdbc.update(
            """
            UPDATE web_login
            SET failures = 0, locked_until = 0
            WHERE login_name = ?
            """,
            login
        );

        return accounts.issueSession(
            row.get("account_id").toString()
        );
    }

    /** 查询工作账号是否仍需修改初始密码。 */
    public boolean mustChangePassword(String accountId) {
        var values = jdbc.queryForList("SELECT must_change_password FROM web_login WHERE account_id = ?", Integer.class, accountId);
        return !values.isEmpty() && values.get(0) == 1;
    }

    /** 检查密码长度、空白和控制字符约束。 */
    static boolean validPassword(String password) {
        return password!=null && password.length()>=12 && password.length()<=128 && !password.isBlank()
            && password.codePoints().noneMatch(Character::isISOControl);
    }

    /** 修改当前工作账号密码，撤销全部旧会话并签发新会话。 */
    @Transactional
    public String changePassword(String authorization, String current, String next) {
        ShopWrites.lock(jdbc);
        var actor = accounts.resolve(authorization);
        actor.allow("admin", "staff");
        ApiProblem.require(validPassword(next), "新密码须为12至128位，不能全为空白或含控制字符");
        var rows = jdbc.queryForList("SELECT password_digest FROM web_login WHERE account_id = ? FOR UPDATE", String.class, actor.id());
        if (rows.isEmpty() || !PasswordDigests.matches(current, rows.get(0))) throw new ApiProblem(400, "当前密码不正确");
        ApiProblem.require(!current.equals(next), "新密码不能与当前密码相同");
        jdbc.update("UPDATE web_login SET password_digest=?,must_change_password=0,password_changed_at=?,version=version+1,failures=0,locked_until=0 WHERE account_id=?",
            PasswordDigests.encode(next), System.currentTimeMillis(), actor.id());
        jdbc.update("DELETE FROM sessions WHERE accountId = ?", actor.id());
        SecurityAudit.write(jdbc, actor.id(), "account.password", actor.id(), "工作账号修改密码并撤销旧会话");
        return accounts.issueSession(actor.id());
    }
}
