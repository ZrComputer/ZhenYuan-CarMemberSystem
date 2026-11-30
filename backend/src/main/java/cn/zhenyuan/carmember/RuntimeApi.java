package cn.zhenyuan.carmember;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

/** 提供容器健康检查与客户端可公开读取的运行能力配置。 */
@RestController
class RuntimeApi {
    private final JdbcTemplate jdbc;
    private final Environment env;
    RuntimeApi(JdbcTemplate jdbc,Environment env) {this.jdbc=jdbc;this.env=env;}

    /** 存活探针只表示 Java 进程能够响应请求，不检查外部依赖。 */
    @GetMapping("/health/live") Object live() {return Map.of("status","UP","version","1.1.1");}

    /** 就绪探针检查数据库、管理员账号和关键生产表是否可用。 */
    @GetMapping("/health/ready") ResponseEntity<?> ready() {
        try {
            jdbc.queryForObject("SELECT 1",Integer.class);
            int owners=jdbc.queryForObject("SELECT COUNT(*) FROM web_login w JOIN accounts a ON a.id=w.account_id WHERE w.enabled=1 AND a.roleName='admin'",Integer.class);
            if(owners==0)return ResponseEntity.status(503).body(Map.of("status","DOWN"));
            jdbc.queryForObject("SELECT COUNT(*) FROM security_audit WHERE 1=0",Integer.class);
            return ResponseEntity.ok(Map.of("status","UP"));
        }catch(org.springframework.dao.DataAccessException e){return ResponseEntity.status(503).body(Map.of("status","DOWN"));}
    }

    /**
     * 返回品牌、版本及渠道可用状态；只返回布尔能力，不暴露密钥或网关令牌。
     */
    @GetMapping("/api/config") Object config() {
        boolean login=present("car.wechat.appid","car.wechat.secret");
        boolean pay=env.getProperty("car.channels.wechat-pay",Boolean.class,false)
            && present("WX_APP_ID","WX_PAY_MCH_ID","WX_PAY_SERIAL","WX_PAY_PUBLIC_KEY_ID","WX_PAY_V3_KEY","WX_PAY_NOTIFY_URL")
            && file("WX_PAY_PRIVATE_KEY_PATH") && file("WX_PAY_PUBLIC_KEY_PATH");
        return Map.of("brand",env.getProperty("car.brand","振远汽修"),"version","1.1.1",
            "channels",Map.of("wechatLogin",login,"wechatPay",pay,
                "counter",env.getProperty("car.channels.counter",Boolean.class,false)&&present("CAR_COUNTER_GATEWAY","CAR_COUNTER_TOKEN"),
                "message",env.getProperty("car.channels.message",Boolean.class,false)&&present("CAR_MESSAGE_GATEWAY","CAR_MESSAGE_TOKEN")));
    }
    private boolean present(String...names){for(String name:names)if(env.getProperty(name,"").isBlank())return false;return true;}
    private boolean file(String name){String path=env.getProperty(name,"");return !path.isBlank()&&Files.isReadable(Path.of(path));}
}
