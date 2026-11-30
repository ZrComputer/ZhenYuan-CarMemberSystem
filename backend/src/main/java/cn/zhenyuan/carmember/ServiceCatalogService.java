package cn.zhenyuan.carmember;

import java.util.List;
import java.util.UUID;

import tools.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 服务项目目录的筛选、分页、新建和乐观锁更新服务。 */
@Service
public class ServiceCatalogService {

    /** 服务项目展示行；priceFen 以人民币分为单位。 */
    public record ServiceRow(
        String id,
        String name,
        String category,
        Integer minutes,
        Integer priceFen,
        Integer active
    ) {
    }

    /** 带总数和分页信息的服务项目查询结果。 */
    public record ServicePage(
        List<ServiceRow> items,
        long total,
        int page,
        int pageSize
    ) {
    }

    private final JdbcTemplate jdbc;

    public ServiceCatalogService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 按关键词、分类、上架状态和分页条件查询服务项目。 */
    @Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ
    )
    public ServicePage list(
            String keyword,
            String category,
            String activeText,
            String pageText,
            String pageSizeText) {

        String q = keyword == null ? "" : keyword.strip();
        String categoryFilter =
            category == null ? "" : category.strip();
        String activeFilter =
            activeText == null ? "" : activeText.strip();

        if (q.codePointCount(0, q.length()) > 24) {
            throw new ApiProblem(400, "查询关键词不能超过24个字符");
        }

        if (categoryFilter.codePointCount(
                0,
                categoryFilter.length()
            ) > 12) {

            throw new ApiProblem(400, "服务分类不能超过12个字符");
        }

        if (!activeFilter.isEmpty()
                && !activeFilter.equals("0")
                && !activeFilter.equals("1")) {

            throw new ApiProblem(400, "上架状态必须是0或1");
        }

        int activeValue = activeFilter.isEmpty()
            ? -1
            : Integer.parseInt(activeFilter);

        int page = positiveInt(pageText, "页码", 100000);
        int pageSize = positiveInt(
            pageSizeText,
            "每页条数",
            100
        );

        String fromAndWhere = """
            FROM services s
            WHERE (? = '' OR s.category = ?)
              AND (? = -1 OR s.active = ?)
              AND (
                  ? = ''
                  OR LOCATE(?, s.name) > 0
                  OR LOCATE(?, s.category) > 0
              )
            """;

        Long total = jdbc.queryForObject(
            "SELECT COUNT(*) " + fromAndWhere,
            Long.class,
            categoryFilter,
            categoryFilter,
            activeValue,
            activeValue,
            q,
            q,
            q
        );

        long offset = (long) (page - 1) * pageSize;

        List<ServiceRow> items = jdbc.query(
            """
            SELECT
                s.id,
                s.name,
                s.category,
                s.minutes,
                s.priceFen,
                s.active
            """ + fromAndWhere + """
            ORDER BY
                s.active DESC,
                s.category,
                s.name,
                s.id
            LIMIT ? OFFSET ?
            """,
            (rs, rowNum) -> new ServiceRow(
                rs.getString("id"),
                rs.getString("name"),
                rs.getString("category"),
                rs.getObject("minutes", Integer.class),
                rs.getObject("priceFen", Integer.class),
                rs.getObject("active", Integer.class)
            ),
            categoryFilter,
            categoryFilter,
            activeValue,
            activeValue,
            q,
            q,
            q,
            pageSize,
            offset
        );

        return new ServicePage(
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
    /** 创建服务项目并验证分类、时长、分价和状态。 */
    @Transactional
    public ServiceRow create(JsonNode body) {
        ShopWrites.lock(jdbc);
        if (body == null || !body.isObject()) {
            throw new ApiProblem(400, "请求内容必须是JSON对象");
        }

        var fields = body.propertyNames().iterator();

        while (fields.hasNext()) {
            String field = fields.next();

            if (!field.equals("name")
                    && !field.equals("category")
                    && !field.equals("minutes")
                    && !field.equals("priceFen")
                    && !field.equals("active")) {

                throw new ApiProblem(400, "不支持的字段：" + field);
            }
        }

        String name = requiredText(body, "name", "服务名称");
        String category = requiredText(body, "category", "服务分类");

        if (name.codePointCount(0, name.length()) > 24) {
            throw new ApiProblem(400, "服务名称不能超过24个字符");
        }

        if (name.codePoints().anyMatch(Character::isISOControl)) {
            throw new ApiProblem(
                400,
                "服务名称不能包含换行等控制字符"
            );
        }

        if (category.codePointCount(0, category.length()) > 12) {
            throw new ApiProblem(400, "服务分类不能超过12个字符");
        }

        if (category.codePoints().anyMatch(Character::isISOControl)) {
            throw new ApiProblem(
                400,
                "服务分类不能包含换行等控制字符"
            );
        }

        int minutes = requiredInt(
            body,
            "minutes",
            "服务时长",
            1,
            600
        );

        int priceFen = requiredInt(
            body,
            "priceFen",
            "服务价格",
            0,
            9999999
        );

        int active = optionalActive(body);

        String id = "S"
            + UUID.randomUUID().toString().replace("-", "");

        jdbc.update(
            """
            INSERT INTO services (
                id,
                name,
                category,
                minutes,
                priceFen,
                active
            )
            VALUES (?, ?, ?, ?, ?, ?)
            """,
            id,
            name,
            category,
            minutes,
            priceFen,
            active
        );

        return new ServiceRow(
            id,
            name,
            category,
            minutes,
            priceFen,
            active
        );
    }

    /** 按 version 乐观锁修改服务项目。 */
    @Transactional
    public ServiceRow update(String id, JsonNode body) {
        ShopWrites.lock(jdbc);
        if (id == null || id.isBlank() || id.length() > 40) {
            throw new ApiProblem(400, "服务编号无效");
        }

        validateObject(body);

        String name = requiredText(body, "name", "服务名称");
        String category = requiredText(body, "category", "服务分类");
        validateLabels(name, category);

        int minutes = requiredInt(body, "minutes", "服务时长", 1, 600);
        int priceFen = requiredInt(
            body,
            "priceFen",
            "服务价格",
            0,
            9999999
        );
        int active = requiredInt(body, "active", "上架状态", 0, 1);

        List<String> existing = jdbc.queryForList(
            "SELECT id FROM services WHERE id = ? FOR UPDATE",
            String.class,
            id
        );

        if (existing.isEmpty()) {
            throw new ApiProblem(404, "服务项目不存在");
        }

        jdbc.update(
            """
            UPDATE services
            SET name = ?, category = ?, minutes = ?, priceFen = ?, active = ?
            WHERE id = ?
            """,
            name,
            category,
            minutes,
            priceFen,
            active,
            id
        );

        return new ServiceRow(
            id,
            name,
            category,
            minutes,
            priceFen,
            active
        );
    }

    private static void validateObject(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw new ApiProblem(400, "请求内容必须是JSON对象");
        }

        var fields = body.propertyNames().iterator();

        while (fields.hasNext()) {
            String field = fields.next();

            if (!field.equals("name")
                    && !field.equals("category")
                    && !field.equals("minutes")
                    && !field.equals("priceFen")
                    && !field.equals("active")) {
                throw new ApiProblem(400, "不支持的字段：" + field);
            }
        }
    }

    private static void validateLabels(String name, String category) {
        if (name.codePointCount(0, name.length()) > 24) {
            throw new ApiProblem(400, "服务名称不能超过24个字符");
        }

        if (name.codePoints().anyMatch(Character::isISOControl)) {
            throw new ApiProblem(400, "服务名称不能包含换行等控制字符");
        }

        if (category.codePointCount(0, category.length()) > 12) {
            throw new ApiProblem(400, "服务分类不能超过12个字符");
        }

        if (category.codePoints().anyMatch(Character::isISOControl)) {
            throw new ApiProblem(400, "服务分类不能包含换行等控制字符");
        }
    }

    private static String requiredText(
            JsonNode body,
            String field,
            String label) {

        JsonNode value = body.get(field);

        if (value == null || !value.isTextual()) {
            throw new ApiProblem(
                400,
                label + "必须填写，且必须是字符串"
            );
        }

        String text = value.asString().strip();

        if (text.isEmpty()) {
            throw new ApiProblem(400, label + "不能为空");
        }

        return text;
    }

    private static int requiredInt(
            JsonNode body,
            String field,
            String label,
            int min,
            int max) {

        JsonNode value = body.get(field);

        if (value == null
                || !value.isIntegralNumber()
                || !value.canConvertToInt()) {

            throw new ApiProblem(
                400,
                label + "必须是整数"
            );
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

    private static int optionalActive(JsonNode body) {
        JsonNode value = body.get("active");

        if (value == null) {
            return 1;
        }

        if (!value.isIntegralNumber()
                || !value.canConvertToInt()
                || (value.intValue() != 0
                    && value.intValue() != 1)) {

            throw new ApiProblem(400, "上架状态必须是数字0或1");
        }

        return value.intValue();
    }
}
