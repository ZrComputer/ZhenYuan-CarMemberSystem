package cn.zhenyuan.carmember;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 汽车会员系统后端应用入口。
 *
 * <p>普通 Profile 启动 Web 服务；maintenance Profile 执行完独立运维命令后
 * 主动关闭 Spring 上下文并退出进程，避免维护容器常驻。</p>
 */
@SpringBootApplication
public class CarMemberApplication {

    /** @param args Spring Boot 命令行参数 */
    public static void main(String[] args) {
        var context = SpringApplication.run(CarMemberApplication.class, args);
        if (context.getEnvironment().acceptsProfiles(org.springframework.core.env.Profiles.of("maintenance"))) {
            System.exit(SpringApplication.exit(context));
        }
    }
}
