package cn.zhenyuan.carmember;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 将工作台服务项目动作适配为服务目录的新建或修改操作。 */
@Service
class ServiceCatalog {
    private final ServiceCatalogService services;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    ServiceCatalog(ServiceCatalogService services, JdbcTemplate jdbc, ObjectMapper json) {
        this.services = services; this.jdbc = jdbc; this.json = json;
    }
    /** 仅管理员可新增或修改属于启用分类的服务项目。 */
    void service(Accounts.Actor actor, JsonNode body) {
        actor.allow("admin");
        ApiProblem.require(body.path("active").isBoolean(), "上架状态必须为布尔值");
        String category = Inputs.str(body, "category", 12);
        ApiProblem.require(jdbc.queryForObject("SELECT COUNT(*) FROM service_categories WHERE name=? AND active=1", Integer.class, category)>0, "请选择启用的服务分类");
        var input = json.createObjectNode();
        for (String field : new String[]{"name", "category", "minutes", "priceFen"})
            if (body.has(field)) input.set(field, body.get(field));
        input.put("active", body.path("active").asBoolean() ? 1 : 0);
        String id = body.path("serviceId").asString("").strip();
        if (id.isEmpty()) services.create(input); else services.update(id, input);
    }
}
