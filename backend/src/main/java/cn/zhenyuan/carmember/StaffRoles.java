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

/** 处理会员与员工身份调整，并保护正在进行中的工单。 */
@Service
class StaffRoles extends WorkshopWrites {
    StaffRoles(JdbcTemplate jdbc) { super(jdbc); }
    /** 管理员在非管理员角色之间调整身份；活跃工单存在时拒绝变更。 */
    void staff(Actor me, JsonNode body) {
        me.allow("admin");
        String member = text(body,"memberId",40);
        String role = text(body,"role",10);
        require(Set.of("member","staff").contains(role), "只可更改会员和员工身份");
        require(!exists("SELECT COUNT(*) FROM workorders WHERE (memberId=? OR staffId=?) AND " + ACTIVE, member, member),
            "请先处理该账号进行中的工单");
        require(jdbc.update("UPDATE accounts SET roleName=? WHERE id=? AND roleName<>'admin'",role,member) == 1,
            "请选择有效的非管理员账号");
    }
}
