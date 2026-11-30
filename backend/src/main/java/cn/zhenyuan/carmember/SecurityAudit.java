package cn.zhenyuan.carmember;

import org.springframework.jdbc.core.JdbcTemplate;

/** 以追加方式记录需要追溯的安全敏感操作。 */
final class SecurityAudit {
    private SecurityAudit() { }
    /**
     * 写入一条安全审计记录；调用方应在对应业务事务内调用。
     *
     * @param jdbc 数据库访问器
     * @param actor 操作账号编号
     * @param action 稳定的操作类型标识
     * @param target 被操作对象编号
     * @param detail 不包含密码、令牌等秘密的说明
     */
    static void write(JdbcTemplate jdbc, String actor, String action, String target, String detail) {
        jdbc.update("INSERT INTO security_audit (id,actor_id,action_name,target_id,detail,created_at) VALUES (?,?,?,?,?,?)",
            Accounts.id("A"), actor, action, target, detail, System.currentTimeMillis());
    }
}
