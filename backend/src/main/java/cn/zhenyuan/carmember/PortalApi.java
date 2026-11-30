package cn.zhenyuan.carmember;

import java.util.Map;

import tools.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.*;

/** 模块化 Web 工作台的认证、菜单、视图和动作分派接口。 */
@RestController
@RequestMapping("/api")
public class PortalApi {

    private final WebAccounts users;
    private final Accounts accounts;
    private final PortalService portal;

    public PortalApi(WebAccounts users, Accounts accounts, PortalService portal) {
        this.users = users;
        this.accounts = accounts;
        this.portal = portal;
    }

    /** 使用后台登录名和密码认证，失败时不区分账号不存在、密码错误或锁定。 */
    @PostMapping("/manage/login")
    public Map<String, String> login(@RequestBody JsonNode body) {
        String token = users.authenticate(
            body.path("login").asString(""),
            body.path("password").asString("")
        );

        if (token == null) {
            throw new ApiProblem(
                401,
                "账号或密码错误，或账号暂时被锁定"
            );
        }

        return Map.of("token", token);
    }

    /** 返回当前工作账号及是否必须修改初始密码。 */
    @GetMapping("/manage/me")
    public Map<String, Object> me(
            @RequestHeader(
                value = "Authorization",
                required = false
            ) String authorization) {

        var actor = accounts.resolve(authorization);
        actor.allow("admin", "staff");
        if (!actor.id().startsWith("W")) throw new ApiProblem(403, "请使用工作账号");

        return Map.of(
            "id", actor.id(),
            "name", actor.name(),
            "role", actor.role(),
            "mustChangePassword", users.mustChangePassword(actor.id())
        );
    }

    /** 注销当前会员或后台会话。 */
    @PostMapping("/logout")
    public Map<String, String> logout(
            @RequestHeader(
                value = "Authorization",
                required = false
            ) String authorization) {

        accounts.logout(authorization);

        return Map.of("message", "已退出登录");
    }

    /** 返回指定入口中当前身份可见的模块菜单。 */
    @GetMapping("/{channel}/modules")
    public Object modules(@RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable String channel) {
        return portal.menu(authorization, channel);
    }

    /** 读取模块视图数据，支持服务端分页和关键词搜索。 */
    @GetMapping("/{channel}/{module}/views/{key}")
    public Object view(@RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable String channel, @PathVariable String module, @PathVariable String key,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "") String q) {
        return portal.read(authorization, channel, module, key, page, q);
    }

    /** 执行模块动作；幂等和权限校验由 {@link PortalService} 统一处理。 */
    @PostMapping("/{channel}/{module}/actions/{key}")
    public Object command(@RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable String channel, @PathVariable String module, @PathVariable String key,
            @RequestBody JsonNode body) {
        portal.command(authorization, channel, module, key, body);
        return Map.of("ok", true);
    }
}
