package cn.zhenyuan.carmember;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 统一管理账号身份、角色授权和登录会话。
 *
 * <p>会员通过微信 OpenID 登录；后台工作账号的密码认证由 {@link WebAccounts}
 * 负责，认证成功后同样通过本服务签发会话令牌。数据库只保存令牌的 SHA-256
 * 摘要，不保存可直接用于登录的明文令牌。</p>
 *
 * <p>该服务还提供门店级写锁。需要同时修改多张业务表的事务应先调用
 * {@link #lockShop()}，以避免不同入口并发写入造成重复扣减或状态覆盖。</p>
 */
@Service
public class Accounts {
    private static final int SESSION_TOKEN_BYTES = 32;
    private static final int MIN_SESSION_DAYS = 1;
    private static final int MAX_SESSION_DAYS = 30;
    private static final Pattern BEARER_TOKEN = Pattern.compile("Bearer [A-Za-z0-9_-]{43}");

    /**
     * 当前请求对应的账号身份快照。
     *
     * @param id   账号主键；会员通常以 M 开头，工作账号以 W 开头
     * @param name 账号显示名称
     * @param role 角色名称，只允许 member、staff 或 admin
     */
    record Actor(String id, String name, String role) {

        /**
         * 校验当前账号是否具有给定角色之一。
         *
         * @param roles 允许访问的角色集合
         * @throws ApiProblem 当前角色不在允许集合中时抛出 403 错误
         */
        void allow(String... roles) {
            if (!Arrays.asList(roles).contains(role)) {
                throw new ApiProblem(403, "当前账号无操作权限");
            }
        }
    }

    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();

    /** 会话有效期，最终会被限制在 1 至 30 天之间。 */
    @Value("${car.session-days:7}")
    private int sessionDays;

    public Accounts(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 生成带业务前缀的随机主键。
     *
     * <p>返回值由前缀和去除连字符的 UUID 组成。前缀用于区分会员、订单、
     * 日志等不同业务实体。前缀本身不能替代角色校验；后台授权流程只把它作为
     * 工作账号类型的附加检查。</p>
     *
     * @param prefix 业务实体前缀
     * @return 带前缀的随机主键
     */
    static String id(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "");
    }

    /**
     * 获取门店级数据库写锁。
     *
     * <p>调用方必须已处于事务中；锁会在当前事务提交或回滚时释放。</p>
     */
    void lockShop() {
        ShopWrites.lock(jdbc);
    }

    /**
     * 验证后台工作账号及其模块权限。
     *
     * <p>仅 admin 和 staff 角色可以进入后台，且账号主键必须属于工作账号。
     * staff 如果在 {@code module_grants} 中被明确禁用当前模块，将被拒绝；
     * admin 不受单个模块授权记录限制。</p>
     *
     * @param authorization HTTP Authorization 请求头
     * @param module        待访问的模块标识
     * @return 已通过身份、角色和模块权限校验的账号
     * @throws ApiProblem 会话无效、账号类型不符或模块未授权时抛出
     */
    Actor manage(String authorization, String module) {
        Actor actor = resolve(authorization);
        actor.allow("admin", "staff");

        if (!actor.id().startsWith("W")) {
            throw new ApiProblem(403, "请使用工作账号");
        }

        Integer blocked = jdbc.queryForObject(
            "SELECT COUNT(*) FROM module_grants WHERE account_id = ? AND module_id = ? AND enabled = 0",
            Integer.class,
            actor.id(),
            module
        );

        if (actor.role().equals("staff") && blocked != null && blocked > 0) {
            throw new ApiProblem(403, "该岗位未获授权");
        }

        return actor;
    }

    /**
     * 使用微信 OpenID 登录会员账号。
     *
     * <p>{@code openId} 必须来自服务端完成的微信登录凭证交换，不能直接信任
     * 客户端自行提交的任意字符串。首次登录时会自动建立会员账号；已停用会员
     * 不允许签发新会话。</p>
     *
     * @param openId 微信小程序用户的 OpenID
     * @return 仅在本次响应中返回的明文会话令牌
     * @throws ApiProblem 会员账号已停用时抛出 403 错误
     */
    @Transactional
    public String login(String openId) {
        lockShop();

        var ids = jdbc.queryForList(
            "SELECT id FROM accounts WHERE openId = ?",
            String.class,
            openId
        );

        String accountId = ids.isEmpty() ? id("M") : ids.get(0);
        if (ids.isEmpty()) {
            jdbc.update(
                "INSERT INTO accounts (id, openId, name, roleName) VALUES (?, ?, ?, 'member')",
                accountId,
                openId,
                "车主" + accountId.substring(1, 5).toUpperCase(Locale.ROOT)
            );
        }

        Integer disabled = jdbc.queryForObject(
            "SELECT COUNT(*) FROM member_details WHERE member_id = ? AND enabled = 0",
            Integer.class,
            accountId
        );
        if (disabled != null && disabled > 0) {
            throw new ApiProblem(403, "会员已停用，请联系门店");
        }

        return issueSession(accountId);
    }

    /**
     * 计算字符串的 SHA-256 十六进制摘要。
     *
     * <p>用于会话令牌、兑换码和幂等参数的不可逆索引。该方法不提供密码所需的
     * 慢哈希能力，账号密码应继续由 {@link PasswordDigests} 处理。</p>
     *
     * @param value 待摘要的原始字符串
     * @return 64 位小写十六进制摘要
     */
    static String hash(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8));

            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 是 Java 运行时必须提供的算法，缺失说明运行环境不可用。
            throw new IllegalStateException(e);
        }
    }

    /**
     * 为指定账号签发新的随机会话令牌。
     *
     * <p>令牌使用 32 字节安全随机数生成，并以无填充 Base64 URL 格式返回。
     * 数据库只保存其哈希摘要。签发前会顺带删除已经过期的会话记录。</p>
     *
     * @param accountId 已存在的账号主键
     * @return 43 字符的明文会话令牌
     */
    String issueSession(String accountId) {
        byte[] bytes = new byte[SESSION_TOKEN_BYTES];
        random.nextBytes(bytes);

        String token = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(bytes);

        long now = System.currentTimeMillis();
        int effectiveSessionDays = Math.max(
            MIN_SESSION_DAYS,
            Math.min(MAX_SESSION_DAYS, sessionDays)
        );

        jdbc.update("DELETE FROM sessions WHERE expiresAt <= ?", now);
        jdbc.update(
            "INSERT INTO sessions (tokenHash, accountId, expiresAt) VALUES (?, ?, ?)",
            hash(token),
            accountId,
            now + Duration.ofDays(effectiveSessionDays).toMillis()
        );

        return token;
    }

    /**
     * 注销当前会话。
     *
     * <p>格式正确但数据库中不存在的令牌按注销成功处理，使该操作保持幂等。</p>
     *
     * @param authorization HTTP Authorization 请求头
     * @throws ApiProblem 请求头缺失或 Bearer 令牌格式错误时抛出 401 错误
     */
    void logout(String authorization) {
        if (authorization == null || !BEARER_TOKEN.matcher(authorization).matches()) {
            throw new ApiProblem(401, "请先登录");
        }

        String token = authorization.substring("Bearer ".length());
        jdbc.update("DELETE FROM sessions WHERE tokenHash = ?", hash(token));
    }

    /**
     * 解析并校验请求中的会话身份。
     *
     * <p>除检查令牌摘要与过期时间外，还会动态检查后台账号和会员账号的启用
     * 状态，因此账号被停用后，尚未过期的旧令牌也会立即失效。</p>
     *
     * @param authorization HTTP Authorization 请求头
     * @return 当前有效账号的身份快照
     * @throws ApiProblem 请求头无效、会话过期或账号已停用时抛出 401 错误
     */
    Actor resolve(String authorization) {
        if (authorization == null || !BEARER_TOKEN.matcher(authorization).matches()) {
            throw new ApiProblem(401, "请先登录");
        }

        String token = authorization.substring("Bearer ".length());
        var actors = jdbc.query(
            """
            SELECT a.id, a.name, a.roleName
            FROM sessions s
            JOIN accounts a ON a.id = s.accountId
            WHERE s.tokenHash = ?
            AND s.expiresAt > ?
            AND NOT EXISTS (SELECT 1 FROM web_login w WHERE w.account_id = a.id AND w.enabled = 0)
            AND NOT EXISTS (
                SELECT 1
                FROM member_details d
                WHERE d.member_id = a.id
                    AND d.enabled = 0
            )
            """,
            (rs, rowNum) -> new Actor(
                rs.getString("id"),
                rs.getString("name"),
                rs.getString("roleName")
            ),
            hash(token),
            System.currentTimeMillis()
        );

        if (actors.isEmpty()) {
            throw new ApiProblem(401, "登录无效或已过期");
        }

        return actors.get(0);
    }
}
