package cn.zhenyuan.carmember;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

/** 将统一工作台的发卡请求裁剪为 {@link CardService} 接受的字段。 */
@Service
class CardIssuing {
    private final CardService cards;
    private final ObjectMapper json;
    CardIssuing(CardService cards, ObjectMapper json) { this.cards = cards; this.json = json; }
    /** 转交发卡请求；权限、幂等和库存规则由 CardService 负责。 */
    void issue(Accounts.Actor actor, JsonNode body) {
        var input = json.createObjectNode();
        for (String field : new String[]{"memberId", "serviceId", "total", "requestId"})
            if (body.has(field)) input.set(field, body.get(field));
        cards.issue(actor, input);
    }
}
