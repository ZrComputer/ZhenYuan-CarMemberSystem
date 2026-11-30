package cn.zhenyuan.carmember;

import static cn.zhenyuan.carmember.ApiProblem.require;

import cn.zhenyuan.carmember.Accounts.Actor;
import tools.jackson.databind.JsonNode;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 会员端聚合状态与兼容动作入口。
 *
 * <p>把车辆、预约、服务项目、发卡和岗位动作委托给类型化服务；所有写操作先取
 * 门店级锁，并通过请求编号保证重复提交不会重复执行。</p>
 */
@Service
class Workshop extends WorkshopWrites {
    private static final String ACTIVE = "status IN ('pending','working')";
    private static final String PEOPLE = "SELECT id,name,roleName AS \"role\" FROM accounts";
    private static final String ORDERS = "SELECT id,memberId,vehicleId,plate,serviceId,serviceName,priceFen,"
        + "visitDate AS \"date\",slot,COALESCE(cardId,'') AS cardId,COALESCE(staffId,'') AS staffId,status FROM workorders";
    private static final String CARDS = "SELECT id,memberId,serviceId,serviceName,total,used FROM cards";
    private final Accounts accounts;
    private final IdempotencyService requests;

    private final BookingService bookings;
    private final CardIssuing issuing;
    private final ServiceCatalog catalog;
    private final VehicleRegistry vehicles;
    private final StaffRoles roles;
    Workshop(JdbcTemplate jdbc, Accounts accounts, BookingService bookings, CardIssuing issuing, ServiceCatalog catalog, VehicleRegistry vehicles, StaffRoles roles, IdempotencyService requests) {
        super(jdbc); this.bookings=bookings;this.issuing=issuing;this.catalog=catalog;this.vehicles=vehicles;this.roles=roles;
        this.accounts = accounts;
        this.requests = requests;
    }

    /** 在一致性快照中读取当前身份可见的工作台状态。 */
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> state(String header) {
        return snapshot(accounts.resolve(header));
    }

    private Map<String,Object> snapshot(Actor me) {
        boolean member = me.role().equals("member");
        boolean admin = me.role().equals("admin");
        String peopleScope = member ? " WHERE id=? OR id IN (SELECT staffId FROM workorders WHERE memberId=?)"
            : " WHERE id=? OR id IN (SELECT memberId FROM workorders) OR id IN (SELECT staffId FROM workorders)";
        var people = admin ? jdbc.queryForList(PEOPLE + " ORDER BY name,id")
            : jdbc.queryForList(PEOPLE + peopleScope, member ? new Object[]{me.id(), me.id()} : new Object[]{me.id()});
        var news=jdbc.queryForList("SELECT kind,title,body_text FROM content_items WHERE active=1 AND NOT EXISTS(SELECT 1 FROM module_switch WHERE module_id='content' AND enabled=0) ORDER BY id LIMIT 5");
        var goods=jdbc.queryForList("SELECT g.id,g.name,g.price_fen FROM goods g JOIN goods_categories c ON c.id=g.category_id WHERE g.active=1 AND c.active=1 AND g.stock>0 ORDER BY g.id LIMIT 3");
        return Map.of("news",news,"featured",goods,"me", me, "members", people,"stores",jdbc.queryForList("SELECT id,name FROM stores WHERE active=1 ORDER BY name,id"),
            "services", jdbc.queryForList("SELECT id,name,category,minutes,priceFen,active FROM services"
                + (admin ? "" : " WHERE active=TRUE") + " ORDER BY id"),
            "vehicles", scoped("SELECT id,memberId,plate,model FROM vehicles", !admin, me.id(), " ORDER BY plate"),
            "cards", scoped(CARDS, !admin, me.id(), " ORDER BY id"),
            "orders", scoped(ORDERS, member, me.id(), " ORDER BY createdAt DESC,id"));
    }
    private List<Map<String,Object>> scoped(String sql, boolean own, String id, String orderBy) {
        return own ? jdbc.queryForList(sql + " WHERE memberId=?" + orderBy, id) : jdbc.queryForList(sql + orderBy);
    }
    /** 执行幂等写动作并返回提交后的最新聚合状态。 */
    @Transactional
    public Map<String,Object> act(String header, JsonNode body) {
        // 同一门店串行写入，预约占次、接单、核销和请求去重处于同一事务。
        accounts.lockShop();
        Actor me = accounts.resolve(header);
        String requestId = IdempotencyService.requestId(body);
        requests.execute(me, "workshop.action", requestId, body, Boolean.class,
            () -> { perform(me, body); return Boolean.TRUE; });
        return snapshot(accounts.resolve(header));
    }

    private void perform(Actor me, JsonNode body) {
        switch (text(body, "type", 20)) {
            case "profile" -> {
                me.allow("member");
                String name=text(body,"name",24);
                require(name.codePoints().noneMatch(Character::isISOControl),"姓名不能包含控制字符");
                jdbc.update("UPDATE accounts SET name=? WHERE id=?",name,me.id());
                jdbc.update("UPDATE member_details SET version=version+1 WHERE member_id=?",me.id());
            }
            case "vehicle" -> vehicles.addVehicle(me, body);
            case "book" -> book(me, body);
            case "cancel", "accept", "finish" -> bookings.transition(me, body);
            case "service" -> catalog.service(me, body);
            case "issue" -> issuing.issue(me, body);
            case "staff" -> roles.staff(me, body);
            default -> throw new ApiProblem(400, "未知操作");
        }
    }
    /** 供其他模块复用会员预约能力。 */
    String book(Actor member,JsonNode body) { return bookings.book(member,body); }
    /** 供其他模块复用会员车辆登记能力。 */
    void register(Actor member,JsonNode body) { vehicles.addVehicle(member,body); }
}
