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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;

/** 后台服务项目目录的查询、新建和修改接口。 */
@RestController
@RequestMapping("/api/manage/services")
public class ServiceCatalogApi {

    private final Accounts accounts;
    private final ServiceCatalogService services;

    public ServiceCatalogApi(
            Accounts accounts,
            ServiceCatalogService services) {

        this.accounts = accounts;
        this.services = services;
    }

    /** 管理员和员工可按关键词、分类、状态及分页条件查询服务。 */
    @GetMapping
    public ServiceCatalogService.ServicePage list(
            @RequestHeader(
                value = "Authorization",
                required = false
            ) String authorization,
            @RequestParam(
                value = "q",
                required = false
            ) String q,
            @RequestParam(
                value = "category",
                required = false
            ) String category,
            @RequestParam(
                value = "active",
                required = false
            ) String active,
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

        return services.list(
            q,
            category,
            active,
            page,
            pageSize
        );
    }
    /** 新建服务项目，仅管理员可执行。 */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ServiceCatalogService.ServiceRow create(
            @RequestHeader(
                value = "Authorization",
                required = false
            ) String authorization,
            @RequestBody(required = false) JsonNode body) {

        var actor = accounts.manage(authorization, "workshop");
        actor.allow("admin");

        return services.create(body);
    }

    /** 使用乐观锁更新服务项目，仅管理员可执行。 */
    @PutMapping("/{id}")
    public ServiceCatalogService.ServiceRow update(
            @RequestHeader(
                value = "Authorization",
                required = false
            ) String authorization,
            @PathVariable("id") String id,
            @RequestBody(required = false) JsonNode body) {

        var actor = accounts.manage(authorization, "workshop");
        actor.allow("admin");

        return services.update(id, body);
    }
}
