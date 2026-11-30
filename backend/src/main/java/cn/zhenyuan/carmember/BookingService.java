package cn.zhenyuan.carmember;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 将统一工作台的预约动作适配到类型化工单服务。 */
@Service
class BookingService {
    private final WorkOrderService orders;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    BookingService(WorkOrderService orders, JdbcTemplate jdbc, ObjectMapper json) {
        this.orders = orders; this.jdbc = jdbc; this.json = json;
    }
    /** 为会员创建预约并记录到店门店，返回新工单编号。 */
    String book(Accounts.Actor actor, JsonNode body) {
        actor.allow("member");
        String store = body.path("storeId").asString("MAIN");
        ApiProblem.require(jdbc.queryForObject("SELECT COUNT(*) FROM stores WHERE id=? AND active=1", Integer.class, store)>0, "门店不可用");
        var input = json.createObjectNode();
        for (String field : new String[]{"vehicleId", "serviceId", "slot", "cardId"})
            if (body.has(field)) input.set(field, body.get(field));
        if (body.has("date")) input.set("visitDate", body.get("date"));
        String id = orders.createForMember(actor, input).id();
        jdbc.update("INSERT INTO visit_store (order_id, store_id) VALUES (?, ?)", id, store);
        return id;
    }
    /** 按身份分派取消、接单和完工动作；会员只能取消自己的预约。 */
    void transition(Accounts.Actor actor, JsonNode body) {
        String id = Inputs.str(body, "orderId", 40);
        String action = Inputs.choice(body, "type", "cancel", "accept", "finish");
        if (actor.role().equals("member")) {
            ApiProblem.require(action.equals("cancel"), "会员只能取消自己的待接单预约");
            orders.cancelForMember(actor, id);
        } else orders.transition(actor, id, json.createObjectNode().put("action", action));
    }
}
