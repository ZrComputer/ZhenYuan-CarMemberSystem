package cn.zhenyuan.carmember;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;

/** 后台会员档案的分页查询、新建和修改接口。 */
@RestController
@RequestMapping("/api/manage/members")
public class MemberApi {

    private final Accounts accounts;
    private final MemberService members;

    public MemberApi(Accounts accounts, MemberService members) {
        this.accounts = accounts;
        this.members = members;
    }

    /** 管理员和员工均可查询会员；筛选与分页参数由服务层校验。 */
    @GetMapping
    public MemberService.MemberPage list(
            @RequestHeader(
                value = "Authorization",
                required = false
            ) String authorization,
            @RequestParam(
                value = "q",
                required = false
            ) String q,
            @RequestParam(
                value = "page",
                defaultValue = "1"
            ) String page,
            @RequestParam(
                value = "pageSize",
                defaultValue = "20"
            ) String pageSize,
            @RequestParam(value = "enabled", required = false) String enabled) {

        var actor = accounts.manage(authorization, "members");
        actor.allow("admin", "staff");

        return members.list(q, page, pageSize, enabled);
    }

    /** 新建线下会员档案，仅管理员可执行。 */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MemberService.MemberRow create(
            @RequestHeader(
                value = "Authorization",
                required = false
            ) String authorization,
            @RequestBody(required = false) JsonNode body) {

        var actor = accounts.manage(authorization, "members");
        actor.allow("admin");

        return members.create(body);
    }

    /** 按乐观锁版本更新会员档案，仅管理员可执行。 */
    @PutMapping("/{id}")
    public MemberService.MemberRow update(
            @RequestHeader(
                value = "Authorization",
                required = false
            ) String authorization,
            @PathVariable("id") String id,
            @RequestBody(required = false) JsonNode body) {

        var actor = accounts.manage(authorization, "members");
        actor.allow("admin");

        return members.update(id, body);
    }
}
