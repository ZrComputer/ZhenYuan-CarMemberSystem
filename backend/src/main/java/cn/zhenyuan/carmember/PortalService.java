package cn.zhenyuan.carmember;

import java.util.*;
import tools.jackson.databind.*;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static cn.zhenyuan.carmember.ApiProblem.require;

/**
 * 由 classpath 中的模块 JSON 驱动 Web 工作台菜单、查询和动作。
 *
 * <p>表名、列名和查询 SQL 仅来自随应用发布的可信资源；客户端只能提交绑定
 * 参数。每个动作同时经过入口角色、模块开关、员工授权和动作角色四层检查。</p>
 */
@Service
class PortalService {
    private final JdbcTemplate db;
    private final Accounts accounts;
    private final Workshop shop;
    private final Map<String, Feature> handlers=new HashMap<>();
    private final Map<String,JsonNode> modules=new TreeMap<>();
    PortalService(JdbcTemplate db,Accounts accounts,Workshop shop,ObjectMapper mapper,List<Feature> features) throws java.io.IOException {
        this.db=db; this.accounts=accounts; this.shop=shop;
        for(Feature f:features) handlers.put(f.module(),f);
        for(var resource:new PathMatchingResourcePatternResolver().getResources("classpath*:features/*.json")) {
            try(var stream=resource.getInputStream()) { var def=mapper.readTree(stream); modules.put(def.get("id").asString(),def); }
        }
    }
    private boolean enabled(String id) {
        return db.queryForObject("SELECT COUNT(*) FROM module_switch WHERE module_id=? AND enabled=0",Integer.class,id)==0;
    }
    private boolean moduleAllowed(Accounts.Actor a,String id) {
        return !a.role().equals("staff") || db.queryForObject("SELECT COUNT(*) FROM module_grants WHERE account_id=? AND module_id=? AND enabled=0",Integer.class,a.id(),id)==0;
    }
    private static boolean allowed(JsonNode item,String role) {
        for(var r:item.path("roles")) if(r.asString().equals(role)) return true;
        return false;
    }
    private Accounts.Actor actor(String header,String channel) {
        var a=accounts.resolve(header);
        if("manage".equals(channel)) { a.allow("admin","staff"); if(!a.id().startsWith("W")) throw new ApiProblem(403,"请使用工作账号"); }
        else if("member".equals(channel)) a.allow("member"); else throw new ApiProblem(404,"入口不存在");
        return a;
    }
    private JsonNode feature(String id) {
        var f=modules.get(id); if(f==null || !enabled(id)) throw new ApiProblem(404,"模块未启用"); return f;
    }
    private JsonNode item(JsonNode f,String kind,String key,Accounts.Actor a) {
        if(!moduleAllowed(a,f.get("id").asString())) throw new ApiProblem(403,"该岗位未获授权");
        for(var v:f.path(kind)) if(v.get("id").asString().equals(key)) {
            if(!allowed(v,a.role())) throw new ApiProblem(403,"此账号无操作权限"); return v;
        }
        throw new ApiProblem(404,"操作不存在");
    }
    /** 返回当前身份可访问的安全模块定义，不下发服务端 SQL 等内部字段。 */
    Map<String,Object> menu(String header,String channel) {
        var a=actor(header,channel); var list=new ArrayList<Object>();
        for(var f:modules.values()) {
            if(!enabled(f.get("id").asString()) || !moduleAllowed(a,f.get("id").asString())) continue;
            var entry=new LinkedHashMap<String,Object>(); entry.put("id",f.get("id")); entry.put("title",f.get("title"));
            for(String type:List.of("views","actions")) {
                var items=new ArrayList<Object>();
                for(var v:f.path(type)) if(allowed(v,a.role())) {
                    var safe=new LinkedHashMap<String,Object>();
                    for(String field:List.of("id","title","fields","columns")) if(v.has(field)) safe.put(field,v.get(field));
                    items.add(safe);
                }
                entry.put(type,items);
            }
            if(!((List<?>)entry.get("views")).isEmpty() || !((List<?>)entry.get("actions")).isEmpty()) list.add(entry);
        }
        return Map.of("me",a,"modules",list);
    }
    /** 读取无关键词的模块视图，兼容旧调用方。 */
    List<Map<String,Object>> read(String h,String channel,String id,String key,int page) {
        return read(h, channel, id, key, page, "");
    }
    /** 按固定每页 50 条读取模块视图并可跨声明列搜索。 */
    List<Map<String,Object>> read(String h,String channel,String id,String key,int page,String keyword) {
        var a=actor(h,channel); var v=item(feature(id),"views",key,a);
        require(page>=1 && page<=100000,"页码无效");
        String q=keyword==null?"":keyword.strip();
        require(q.codePointCount(0,q.length())<=40,"查询关键词不能超过40个字符");
        if(q.isEmpty()) return new NamedParameterJdbcTemplate(db).queryForList(v.get("sql").asString()+" LIMIT 50 OFFSET :offset",Map.of("actor",a.id(),"offset",(page-1)*50));
        // 列名仅取自项目内声明；搜索参数始终绑定，不拼接用户输入。
        var predicates=new ArrayList<String>();
        for(var column:v.get("columns")) {
            String name=column.asString();
            if(!name.matches("[A-Za-z_][A-Za-z0-9_]*")) throw new IllegalStateException("模块列名无效");
            predicates.add("LOCATE(:q, CAST(listed.`"+name+"` AS CHAR(2048))) > 0");
        }
        return new NamedParameterJdbcTemplate(db).queryForList(
            "SELECT * FROM ("+v.get("sql").asString()+") listed WHERE ("+String.join(" OR ",predicates)+") ORDER BY "
                + java.util.stream.StreamSupport.stream(v.get("columns").spliterator(),false)
                    .map(column -> "listed.`"+column.asString()+"`").collect(java.util.stream.Collectors.joining(","))
                + " LIMIT 50 OFFSET :offset",
            Map.of("actor",a.id(),"q",q,"offset",(page-1)*50));
    }
    /**
     * 幂等执行模块动作。密码在写入动作日志摘要前转换为请求证明，避免泄露。
     */
    @Transactional public void command(String h,String channel,String id,String key,JsonNode body) {
        accounts.lockShop(); var a=actor(h,channel); var f=feature(id); var op=item(f,"actions",key,a);
        String req=IdempotencyService.requestId(body);
        var proof=(tools.jackson.databind.node.ObjectNode)body.deepCopy();
        if(proof.path("password").isTextual()) proof.put("password",PasswordDigests.requestProof(proof.path("password").asString(),a.id()+"/"+req));
        String hash=Accounts.hash(IdempotencyService.canonical(proof).toString());
        var old=db.queryForList("SELECT action_name,input_hash FROM action_log WHERE actor_id=? AND request_key=?",a.id(),req);
        if(!old.isEmpty()) {
            if(!(id+"."+key).equals(old.get(0).get("action_name")) || !hash.equals(old.get(0).get("input_hash")))
                throw new ApiProblem(409,"请求编号已被其他操作使用");
            return;
        }
        if(op.has("core")) {
            var input=(tools.jackson.databind.node.ObjectNode) body.deepCopy();
            input.put("type",op.get("core").asString()); shop.act(h,input);
        } else if(op.has("entity")) saveEntity(op,body);
        else if(id.equals("system") && key.equals("switch")) {
            String target=Inputs.str(body,"moduleId",40); require(modules.containsKey(target) && modules.get(target).path("optional").asBoolean(),"仅扩展模块可关闭");
            int on=Inputs.num(body,"enabled",0,1);
            db.update("DELETE FROM module_switch WHERE module_id=?",target); db.update("INSERT INTO module_switch VALUES(?,?)",target,on);
        } else if(id.equals("system") && key.equals("grant")) {
            var employee=Inputs.str(body,"accountId",40);var module=Inputs.str(body,"moduleId",40);
            Inputs.row(db,"SELECT w.account_id FROM web_login w JOIN accounts a ON a.id=w.account_id WHERE w.account_id=? AND a.roleName='staff'",employee);
            require(modules.containsKey(module),"模块不存在");
            db.update("DELETE FROM module_grants WHERE account_id=? AND module_id=?",employee,module);
            db.update("INSERT INTO module_grants VALUES(?,?,?)",employee,module,Inputs.num(body,"enabled",0,1));
        } else {
            var handler=handlers.get(id); if(handler==null) throw new ApiProblem(500,"模块未注册"); handler.execute(key,a,body);
        }
        db.update("INSERT INTO action_log VALUES(?,?,?,?,?,?)",Accounts.id("L"),a.id(),req,id+"."+key,hash,Inputs.now());
    }
    private void saveEntity(JsonNode op,JsonNode body) {
        // 表和列来自项目内的模块声明，客户端只能提交参数值。
        String table=op.get("entity").asString();
        var columns=new ArrayList<String>(); var values=new ArrayList<Object>();
        for(var f:op.get("fields")) {
            String k=f.get("key").asString(); if(k.equals("id")) continue;
            columns.add(k);
            if(f.has("options")) {
                var options=new ArrayList<String>(); f.get("options").forEach(v->options.add(v.get("value").asString()));
                values.add(Inputs.choice(body,k,options.toArray(String[]::new)));
            } else if(f.path("type").asString("").equals("number")) values.add(Inputs.num(body,k,f.path("min").asInt(0),f.path("max").asInt(9999999)));
            else values.add(Inputs.str(body,k,f.path("maxLength").asInt(80)));
        }
        String id=body.path("id").asString("").strip(); require(id.length()<=40,"编号过长");
        if(id.isEmpty()) {
            columns.add("id");values.add(Accounts.id("D"));
            db.update("INSERT INTO "+table+"("+String.join(",",columns)+") VALUES("+String.join(",",Collections.nCopies(values.size(),"?"))+")",values.toArray());
        } else {
            values.add(id); String set=String.join("=?,",columns)+"=?";
            Inputs.changed(db.update("UPDATE "+table+" SET "+set+" WHERE id=?",values.toArray()));
        }
    }
}

