package cn.zhenyuan.carmember;

import java.util.Set;
import org.flywaydb.core.Flyway;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 独立 maintenance 进程的运维命令入口。
 *
 * <p>支持数据库基线登记、迁移、校验、首位管理员创建和运行账号授权。该组件
 * 不会在普通 Web 进程中加载，从而避免应用启动时自动执行 DDL 或权限语句。</p>
 */
@Component
@Profile("maintenance")
class MaintenanceCommand implements ApplicationRunner {
    private final javax.sql.DataSource dataSource;
    private final JdbcTemplate jdbc;
    private final Environment env;
    private final OwnerBootstrapService owners;

    MaintenanceCommand(javax.sql.DataSource dataSource, JdbcTemplate jdbc, Environment env, OwnerBootstrapService owners) {
        this.dataSource = dataSource; this.jdbc = jdbc; this.env = env; this.owners = owners;
    }

    /** 根据 {@code car.command} 执行一次命令，失败时让维护进程以失败状态退出。 */
    @Override public void run(ApplicationArguments arguments) throws Exception {
        String command = env.getProperty("car.command", "validate");
        Flyway flyway = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
            .baselineVersion("1").baselineOnMigrate(false).cleanDisabled(true).load();
        switch (command) {
            case "baseline" -> {
                try (var connection = dataSource.getConnection()) {
                    var actual=new java.util.HashSet<String>();
                    try(var rows=connection.getMetaData().getTables(connection.getCatalog(),null,"%",new String[]{"TABLE"})){
                        while(rows.next())actual.add(rows.getString("TABLE_NAME"));
                    }
                    String baseline;
                    try(var input=getClass().getResourceAsStream("/db/migration/V1__complete_schema.sql")){
                        if(input==null)throw new IllegalStateException("缺少完整基线资源");
                        baseline=new String(input.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
                    }
                    var names=java.util.regex.Pattern.compile("(?i)CREATE\\s+TABLE\\s+([a-zA-Z0-9_]+)\\s*\\(").matcher(baseline);
                    while(names.find())if(!actual.contains(names.group(1)))throw new IllegalStateException("现有库缺少基线表或表名大小写不一致："+names.group(1));
                    for (String column : Set.of("version", "grade_id")) {
                        try (var rows = connection.getMetaData().getColumns(connection.getCatalog(), null, "member_details", column)) {
                            if (!rows.next()) throw new IllegalStateException("会员资料缺少基线字段：" + column);
                        }
                    }
                }
                flyway.baseline();
            }
            case "migrate" -> flyway.migrate();
            case "validate" -> flyway.validate();
            case "bootstrap" -> owners.initialize(env.getProperty("car.owner.name", "owner"), env.getProperty("car.owner.password", ""));
            case "grant-runtime" -> {
                String database;
                try(var connection=dataSource.getConnection()){database=connection.getCatalog();}
                String runtime=env.getRequiredProperty("CAR_RUNTIME_DB_USER");
                if(database==null || !database.matches("[A-Za-z0-9_]{1,64}") || !runtime.matches("[A-Za-z0-9_]{1,32}") || runtime.equalsIgnoreCase("root"))
                    throw new IllegalArgumentException("数据库名或运行账号名无效");
                jdbc.execute("REVOKE ALL PRIVILEGES ON `"+database+"`.* FROM '"+runtime+"'@'%'");
                jdbc.execute("GRANT SELECT,INSERT,UPDATE,DELETE ON `"+database+"`.* TO '"+runtime+"'@'%'");
            }
            default -> throw new IllegalArgumentException("运维命令仅允许 baseline、migrate、validate、bootstrap、grant-runtime");
        }
        System.out.println("运维命令完成：" + command);
    }
}
