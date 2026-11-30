package cn.zhenyuan.carmember;

import tools.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 后台车辆档案查询和登记接口。 */
@RestController
@RequestMapping("/api/manage/vehicles")
public class VehicleApi {

    private final Accounts accounts;
    private final VehicleService vehicles;

    public VehicleApi(
            Accounts accounts,
            VehicleService vehicles) {

        this.accounts = accounts;
        this.vehicles = vehicles;
    }

    /** 按关键词、会员和分页条件查询车辆。 */
    @GetMapping
    public VehicleService.VehiclePage list(
            @RequestHeader(
                value = "Authorization",
                required = false
            ) String authorization,
            @RequestParam(
                value = "q",
                required = false
            ) String q,
            @RequestParam(
                value = "memberId",
                required = false
            ) String memberId,
            @RequestParam(
                value = "page",
                defaultValue = "1"
            ) String page,
            @RequestParam(
                value = "pageSize",
                defaultValue = "20"
            ) String pageSize) {

        var actor = accounts.manage(authorization, "workshop");
        actor.allow("admin", "staff");

        return vehicles.list(q, memberId, page, pageSize);
    }
    /** 为指定会员登记车辆，管理员和已授权员工均可执行。 */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public VehicleService.VehicleRow create(
            @RequestHeader(
                value = "Authorization",
                required = false
            ) String authorization,
            @RequestBody(required = false) JsonNode body) {

        var actor = accounts.manage(authorization, "workshop");
        actor.allow("admin", "staff");

        return vehicles.create(body);
    }
}
