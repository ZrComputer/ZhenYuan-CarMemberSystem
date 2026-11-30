package cn.zhenyuan.carmember;

import java.util.List;
import java.util.UUID;

import tools.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 会员服务次卡的查询、发放、占用和可用次数计算服务。 */
@Service
public class CardService {

    /**
     * 次卡展示行；remaining 为账面剩余次数，held 为活跃工单占用次数，
     * available 为当前真正可预约次数。
     */
    public record CardRow(
        String id,
        String memberId,
        String memberName,
        String mobile,
        String serviceId,
        String serviceName,
        Integer total,
        Integer used,
        Integer remaining,
        Integer held,
        Integer available,
        Long createdAt
    ) {
    }

    /** 带总数和分页信息的次卡查询结果。 */
    public record CardPage(
        List<CardRow> items,
        long total,
        int page,
        int pageSize
    ) {
    }

    private record MemberOwner(String name, String mobile, int enabled) {
    }

    private record ServiceOwner(String name, int active) {
    }

    private final JdbcTemplate jdbc;
    private final IdempotencyService requests;

    public CardService(JdbcTemplate jdbc, IdempotencyService requests) {
        this.jdbc = jdbc;
        this.requests = requests;
    }

    /** 使用可重复读快照分页查询次卡，避免列表与总数来自不同数据版本。 */
    @Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ
    )
    public CardPage list(
            String keyword,
            String memberId,
            String serviceId,
            String pageText,
            String pageSizeText) {

        String q = clean(keyword);
        String member = clean(memberId);
        String service = clean(serviceId);

        if (q.codePointCount(0, q.length()) > 40
                || member.length() > 40
                || service.length() > 40) {
            throw new ApiProblem(400, "查询条件过长");
        }

        int page = positiveInt(pageText, "页码", 100000);
        int pageSize = positiveInt(pageSizeText, "每页条数", 100);

        String fromAndWhere = """
            FROM cards c
            JOIN accounts a ON a.id = c.memberId
            LEFT JOIN member_details d ON d.member_id = a.id
            WHERE (? = '' OR c.memberId = ?)
              AND (? = '' OR c.serviceId = ?)
              AND (
                  ? = ''
                  OR LOCATE(?, c.id) > 0
                  OR LOCATE(?, c.serviceName) > 0
                  OR LOCATE(?, a.name) > 0
                  OR LOCATE(?, d.mobile) > 0
              )
            """;

        Object[] filters = {
            member, member,
            service, service,
            q, q, q, q, q
        };

        Long total = jdbc.queryForObject(
            "SELECT COUNT(*) " + fromAndWhere,
            Long.class,
            filters
        );

        long offset = (long) (page - 1) * pageSize;

        List<CardRow> items = jdbc.query(
            """
            SELECT c.id, c.memberId, a.name AS memberName, d.mobile,
                   c.serviceId, c.serviceName, c.total, c.used,
                   c.total - c.used AS remaining,
                   (SELECT COUNT(*) FROM workorders w WHERE w.cardId = c.id
                       AND w.status IN ('pending', 'working')) AS held,
                   c.createdAt
            """ + fromAndWhere + """
            ORDER BY c.createdAt DESC, c.id
            LIMIT ? OFFSET ?
            """,
            (rs, rowNum) -> new CardRow(
                rs.getString("id"),
                rs.getString("memberId"),
                rs.getString("memberName"),
                rs.getString("mobile"),
                rs.getString("serviceId"),
                rs.getString("serviceName"),
                rs.getInt("total"),
                rs.getInt("used"),
                rs.getInt("remaining"),
                rs.getInt("held"),
                Math.max(0, rs.getInt("remaining") - rs.getInt("held")),
                rs.getLong("createdAt")
            ),
            member, member,
            service, service,
            q, q, q, q, q,
            pageSize, offset
        );

        return new CardPage(
            items,
            total == null ? 0L : total,
            page,
            pageSize
        );
    }

    /**
     * 幂等发放次卡；仅管理员可调用，并验证会员、服务状态和请求编号。
     */
    @Transactional
    public CardRow issue(Accounts.Actor actor, JsonNode body) {
        actor.allow("admin");
        requireObject(body, "memberId", "serviceId", "total", "requestId");

        String memberId = requiredText(body, "memberId", "会员编号", 40);
        String serviceId = requiredText(body, "serviceId", "服务编号", 40);
        int total = requiredInt(body, "total", "次卡次数", 1, 100);

        String requestId = IdempotencyService.requestId(body);
        var parameters = tools.jackson.databind.json.JsonMapper.builder().build().createObjectNode()
            .put("memberId", memberId).put("serviceId", serviceId).put("total", total);
        return requests.execute(actor, "cards.issue", requestId, parameters, CardRow.class,
            () -> issueOnce(actor, memberId, serviceId, total));
    }

    private CardRow issueOnce(Accounts.Actor actor, String memberId, String serviceId, int total) {

        List<MemberOwner> members = jdbc.query(
            """
            SELECT a.name, d.mobile, COALESCE(d.enabled, 1) AS enabled
            FROM accounts a
            LEFT JOIN member_details d ON d.member_id = a.id
            WHERE a.id = ? AND a.roleName = 'member'
            FOR UPDATE
            """,
            (rs, rowNum) -> new MemberOwner(
                rs.getString("name"),
                rs.getString("mobile"),
                rs.getInt("enabled")
            ),
            memberId
        );

        if (members.isEmpty()) {
            throw new ApiProblem(404, "会员不存在或资料未补齐");
        }

        if (members.get(0).enabled() != 1) {
            throw new ApiProblem(409, "会员已停用，无法发放次卡");
        }

        List<ServiceOwner> services = jdbc.query(
            "SELECT name, active FROM services WHERE id = ? FOR UPDATE",
            (rs, rowNum) -> new ServiceOwner(
                rs.getString("name"),
                rs.getInt("active")
            ),
            serviceId
        );

        if (services.isEmpty()) {
            throw new ApiProblem(404, "服务项目不存在");
        }

        if (services.get(0).active() != 1) {
            throw new ApiProblem(409, "服务项目已下架，无法发卡");
        }

        String id = "C" + UUID.randomUUID().toString().replace("-", "");
        long createdAt = System.currentTimeMillis();

        jdbc.update(
            """
            INSERT INTO cards (
                id, memberId, serviceId, serviceName,
                total, used, issuedBy, createdAt
            ) VALUES (?, ?, ?, ?, ?, 0, ?, ?)
            """,
            id,
            memberId,
            serviceId,
            services.get(0).name(),
            total,
            actor.id(),
            createdAt
        );

        MemberOwner member = members.get(0);

        return new CardRow(
            id,
            memberId,
            member.name(),
            member.mobile(),
            serviceId,
            services.get(0).name(),
            total,
            0,
            total,
            0,
            total,
            createdAt
        );
    }

    private static void requireObject(JsonNode body, String... allowed) {
        if (body == null || !body.isObject()) {
            throw new ApiProblem(400, "请求内容必须是JSON对象");
        }

        var names = java.util.Set.of(allowed);
        var fields = body.propertyNames().iterator();

        while (fields.hasNext()) {
            String field = fields.next();
            if (!names.contains(field)) {
                throw new ApiProblem(400, "不支持的字段：" + field);
            }
        }
    }

    static String requiredText(
            JsonNode body,
            String field,
            String label,
            int max) {
        JsonNode value = body.get(field);
        if (value == null || !value.isTextual()) {
            throw new ApiProblem(400, label + "必须填写，且必须是字符串");
        }
        String text = value.asString().strip();
        if (text.isEmpty() || text.length() > max) {
            throw new ApiProblem(400, label + "格式不正确");
        }
        return text;
    }

    static int requiredInt(
            JsonNode body,
            String field,
            String label,
            int min,
            int max) {
        JsonNode value = body.get(field);
        if (value == null || !value.isIntegralNumber()
                || !value.canConvertToInt()) {
            throw new ApiProblem(400, label + "必须是整数");
        }
        int number = value.intValue();
        if (number < min || number > max) {
            throw new ApiProblem(
                400,
                label + "必须是" + min + "～" + max + "之间的整数"
            );
        }
        return number;
    }

    static int positiveInt(String text, String label, int max) {
        if (text == null || !text.matches("[1-9][0-9]{0,5}")) {
            throw new ApiProblem(400, label + "必须是有效的正整数");
        }
        int value = Integer.parseInt(text);
        if (value > max) {
            throw new ApiProblem(400, label + "不能超过" + max);
        }
        return value;
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }
}
