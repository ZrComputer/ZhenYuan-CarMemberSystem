package cn.zhenyuan.carmember;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 在同一数据库事务中保存请求摘要和响应，防止重复写入。
 *
 * <p>幂等键的作用域为“账号 + 操作 + 请求编号”。相同编号携带不同参数会返回
 * 409；完全相同的重试直接反序列化并返回首次结果。</p>
 */
@Service
public class IdempotencyService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public IdempotencyService(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** 提取并校验客户端请求编号。 */
    public static String requestId(JsonNode body) {
        if (body == null || !body.isObject()) throw new ApiProblem(400, "请求内容必须是JSON对象");
        String key = CardService.requiredText(body, "requestId", "请求编号", 80);
        if (!key.matches("[A-Za-z0-9_-]{16,80}")) throw new ApiProblem(400, "请求编号须为16至80位字母、数字、下划线或连字符");
        return key;
    }

    /** 递归排序对象字段，使语义相同但字段顺序不同的 JSON 得到同一摘要。 */
    static JsonNode canonical(JsonNode value) {
        if (value.isObject()) {
            var sorted = tools.jackson.databind.node.JsonNodeFactory.instance.objectNode();
            var names = new java.util.TreeSet<String>();
            value.propertyNames().forEach(names::add);
            names.forEach(name -> sorted.set(name, canonical(value.get(name))));
            return sorted;
        }
        if (value.isArray()) {
            var array = tools.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
            value.forEach(item -> array.add(canonical(item)));
            return array;
        }
        return value;
    }

    /**
     * 执行一次幂等命令。参数摘要、业务写入和响应保存处于同一事务。
     *
     * @param actor 操作账号
     * @param operation 稳定的操作名称
     * @param key 客户端请求编号
     * @param parameters 已去除秘密且仅包含业务字段的参数
     * @param resultType 响应反序列化类型
     * @param command 首次请求时执行的业务命令
     */
    @Transactional
    public <T> T execute(Accounts.Actor actor, String operation, String key, JsonNode parameters,
            Class<T> resultType, Supplier<T> command) {
        ShopWrites.lock(jdbc);
        String digest = Accounts.hash(canonical(parameters).toString());
        var previous = jdbc.queryForList("""
            SELECT input_hash, response_json FROM idempotency_requests
            WHERE actor_id = ? AND operation = ? AND request_key = ? FOR UPDATE
            """, actor.id(), operation, key);
        if (!previous.isEmpty()) {
            var row = previous.get(0);
            if (!digest.equals(row.get("input_hash"))) throw new ApiProblem(409, "请求编号已用于其他内容，请刷新核对");
            try {
                return json.readValue(row.get("response_json").toString(), resultType);
            } catch (JacksonException e) {
                throw new IllegalStateException("无法读取已保存的请求结果", e);
            }
        }
        T result = command.get();
        try {
            jdbc.update("""
                INSERT INTO idempotency_requests
                (actor_id, operation, request_key, input_hash, response_json, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, actor.id(), operation, key, digest, json.writeValueAsString(result), System.currentTimeMillis());
        } catch (JacksonException e) {
            throw new IllegalStateException("无法保存请求结果", e);
        }
        return result;
    }
}
