package cn.zhenyuan.carmember;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import org.springframework.dao.DuplicateKeyException;

/** 会员档案的分页查询、线下建档和乐观锁更新服务。 */
@Service
public class MemberService {
    /** 会员列表行；version 用于更新时的并发控制。 */
    public record MemberRow(
        String id,
        String name,
        String mobile,
        Integer enabled,
        Long version
    ) {
    }

    /** 带总数和分页信息的会员查询结果。 */
    public record MemberPage(
        List<MemberRow> items,
        long total,
        int page,
        int pageSize
    ) {
    }

    private final JdbcTemplate jdbc;

    public MemberService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 查询全部状态的会员，保留给旧调用方使用。 */
    @Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ
    )
    public MemberPage list(
            String keyword,
            String pageText,
            String pageSizeText) {
        return list(keyword, pageText, pageSizeText, null);
    }

    /** 按关键词、启用状态和分页条件查询会员。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MemberPage list(String keyword, String pageText, String pageSizeText, String enabledText) {

        String enabled = enabledText == null ? "" : enabledText.strip();
        if (!enabled.isEmpty() && !enabled.equals("0") && !enabled.equals("1"))
            throw new ApiProblem(400, "会员状态必须是0或1");
        int enabledValue = enabled.isEmpty() ? -1 : Integer.parseInt(enabled);

        String q = keyword == null ? "" : keyword.strip();

        if (q.codePointCount(0, q.length()) > 24) {
            throw new ApiProblem(400, "查询关键词不能超过24个字符");
        }

        int page = positiveInt(pageText, "页码", 100000);
        int pageSize = positiveInt(pageSizeText, "每页条数", 100);

        String fromAndWhere = """
            FROM accounts a
            LEFT JOIN member_details d ON d.member_id = a.id
            WHERE a.roleName = 'member'
              AND (? = -1 OR COALESCE(d.enabled, 1) = ?)
              AND (
                  ? = ''
                  OR LOCATE(?, a.name) > 0
                  OR LOCATE(?, d.mobile) > 0
              )
            """;

        Long total = jdbc.queryForObject(
            "SELECT COUNT(*) " + fromAndWhere,
            Long.class,
            enabledValue, enabledValue, q, q, q
        );

        long offset = (long) (page - 1) * pageSize;

        List<MemberRow> items = jdbc.query(
            """
            SELECT a.id, a.name, d.mobile, d.enabled, d.version
            """ + fromAndWhere + """
            ORDER BY a.name, a.id
            LIMIT ? OFFSET ?
            """,
            (rs, rowNum) -> new MemberRow(
                rs.getString("id"),
                rs.getString("name"),
                rs.getString("mobile"),
                rs.getObject("enabled", Integer.class),
                rs.getObject("version", Long.class)
            ),
            enabledValue, enabledValue, q, q, q, pageSize, offset
        );

        return new MemberPage(
            items,
            total == null ? 0L : total,
            page,
            pageSize
        );
    }

    private static int positiveInt(
            String text,
            String label,
            int max) {

        if (text == null || !text.matches("[1-9][0-9]{0,5}")) {
            throw new ApiProblem(
                400,
                label + "必须是1～" + max + "之间的整数"
            );
        }

        int value = Integer.parseInt(text);

        if (value > max) {
            throw new ApiProblem(
                400,
                label + "必须是1～" + max + "之间的整数"
            );
        }

        return value;
    }

    /** 创建使用 {@code offline:} 身份占位的线下会员档案。 */
    @Transactional
    public MemberRow create(JsonNode body) {
        ShopWrites.lock(jdbc);
        if (body == null || !body.isObject()) {
            throw new ApiProblem(400, "请求内容必须是JSON对象");
        }

        var fields = body.propertyNames().iterator();

        while (fields.hasNext()) {
            String field = fields.next();

            if (!field.equals("name") && !field.equals("mobile")) {
                throw new ApiProblem(400, "不支持的字段：" + field);
            }
        }

        String name = requiredText(body, "name", "姓名");
        String mobile = requiredText(body, "mobile", "手机号");

        if (name.codePointCount(0, name.length()) > 24) {
            throw new ApiProblem(400, "姓名不能超过24个字符");
        }

        if (name.codePoints().anyMatch(Character::isISOControl)) {
            throw new ApiProblem(400, "姓名不能包含换行等控制字符");
        }

        if (!mobile.matches("1[0-9]{10}")) {
            throw new ApiProblem(400, "请输入以1开头的11位手机号");
        }

        String id = "M"
            + UUID.randomUUID().toString().replace("-", "");

        jdbc.update(
            """
            INSERT INTO accounts (id, openId, name, roleName)
            VALUES (?, ?, ?, ?)
            """,
            id,
            "offline:" + id,
            name,
            "member"
        );

        try {
            jdbc.update(
                """
                INSERT INTO member_details (member_id, mobile, enabled)
                VALUES (?, ?, 1)
                """,
                id,
                mobile
            );
        } catch (DuplicateKeyException e) {
            throw new ApiProblem(409, "该手机号已登记，请查询已有会员");
        }

        return new MemberRow(id, name, mobile, 1, 0L);
    }

    private static String requiredText(
            JsonNode body,
            String field,
            String label) {

        JsonNode value = body.get(field);

        if (value == null || !value.isTextual()) {
            throw new ApiProblem(400, label + "必须填写，且必须是字符串");
        }

        String text = value.asString().strip();

        if (text.isEmpty()) {
            throw new ApiProblem(400, label + "不能为空");
        }

        return text;
    }

    /** 按 version 乐观锁更新姓名、手机号和启用状态。 */
    @Transactional
    public MemberRow update(String id, JsonNode body) {
        ShopWrites.lock(jdbc);
        if (id == null || id.isBlank() || id.length() > 40) {
            throw new ApiProblem(400, "会员编号无效");
        }

        if (body == null || !body.isObject()) {
            throw new ApiProblem(400, "请求内容必须是JSON对象");
        }

        var fields = body.propertyNames().iterator();

        while (fields.hasNext()) {
            String field = fields.next();

            if (!field.equals("name")
                    && !field.equals("mobile")
                    && !field.equals("enabled")
                    && !field.equals("version")) {
                throw new ApiProblem(400, "不支持的字段：" + field);
            }
        }

        String name = requiredText(body, "name", "姓名");
        String mobile = requiredText(body, "mobile", "手机号");

        if (name.codePointCount(0, name.length()) > 24) {
            throw new ApiProblem(400, "姓名不能超过24个字符");
        }

        if (name.codePoints().anyMatch(Character::isISOControl)) {
            throw new ApiProblem(400, "姓名不能包含换行等控制字符");
        }

        if (!mobile.matches("1[0-9]{10}")) {
            throw new ApiProblem(400, "请输入以1开头的11位手机号");
        }

        JsonNode enabledNode = body.path("enabled");

        if (!enabledNode.isIntegralNumber()
                || !enabledNode.canConvertToInt()
                || (enabledNode.intValue() != 0
                    && enabledNode.intValue() != 1)) {
            throw new ApiProblem(400, "会员状态必须是数字0或1");
        }

        JsonNode versionNode = body.path("version");

        if (!versionNode.isIntegralNumber()
                || !versionNode.canConvertToLong()
                || versionNode.longValue() < 0
                || versionNode.longValue() == Long.MAX_VALUE) {
            throw new ApiProblem(400, "资料版本号无效，请刷新后重试");
        }

        int enabled = enabledNode.intValue();
        long version = versionNode.longValue();

        var accounts = jdbc.queryForList(
            """
            SELECT id FROM accounts
            WHERE id = ? AND roleName = 'member'
            FOR UPDATE
            """,
            String.class,
            id
        );

        if (accounts.isEmpty()) {
            throw new ApiProblem(404, "会员不存在");
        }

        var versions = jdbc.queryForList(
            """
            SELECT version FROM member_details
            WHERE member_id = ?
            FOR UPDATE
            """,
            Long.class,
            id
        );

        if (versions.isEmpty()) {
            throw new ApiProblem(409, "会员资料未补齐，暂时无法编辑");
        }

        if (versions.get(0).longValue() != version) {
            throw new ApiProblem(409, "会员资料已更新，请刷新后重新编辑");
        }

        jdbc.update(
            "UPDATE accounts SET name = ? WHERE id = ?",
            name,
            id
        );

        try {
            int changed = jdbc.update(
                """
                UPDATE member_details
                SET mobile = ?, enabled = ?, version = version + 1
                WHERE member_id = ? AND version = ?
                """,
                mobile,
                enabled,
                id,
                version
            );

            if (changed != 1) {
                throw new ApiProblem(
                    409,
                    "会员资料已更新，请刷新后重新编辑"
                );
            }
        } catch (DuplicateKeyException e) {
            throw new ApiProblem(409, "该手机号已登记，请使用其他手机号");
        }

        if (enabled == 0) {
            jdbc.update(
                "DELETE FROM sessions WHERE accountId = ?",
                id
            );
        }

        return new MemberRow(id, name, mobile, enabled, version + 1);
    }
}
