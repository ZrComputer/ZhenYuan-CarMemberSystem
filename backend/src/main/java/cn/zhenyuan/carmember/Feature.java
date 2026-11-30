package cn.zhenyuan.carmember;

import tools.jackson.databind.JsonNode;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static cn.zhenyuan.carmember.ApiProblem.require;

/** 每个业务模块只负责自己的写操作。认证、事务、去重、审计由 PortalService 统一处理。 */
interface Feature {
    /** @return 与 features/*.json 中 id 一致的稳定模块标识 */
    String module();
    /** 执行已经由 PortalService 完成权限和幂等检查的模块写动作。 */
    void execute(String action, Accounts.Actor actor, JsonNode input);
}

/** 功能模块共用的严格输入读取与数据库结果断言工具。 */
class Inputs {
    /** 读取去除首尾空白后的必填文本。 */
    static String str(JsonNode n,String k,int max) {
        String v=n.path(k).isTextual()?n.path(k).asString().strip():"";
        require(!v.isEmpty() && v.length()<=max,"请检查字段 "+k); return v;
    }
    /** 读取指定闭区间内的整数。 */
    static int num(JsonNode n,String k,int low,int high) {
        JsonNode v=n.path(k);
        require(v.isIntegralNumber() && v.canConvertToInt() && v.asInt()>=low && v.asInt()<=high,"数值超出范围 "+k); return v.asInt();
    }
    /** 读取并校验枚举选项。 */
    static String choice(JsonNode n,String k,String... values) {
        String v=str(n,k,50); require(Arrays.asList(values).contains(v),"选项无效 "+k); return v;
    }
    /** 查询唯一记录，否则按当前状态不可操作处理。 */
    static Map<String,Object> row(JdbcTemplate db,String sql,Object... args) {
        var rows=db.queryForList(sql,args); require(rows.size()==1,"记录不存在或当前状态不允许此操作"); return rows.get(0);
    }
    /** 验证编号对应一位启用会员。 */
    static void member(JdbcTemplate db,String id) {
        row(db,"SELECT a.id FROM accounts a LEFT JOIN member_details m ON m.member_id=a.id WHERE a.id=? AND a.roleName='member' AND COALESCE(m.enabled,1)=1",id);
    }
    /** 断言更新恰好影响一行，用于并发状态保护。 */
    static void changed(int count) { require(count==1,"记录已变更，请刷新重试"); }
    /** @return 当前 Unix 毫秒时间戳 */
    static long now() { return System.currentTimeMillis(); }
}

