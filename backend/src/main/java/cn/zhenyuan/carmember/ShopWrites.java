package cn.zhenyuan.carmember;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 为后台管理入口和会员入口提供同一把门店级数据库写锁。
 *
 * <p>调用方必须已有事务；底层 {@code SELECT ... FOR UPDATE} 锁会随事务结束释放。</p>
 */
final class ShopWrites {
    private ShopWrites() { }

    /** @param jdbc 已加入当前事务的数据库访问器 */
    static void lock(JdbcTemplate jdbc) {
        jdbc.queryForObject("SELECT id FROM shoplock WHERE id = 1 FOR UPDATE", Integer.class);
    }
}
