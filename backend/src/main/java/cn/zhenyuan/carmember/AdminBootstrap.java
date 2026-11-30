package cn.zhenyuan.carmember;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 在 {@code bootstrap-admin} Profile 下初始化首位后台管理员。
 *
 * <p>该启动器主要供本地环境和集成测试使用，只有显式启用对应 Profile 时才会
 * 运行。生产部署通过 maintenance 进程的 {@code bootstrap} 命令调用同一个
 * {@link OwnerBootstrapService}，避免普通 Web 进程在启动时修改管理员数据。</p>
 *
 * <p>初始化操作是保护性的：数据库已经存在任意工作账号时不会创建新管理员，
 * 也不会重置已有账号的密码。</p>
 */
@Component
@Profile("bootstrap-admin")
public class AdminBootstrap implements ApplicationRunner {
    private final OwnerBootstrapService owners;
    private final String login;
    private final String password;

    /**
     * 创建管理员初始化启动器。
     *
     * @param owners   首位管理员初始化服务
     * @param login    初始管理员登录名，默认值为 {@code owner}
     * @param password 初始管理员密码；应通过环境变量或密钥文件注入
     */
    public AdminBootstrap(
            OwnerBootstrapService owners,
            @Value("${car.owner.name:owner}") String login,
            @Value("${car.owner.password:}") String password) {
        this.owners = owners;
        this.login = login;
        this.password = password;
    }

    /**
     * 在 Spring 应用上下文就绪后执行一次管理员初始化。
     *
     * @param arguments 应用启动参数；当前初始化流程不读取该参数
     */
    @Override
    public void run(ApplicationArguments arguments) {
        owners.initialize(login, password);
    }
}
