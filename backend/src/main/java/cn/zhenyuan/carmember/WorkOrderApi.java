package cn.zhenyuan.carmember;

import tools.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 后台工单的分页查询、创建和状态流转接口。 */
@RestController
@RequestMapping("/api/manage/orders")
public class WorkOrderApi {

    private final Accounts accounts;
    private final WorkOrderService orders;

    public WorkOrderApi(Accounts accounts, WorkOrderService orders) {
        this.accounts = accounts;
        this.orders = orders;
    }

    /** 按关键词、状态、会员和分页条件查询工单。 */
    @GetMapping
    public WorkOrderService.WorkOrderPage list(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "memberId", required = false)
            String memberId,
            @RequestParam(value = "page", defaultValue = "1") String page,
            @RequestParam(value = "pageSize", defaultValue = "20")
            String pageSize) {

        var actor = accounts.manage(authorization, "workshop");
        actor.allow("admin", "staff");
        return orders.list(q, status, memberId, page, pageSize);
    }

    /** 创建后台工单；业务字段和关联对象由服务层验证。 */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public WorkOrderService.WorkOrderRow create(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestBody(required = false) JsonNode body) {

        return orders.create(accounts.manage(authorization, "workshop"), body);
    }

    /** 对指定工单执行接单、完工、取消等状态动作。 */
    @PostMapping("/{id}/actions")
    public WorkOrderService.WorkOrderRow transition(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable("id") String id,
            @RequestBody(required = false) JsonNode body) {

        return orders.transition(accounts.manage(authorization, "workshop"), id, body);
    }
}
