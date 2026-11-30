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

/** 工作台写入处理器共用的数据库查询与输入校验工具。 */
abstract class WorkshopWrites {
    final JdbcTemplate jdbc;
    WorkshopWrites(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    /** 活跃工单状态条件，仅可拼接到项目内固定 SQL。 */
    static final String ACTIVE = "status IN ('pending','working')";

    /** 判断固定查询是否至少命中一行。 */
    boolean exists(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args) > 0;
    }
    /** 查询唯一一行，否则返回指定业务错误。 */
    Map<String,Object> one(String sql, String message, Object... args) {
        var rows = jdbc.queryForList(sql, args);
        require(rows.size() == 1, message);
        return rows.get(0);
    }
    /** 读取必填文本并限制字符长度。 */
    static String text(JsonNode body, String key, int max) {
        String value = body.path(key).isTextual() ? body.path(key).stringValue().strip() : "";
        require(!value.isEmpty() && value.length() <= max, "字段格式有误：" + key);
        return value;
    }
    /** 读取指定闭区间内的整数。 */
    static int number(JsonNode body, String key, int min, int max) {
        var node = body.path(key);
        require(node.isIntegralNumber() && node.canConvertToInt() && node.intValue() >= min && node.intValue() <= max,
            "数值超出允许范围：" + key);
        return node.intValue();
    }
    /** 读取可为空、最长 40 字符的关联对象编号。 */
    static String optionalId(JsonNode body, String key) {
        String value = body.path(key).asString("");
        require(value.length() <= 40, "编号格式有误");
        return value.isEmpty() ? null : value;
    }

}
