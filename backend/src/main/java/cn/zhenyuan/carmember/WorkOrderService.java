package cn.zhenyuan.carmember;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import tools.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 工单查询、预约创建和状态机服务。
 *
 * <p>负责校验会员、车辆、服务、营业时段和次卡归属；完工时才实际核销次卡，
 * 活跃预约只计入 held，取消不会消耗次数。</p>
 */
@Service
public class WorkOrderService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Set<String> SLOTS = Set.of(
        "09:00", "10:00", "11:00", "13:00",
        "14:00", "15:00", "16:00", "17:00"
    );

    /** 工单展示行；priceFen 以人民币分为单位，日期按 Asia/Shanghai 解释。 */
    public record WorkOrderRow(
        String id,
        String memberId,
        String memberName,
        String mobile,
        String vehicleId,
        String plate,
        String serviceId,
        String serviceName,
        Integer priceFen,
        String visitDate,
        String slot,
        String cardId,
        String staffId,
        String staffName,
        String status,
        Long createdAt
    ) {
    }

    /** 带总数和分页信息的工单查询结果。 */
    public record WorkOrderPage(
        List<WorkOrderRow> items,
        long total,
        int page,
        int pageSize
    ) {
    }

    private record MemberState(int enabled) {
    }

    private record VehicleState(String memberId, String plate) {
    }

    private record ServiceState(String name, int priceFen, int active) {
    }

    private record CardState(
        String memberId,
        String serviceId,
        int total,
        int used
    ) {
    }

    private record OrderState(
        String memberId,
        String cardId,
        String staffId,
        String status
    ) {
    }

    private final JdbcTemplate jdbc;

    public WorkOrderService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 按关键词、状态、会员和分页条件查询工单。 */
    @Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ
    )
    public WorkOrderPage list(
            String keyword,
            String statusText,
            String memberId,
            String pageText,
            String pageSizeText) {

        String q = clean(keyword);
        String status = clean(statusText);
        String member = clean(memberId);

        if (q.codePointCount(0, q.length()) > 40 || member.length() > 40) {
            throw new ApiProblem(400, "查询条件过长");
        }

        if (!status.isEmpty() && !Set.of(
                "pending", "working", "done", "canceled"
            ).contains(status)) {
            throw new ApiProblem(400, "工单状态无效");
        }

        int page = CardService.positiveInt(pageText, "页码", 100000);
        int pageSize = CardService.positiveInt(
            pageSizeText,
            "每页条数",
            100
        );

        String fromAndWhere = """
            FROM workorders w
            JOIN accounts m ON m.id = w.memberId
            LEFT JOIN member_details d ON d.member_id = m.id
            LEFT JOIN accounts s ON s.id = w.staffId
            WHERE (? = '' OR w.status = ?)
              AND (? = '' OR w.memberId = ?)
              AND (
                  ? = ''
                  OR LOCATE(?, w.id) > 0
                  OR LOCATE(?, w.plate) > 0
                  OR LOCATE(?, w.serviceName) > 0
                  OR LOCATE(?, m.name) > 0
                  OR LOCATE(?, d.mobile) > 0
              )
            """;

        Long total = jdbc.queryForObject(
            "SELECT COUNT(*) " + fromAndWhere,
            Long.class,
            status, status,
            member, member,
            q, q, q, q, q, q
        );

        long offset = (long) (page - 1) * pageSize;

        List<WorkOrderRow> items = jdbc.query(
            selectColumns() + fromAndWhere + """
            ORDER BY w.createdAt DESC, w.id
            LIMIT ? OFFSET ?
            """,
            WorkOrderService::mapRow,
            status, status,
            member, member,
            q, q, q, q, q, q,
            pageSize, offset
        );

        return new WorkOrderPage(
            items,
            total == null ? 0L : total,
            page,
            pageSize
        );
    }

    /** 管理员或员工为指定会员创建工单。 */
    @Transactional
    public WorkOrderRow create(Accounts.Actor actor, JsonNode body) {
        actor.allow("admin", "staff");
        ShopWrites.lock(jdbc);
        return createOnce(body);
    }

    /** 会员创建属于自己的预约，不能通过请求体指定其他会员。 */
    @Transactional
    public WorkOrderRow createForMember(Accounts.Actor actor, JsonNode body) {
        actor.allow("member");
        ShopWrites.lock(jdbc);
        requireFields(body, Set.of("vehicleId", "serviceId", "visitDate", "slot", "cardId"));
        var input = ((tools.jackson.databind.node.ObjectNode) body).deepCopy();
        input.put("memberId", actor.id());
        return createOnce(input);
    }

    private WorkOrderRow createOnce(JsonNode body) {
        requireFields(
            body,
            Set.of(
                "memberId", "vehicleId", "serviceId",
                "visitDate", "slot", "cardId"
            )
        );

        String memberId = CardService.requiredText(
            body,
            "memberId",
            "会员编号",
            40
        );
        String vehicleId = CardService.requiredText(
            body,
            "vehicleId",
            "车辆编号",
            40
        );
        String serviceId = CardService.requiredText(
            body,
            "serviceId",
            "服务编号",
            40
        );
        String visitDate = CardService.requiredText(
            body,
            "visitDate",
            "到店日期",
            10
        );
        String slot = CardService.requiredText(
            body,
            "slot",
            "到店时段",
            5
        );
        String cardId = optionalId(body, "cardId");

        validateVisit(visitDate, slot);

        List<MemberState> members = jdbc.query(
            """
            SELECT COALESCE(d.enabled, 1) AS enabled
            FROM accounts a
            LEFT JOIN member_details d ON d.member_id = a.id
            WHERE a.id = ? AND a.roleName = 'member'
            FOR UPDATE
            """,
            (rs, rowNum) -> new MemberState(rs.getInt("enabled")),
            memberId
        );

        if (members.isEmpty()) {
            throw new ApiProblem(404, "会员不存在或资料未补齐");
        }
        if (members.get(0).enabled() != 1) {
            throw new ApiProblem(409, "会员已停用，无法开单");
        }

        List<VehicleState> vehicles = jdbc.query(
            "SELECT memberId, plate FROM vehicles WHERE id = ? FOR UPDATE",
            (rs, rowNum) -> new VehicleState(
                rs.getString("memberId"),
                rs.getString("plate")
            ),
            vehicleId
        );

        if (vehicles.isEmpty()) {
            throw new ApiProblem(404, "车辆不存在");
        }
        if (!vehicles.get(0).memberId().equals(memberId)) {
            throw new ApiProblem(409, "车辆不属于所选会员");
        }

        Integer inactive = jdbc.queryForObject(
            "SELECT COUNT(*) FROM vehicle_profile WHERE vehicle_id = ? AND active = 0", Integer.class, vehicleId);
        if (inactive != null && inactive > 0) throw new ApiProblem(409, "车辆已停用，无法开单");

        List<ServiceState> services = jdbc.query(
            """
            SELECT name, priceFen, active
            FROM services
            WHERE id = ?
            FOR UPDATE
            """,
            (rs, rowNum) -> new ServiceState(
                rs.getString("name"),
                rs.getInt("priceFen"),
                rs.getInt("active")
            ),
            serviceId
        );

        if (services.isEmpty()) {
            throw new ApiProblem(404, "服务项目不存在");
        }
        if (services.get(0).active() != 1) {
            throw new ApiProblem(409, "服务项目已下架");
        }

        Integer conflicts = jdbc.queryForObject(
            """
            SELECT COUNT(*) FROM workorders
            WHERE vehicleId = ? AND visitDate = ? AND slot = ?
              AND status IN ('pending', 'working')
            """,
            Integer.class,
            vehicleId,
            visitDate,
            slot
        );

        if (conflicts != null && conflicts > 0) {
            throw new ApiProblem(409, "该车辆在所选时段已有工单");
        }

        if (cardId != null) {
            validateCard(cardId, memberId, serviceId);
        }

        String id = "O" + UUID.randomUUID().toString().replace("-", "");
        long createdAt = System.currentTimeMillis();
        VehicleState vehicle = vehicles.get(0);
        ServiceState service = services.get(0);

        jdbc.update(
            """
            INSERT INTO workorders (
                id, memberId, vehicleId, plate,
                serviceId, serviceName, priceFen,
                visitDate, slot, cardId, staffId,
                status, createdAt
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, 'pending', ?)
            """,
            id,
            memberId,
            vehicleId,
            vehicle.plate(),
            serviceId,
            service.name(),
            service.priceFen(),
            visitDate,
            slot,
            cardId,
            createdAt
        );

        return find(id);
    }

    @Transactional
    /** 后台执行接单、完工或取消状态流转。 */
    public WorkOrderRow transition(
            Accounts.Actor actor,
            String id,
            JsonNode body) {

        actor.allow("admin", "staff");
        ShopWrites.lock(jdbc);
        if (id == null || id.isBlank() || id.length() > 40) {
            throw new ApiProblem(400, "工单编号无效");
        }
        requireFields(body, Set.of("action"));
        String action = CardService.requiredText(
            body,
            "action",
            "工单操作",
            16
        );

        List<OrderState> orders = jdbc.query(
            """
            SELECT memberId, cardId, staffId, status
            FROM workorders
            WHERE id = ?
            FOR UPDATE
            """,
            (rs, rowNum) -> new OrderState(
                rs.getString("memberId"),
                rs.getString("cardId"),
                rs.getString("staffId"),
                rs.getString("status")
            ),
            id
        );

        if (orders.isEmpty()) {
            throw new ApiProblem(404, "工单不存在");
        }

        OrderState order = orders.get(0);

        switch (action) {
            case "accept" -> accept(actor, id, order);
            case "finish" -> finish(actor, id, order);
            case "cancel" -> cancel(actor, id, order);
            default -> throw new ApiProblem(400, "不支持的工单操作");
        }

        return find(id);
    }

    /** 会员取消自己的待接单预约。 */
    @Transactional
    public WorkOrderRow cancelForMember(Accounts.Actor actor, String id) {
        actor.allow("member");
        ShopWrites.lock(jdbc);
        var rows = jdbc.queryForList(
            "SELECT memberId, status FROM workorders WHERE id = ? FOR UPDATE", id);
        if (rows.isEmpty() || !actor.id().equals(rows.get(0).get("memberId")))
            throw new ApiProblem(404, "工单不存在");
        if (!"pending".equals(rows.get(0).get("status")))
            throw new ApiProblem(409, "只能取消自己的待接单预约");
        jdbc.update("UPDATE workorders SET status = 'canceled' WHERE id = ?", id);
        return find(id);
    }

    private void accept(Accounts.Actor actor, String id, OrderState order) {
        if (!order.status().equals("pending")) {
            throw new ApiProblem(409, "只有待接单工单可以接单");
        }
        jdbc.update(
            "UPDATE workorders SET status = 'working', staffId = ? WHERE id = ?",
            actor.id(),
            id
        );
    }

    private void finish(Accounts.Actor actor, String id, OrderState order) {
        if (!order.status().equals("working")) {
            throw new ApiProblem(409, "只有施工中的工单可以完工");
        }
        if (!actor.role().equals("admin")
                && !actor.id().equals(order.staffId())) {
            throw new ApiProblem(403, "只有接单员工或管理员可以完工");
        }

        if (order.cardId() != null) {
            int changed = jdbc.update(
                "UPDATE cards SET used = used + 1 WHERE id = ? AND used < total",
                order.cardId()
            );
            if (changed != 1) {
                throw new ApiProblem(409, "次卡剩余次数不足，无法完工");
            }
        }

        jdbc.update("UPDATE workorders SET status = 'done' WHERE id = ?", id);
    }

    private void cancel(Accounts.Actor actor, String id, OrderState order) {
        if (!Set.of("pending", "working").contains(order.status())) {
            throw new ApiProblem(409, "当前工单无法取消");
        }
        if (order.status().equals("working")
                && !actor.role().equals("admin")
                && !actor.id().equals(order.staffId())) {
            throw new ApiProblem(403, "只有接单员工或管理员可以取消施工工单");
        }
        jdbc.update(
            "UPDATE workorders SET status = 'canceled' WHERE id = ?",
            id
        );
    }

    private void validateCard(
            String cardId,
            String memberId,
            String serviceId) {

        List<CardState> cards = jdbc.query(
            """
            SELECT memberId, serviceId, total, used
            FROM cards
            WHERE id = ?
            FOR UPDATE
            """,
            (rs, rowNum) -> new CardState(
                rs.getString("memberId"),
                rs.getString("serviceId"),
                rs.getInt("total"),
                rs.getInt("used")
            ),
            cardId
        );

        if (cards.isEmpty()) {
            throw new ApiProblem(404, "次卡不存在");
        }

        CardState card = cards.get(0);
        if (!card.memberId().equals(memberId)
                || !card.serviceId().equals(serviceId)) {
            throw new ApiProblem(409, "次卡不适用于本次服务");
        }

        Integer held = jdbc.queryForObject(
            """
            SELECT COUNT(*) FROM workorders
            WHERE cardId = ? AND status IN ('pending', 'working')
            """,
            Integer.class,
            cardId
        );

        int reserved = held == null ? 0 : held;
        if (card.used() + reserved >= card.total()) {
            throw new ApiProblem(409, "次卡可用次数不足");
        }
    }

    private WorkOrderRow find(String id) {
        List<WorkOrderRow> rows = jdbc.query(
            selectColumns() + """
            FROM workorders w
            JOIN accounts m ON m.id = w.memberId
            LEFT JOIN member_details d ON d.member_id = m.id
            LEFT JOIN accounts s ON s.id = w.staffId
            WHERE w.id = ?
            """,
            WorkOrderService::mapRow,
            id
        );
        if (rows.isEmpty()) {
            throw new ApiProblem(404, "工单不存在");
        }
        return rows.get(0);
    }

    private static String selectColumns() {
        return """
            SELECT w.id, w.memberId, m.name AS memberName, d.mobile,
                   w.vehicleId, w.plate, w.serviceId, w.serviceName,
                   w.priceFen, w.visitDate, w.slot, w.cardId,
                   w.staffId, s.name AS staffName, w.status, w.createdAt
            """;
    }

    private static WorkOrderRow mapRow(
            java.sql.ResultSet rs,
            int rowNum) throws java.sql.SQLException {
        return new WorkOrderRow(
            rs.getString("id"),
            rs.getString("memberId"),
            rs.getString("memberName"),
            rs.getString("mobile"),
            rs.getString("vehicleId"),
            rs.getString("plate"),
            rs.getString("serviceId"),
            rs.getString("serviceName"),
            rs.getInt("priceFen"),
            rs.getString("visitDate"),
            rs.getString("slot"),
            rs.getString("cardId"),
            rs.getString("staffId"),
            rs.getString("staffName"),
            rs.getString("status"),
            rs.getLong("createdAt")
        );
    }

    private static void validateVisit(String dateText, String slot) {
        try {
            LocalDate date = LocalDate.parse(dateText);
            LocalDateTime now = LocalDateTime.now(ZONE);
            boolean valid = SLOTS.contains(slot)
                && !date.isAfter(now.toLocalDate().plusDays(30))
                && date.atTime(LocalTime.parse(slot)).isAfter(now);
            if (!valid) {
                throw new ApiProblem(400, "请选择未来30天内的营业时段");
            }
        } catch (DateTimeParseException e) {
            throw new ApiProblem(400, "到店日期或时段格式不正确");
        }
    }

    private static void requireFields(JsonNode body, Set<String> allowed) {
        if (body == null || !body.isObject()) {
            throw new ApiProblem(400, "请求内容必须是JSON对象");
        }
        var fields = body.propertyNames().iterator();
        while (fields.hasNext()) {
            String field = fields.next();
            if (!allowed.contains(field)) {
                throw new ApiProblem(400, "不支持的字段：" + field);
            }
        }
    }

    private static String optionalId(JsonNode body, String field) {
        JsonNode value = body.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new ApiProblem(400, "次卡编号必须是字符串");
        }
        String text = value.asString().strip();
        if (text.length() > 40) {
            throw new ApiProblem(400, "次卡编号格式不正确");
        }
        return text.isEmpty() ? null : text;
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }
}
