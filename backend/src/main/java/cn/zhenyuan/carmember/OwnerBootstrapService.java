package cn.zhenyuan.carmember;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 创建首位门店管理员的幂等初始化服务。 */
@Service
public class OwnerBootstrapService {
    private final JdbcTemplate jdbc;
    private final WebAccounts web;
    private final Environment env;

    OwnerBootstrapService(JdbcTemplate jdbc, WebAccounts web, Environment env) {
        this.jdbc = jdbc;
        this.web = web;
        this.env = env;
    }

    /**
     * 在系统尚无工作账号时创建管理员。
     *
     * <p>已有任意 {@code web_login} 记录时直接跳过，绝不借初始化流程重置密码。</p>
     *
     * @param login 初始管理员登录名
     * @param password 由安全配置注入的初始密码
     */
    @Transactional
    public void initialize(String login, String password) {
        ShopWrites.lock(jdbc);
        if (jdbc.queryForObject("SELECT COUNT(*) FROM web_login", Integer.class) > 0) {
            System.out.println("已有工作账号，跳过初始化；不会重置已有密码");
            return;
        }
        web.create(login, "门店管理员", password, "admin");
        if (!env.getProperty("car.owner.require-password-change", Boolean.class, true)) {
            jdbc.update("UPDATE web_login SET must_change_password=0 WHERE login_name = ?", login);
        }
        System.out.println("首位管理员创建完成，首次登录需修改密码，登录名：" + login);
    }
}
