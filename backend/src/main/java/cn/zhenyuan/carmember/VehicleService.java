package cn.zhenyuan.carmember;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import tools.jackson.databind.JsonNode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 车辆档案的分页查询、后台登记和会员自助登记服务。 */
@Service
public class VehicleService {

    /** 车辆及其会员归属的展示行。 */
    public record VehicleRow(
        String id,
        String memberId,
        String plate,
        String model,
        String memberName,
        String mobile,
        Integer memberEnabled
    ) {
    }

    /** 带总数和分页信息的车辆查询结果。 */
    public record VehiclePage(
        List<VehicleRow> items,
        long total,
        int page,
        int pageSize
    ) {
    }

    private final JdbcTemplate jdbc;

    public VehicleService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 按关键词、会员和分页条件查询车辆。 */
    @Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ
    )
    public VehiclePage list(
            String keyword,
            String memberId,
            String pageText,
            String pageSizeText) {

        String q = keyword == null ? "" : keyword.strip();
        String ownerId = memberId == null ? "" : memberId.strip();

        if (q.codePointCount(0, q.length()) > 32) {
            throw new ApiProblem(400, "查询关键词不能超过32个字符");
        }

        if (ownerId.length() > 40) {
            throw new ApiProblem(400, "会员编号不能超过40个字符");
        }

        int page = positiveInt(pageText, "页码", 100000);
        int pageSize = positiveInt(pageSizeText, "每页条数", 100);

        String fromAndWhere = """
            FROM vehicles v
            JOIN accounts a ON a.id = v.memberId
            LEFT JOIN member_details d ON d.member_id = a.id
            WHERE a.roleName = 'member'
              AND (? = '' OR v.memberId = ?)
              AND (
                  ? = ''
                  OR LOCATE(?, v.plate) > 0
                  OR LOCATE(?, v.model) > 0
                  OR LOCATE(?, a.name) > 0
                  OR LOCATE(?, d.mobile) > 0
              )
            """;

        Long total = jdbc.queryForObject(
            "SELECT COUNT(*) " + fromAndWhere,
            Long.class,
            ownerId, ownerId,
            q, q, q, q, q
        );

        long offset = (long) (page - 1) * pageSize;

        List<VehicleRow> items = jdbc.query(
            """
            SELECT
                v.id,
                v.memberId,
                v.plate,
                v.model,
                a.name AS memberName,
                d.mobile,
                d.enabled AS memberEnabled
            """ + fromAndWhere + """
            ORDER BY v.plate, v.id
            LIMIT ? OFFSET ?
            """,
            (rs, rowNum) -> new VehicleRow(
                rs.getString("id"),
                rs.getString("memberId"),
                rs.getString("plate"),
                rs.getString("model"),
                rs.getString("memberName"),
                rs.getString("mobile"),
                rs.getObject("memberEnabled", Integer.class)
            ),
            ownerId, ownerId,
            q, q, q, q, q,
            pageSize, offset
        );

        return new VehiclePage(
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
    private record MemberOwner(
        String id,
        String name
    ) {
    }

    private record MemberDetail(
        String mobile,
        int enabled
    ) {
    }

    /** 后台为指定启用会员登记车辆，并阻止重复车牌。 */
    @Transactional
    public VehicleRow create(JsonNode body) {
        ShopWrites.lock(jdbc);
        if (body == null || !body.isObject()) {
            throw new ApiProblem(400, "请求内容必须是JSON对象");
        }

        var fields = body.propertyNames().iterator();

        while (fields.hasNext()) {
            String field = fields.next();

            if (!field.equals("memberId")
                    && !field.equals("plate")
                    && !field.equals("model")) {
                throw new ApiProblem(400, "不支持的字段：" + field);
            }
        }

        String memberId = requiredText(body, "memberId", "会员编号");
        String plate = requiredText(body, "plate", "车牌号")
            .toUpperCase(Locale.ROOT);
        String model = requiredText(body, "model", "车型");

        if (memberId.length() > 40) {
            throw new ApiProblem(400, "会员编号不能超过40个字符");
        }

        String platePattern =
            "[京津沪渝冀豫云辽黑湘皖鲁新苏浙赣鄂桂甘晋蒙陕吉闽贵粤青藏川宁琼]"
            + "[A-HJ-NP-Z][A-HJ-NP-Z0-9]{4,5}[A-HJ-NP-Z0-9挂学警港澳]";

        if (!plate.matches(platePattern)) {
            throw new ApiProblem(400, "车牌号格式不正确");
        }

        if (model.codePointCount(0, model.length()) > 32) {
            throw new ApiProblem(400, "车型不能超过32个字符");
        }

        if (model.codePoints().anyMatch(Character::isISOControl)) {
            throw new ApiProblem(400, "车型不能包含换行等控制字符");
        }

        List<MemberOwner> owners = jdbc.query(
            """
            SELECT id, name
            FROM accounts
            WHERE id = ? AND roleName = 'member'
            FOR UPDATE
            """,
            (rs, rowNum) -> new MemberOwner(
                rs.getString("id"),
                rs.getString("name")
            ),
            memberId
        );

        if (owners.isEmpty()) {
            throw new ApiProblem(404, "会员不存在");
        }

        List<MemberDetail> details = jdbc.query(
            """
            SELECT mobile, enabled
            FROM member_details
            WHERE member_id = ?
            FOR UPDATE
            """,
            (rs, rowNum) -> new MemberDetail(
                rs.getString("mobile"),
                rs.getInt("enabled")
            ),
            memberId
        );

        MemberOwner owner = owners.get(0);
        MemberDetail detail = details.isEmpty() ? new MemberDetail(null, 1) : details.get(0);

        if (detail.enabled() != 1) {
            throw new ApiProblem(409, "会员已停用，无法绑定车辆");
        }

        String id = "V"
            + UUID.randomUUID().toString().replace("-", "");

        try {
            jdbc.update(
                """
                INSERT INTO vehicles (id, memberId, plate, model)
                VALUES (?, ?, ?, ?)
                """,
                id,
                memberId,
                plate,
                model
            );
        } catch (DuplicateKeyException e) {
            throw new ApiProblem(409, "该车牌已登记，请查询已有车辆");
        }

        return new VehicleRow(
            id,
            memberId,
            plate,
            model,
            owner.name(),
            detail.mobile(),
            detail.enabled()
        );
    }

    @Transactional
    /** 会员为自己登记车辆，忽略客户端提交的其他会员编号。 */
    public VehicleRow createForMember(Accounts.Actor actor, JsonNode body) {
        actor.allow("member");
        if (body == null || !body.isObject()) throw new ApiProblem(400, "请求内容必须是JSON对象");
        var input = tools.jackson.databind.json.JsonMapper.builder().build().createObjectNode();
        input.put("memberId", actor.id());
        for (String field : new String[]{"plate", "model"}) {
            if (body.has(field)) input.set(field, body.get(field));
        }
        return create(input);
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
}
