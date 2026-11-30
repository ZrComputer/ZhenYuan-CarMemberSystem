package cn.zhenyuan.carmember;

import java.util.Map;
import tools.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.*;

/** 微信小程序会员端的登录、身份、状态和统一操作入口。 */
@RestController
@RequestMapping("/api")
class CarApi {
    private final WechatLogin wechat;
    private final Accounts accounts;
    private final Workshop shop;
    CarApi(WechatLogin wechat, Accounts accounts, Workshop shop) {
        this.wechat = wechat;
        this.accounts = accounts;
        this.shop = shop;
    }
    /** 使用微信一次性 code 登录并返回本系统会话令牌。 */
    @PostMapping("/login")
    Map<String,String> login(@RequestBody JsonNode body) {
        ApiProblem.require(body != null && body.isObject(), "请求内容必须是JSON对象");
        return Map.of("token", accounts.login(wechat.exchange(body.path("code").asString(""))));
    }
    /** 返回当前会话对应的会员身份。 */
    @GetMapping("/me")
    Object me(@RequestHeader(value="Authorization", required=false) String header) {
        return accounts.resolve(header);
    }
    /** 返回当前会员可见的车辆、预约、卡券等聚合状态。 */
    @GetMapping("/state")
    Object state(@RequestHeader(value="Authorization", required=false) String header) {
        accounts.resolve(header).allow("member");
        return shop.state(header);
    }
    /** 执行会员端统一业务动作，具体动作由 {@link Workshop} 分派。 */
    @PostMapping("/actions")
    Object action(@RequestHeader(value="Authorization", required=false) String header, @RequestBody JsonNode body) {
        accounts.resolve(header).allow("member");
        return shop.act(header, body);
    }
}
