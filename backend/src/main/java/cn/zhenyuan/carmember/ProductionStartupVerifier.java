package cn.zhenyuan.carmember;

import java.net.URI;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 生产 Web 进程启动前置校验。
 *
 * <p>拒绝示例域名、root 数据库账号、未完成的 Flyway 迁移和缺少管理员的环境，
 * 使错误部署在接收流量前快速失败。</p>
 */
@Component
@Profile("prod & !maintenance")
class ProductionStartupVerifier implements ApplicationRunner {
    private final JdbcTemplate jdbc;private final Environment env;
    ProductionStartupVerifier(JdbcTemplate jdbc,Environment env){this.jdbc=jdbc;this.env=env;}
    /** 执行生产域名、数据库权限、结构版本和管理员可用性检查。 */
    @Override public void run(ApplicationArguments arguments) {
        URI uri=URI.create(env.getRequiredProperty("car.public-url"));
        if(!"https".equals(uri.getScheme()) || uri.getHost()==null || uri.getHost().endsWith(".example.com")
                || uri.getHost().endsWith(".example") || uri.getHost().endsWith(".invalid") || uri.getUserInfo()!=null)
            throw new IllegalStateException("生产环境必须配置实际 HTTPS 域名 CAR_PUBLIC_URL");
        String user=env.getProperty("spring.datasource.username","");
        if(user.isBlank() || user.equalsIgnoreCase("root"))throw new IllegalStateException("生产 Web 进程必须使用专用数据库运行账号");
        try {
            javax.sql.DataSource source=jdbc.getDataSource();
            if(source==null)throw new IllegalStateException("缺少生产数据库连接");
            org.flywaydb.core.Flyway.configure().dataSource(source).locations("classpath:db/migration")
                .baselineOnMigrate(false).cleanDisabled(true).load().validate();
            jdbc.queryForObject("SELECT COUNT(*) FROM security_audit WHERE 1=0",Integer.class);
            jdbc.queryForObject("SELECT COUNT(*) FROM payment_refunds WHERE 1=0",Integer.class);
            int admins=jdbc.queryForObject("SELECT COUNT(*) FROM accounts a JOIN web_login w ON w.account_id=a.id WHERE a.roleName='admin' AND w.enabled=1",Integer.class);
            if(admins==0)throw new IllegalStateException("请先执行独立 bootstrap 命令创建首位管理员");
        }catch(org.springframework.dao.DataAccessException e){throw new IllegalStateException("生产数据库尚未就绪，请核对连接权限并先执行 migrate 命令",e);}
    }
}
