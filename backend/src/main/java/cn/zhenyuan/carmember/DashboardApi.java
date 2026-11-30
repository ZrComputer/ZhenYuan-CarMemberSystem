package cn.zhenyuan.carmember;

import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

/** 仅管理员可见的后台运营概览接口。 */
@RestController
@RequestMapping("/api/manage/dashboard")
class DashboardApi {
    private final Accounts accounts;private final JdbcTemplate jdbc;
    DashboardApi(Accounts accounts,JdbcTemplate jdbc){this.accounts=accounts;this.jdbc=jdbc;}
    /** 返回会员、车辆、工单、售后和通知失败数量。 */
    @GetMapping Object overview(@RequestHeader(value="Authorization",required=false) String header) {
        var actor=accounts.manage(header,"reports");actor.allow("admin");
        return Map.of("members",count("SELECT COUNT(*) FROM accounts WHERE roleName='member'"),
            "vehicles",count("SELECT COUNT(*) FROM vehicles"),
            "pending",count("SELECT COUNT(*) FROM workorders WHERE status='pending'"),
            "working",count("SELECT COUNT(*) FROM workorders WHERE status='working'"),
            "afterSales",count("SELECT COUNT(*) FROM sales WHERE state IN ('refund_pending','refunding')"),
            "messageFailures",count("SELECT COUNT(*) FROM delivery_jobs WHERE state='failed'"));
    }
    private long count(String sql){return jdbc.queryForObject(sql,Long.class);}
}
