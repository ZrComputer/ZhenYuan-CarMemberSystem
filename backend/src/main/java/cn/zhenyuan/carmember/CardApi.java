package cn.zhenyuan.carmember;

import tools.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 后台会员卡查询与发卡接口；需要 workshop 模块权限。 */
@RestController
@RequestMapping("/api/manage/cards")
public class CardApi {

    private final Accounts accounts;
    private final CardService cards;

    public CardApi(Accounts accounts, CardService cards) {
        this.accounts = accounts;
        this.cards = cards;
    }

    /** 按关键词、会员、服务和分页条件查询会员卡。 */
    @GetMapping
    public CardService.CardPage list(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "memberId", required = false)
            String memberId,
            @RequestParam(value = "serviceId", required = false)
            String serviceId,
            @RequestParam(value = "page", defaultValue = "1") String page,
            @RequestParam(value = "pageSize", defaultValue = "20")
            String pageSize) {

        var actor = accounts.manage(authorization, "workshop");
        actor.allow("admin", "staff");
        return cards.list(q, memberId, serviceId, page, pageSize);
    }

    /** 为会员发放服务卡；发卡校验与库存扣减由服务层事务完成。 */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CardService.CardRow issue(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestBody(required = false) JsonNode body) {

        return cards.issue(accounts.manage(authorization, "workshop"), body);
    }
}
