package cn.zhenyuan.carmember;
import tools.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import static cn.zhenyuan.carmember.Inputs.*;

/** 车辆扩展资料、进场接车及服务工单联动模块。 */
@Component
class VehicleFeature implements Feature {
    private final JdbcTemplate db; private final Workshop workshop; private final SalesFeature sales;
    VehicleFeature(JdbcTemplate db,Workshop workshop,SalesFeature sales){this.db=db;this.workshop=workshop;this.sales=sales;}
    public String module(){return "workshop";}
    /**
     * 执行车辆登记、进场、资料修改/删除和里程更新；进场可选择同步创建销售单。
     */
    public void execute(String key,Accounts.Actor actor,JsonNode n) {
        if(key.equals("newVehicle")){
            String owner=str(n,"memberId",40);member(db,owner);
            workshop.register(new Accounts.Actor(owner,"","member"),n);return;
        }
        if(key.equals("intake")) {
            String member=str(n,"memberId",40);Inputs.member(db,member);
            String work=workshop.book(new Accounts.Actor(member,"","member"),n);
            String sale=n.path("saleId").asString("").strip();
            if(!sale.isEmpty()) {
                row(db,"SELECT id FROM sales WHERE id=? AND member_id=? AND store_id=? AND state NOT IN ('canceled','refunded')",sale,member,n.path("storeId").asString());
                db.update("INSERT INTO service_sale VALUES(?,?)",work,sale);
            }
            String more=n.path("additional").asString("").strip();
            if(more.length()>1500)throw new ApiProblem(400,"附加项目过多");
            if(!more.isEmpty())for(String extra:more.split("[,，]")) {
                var item=row(db,"SELECT id,name,priceFen FROM services WHERE id=? AND active=TRUE",extra.strip());
                db.update("INSERT INTO service_lines VALUES(?,?,?,?,?)",Accounts.id("I"),work,item.get("id"),item.get("name"),item.get("priceFen"));
            }
            if(n.path("makeSale").asBoolean(false)) {
                if(!sale.isEmpty() || !n.path("cardId").asString("").isBlank())throw new ApiProblem(400,"自动开单用于无已关联订单的自付服务");
                var items=new java.util.LinkedHashMap<String,Integer>();
                var selected=new java.util.ArrayList<String>();selected.add(str(n,"serviceId",40));if(!more.isBlank())selected.addAll(java.util.List.of(more.split("[,，]")));
                for(String service:selected){
                    String goods=row(db,"SELECT goods_id FROM service_goods WHERE service_id=?",service.strip()).get("goods_id").toString();
                    items.merge(goods,1,Integer::sum);
                }
                var order=tools.jackson.databind.json.JsonMapper.builder().build().createObjectNode();
                order.put("memberId",member).put("storeId",str(n,"storeId",40)).put("discountFen",0)
                    .put("items",items.entrySet().stream().map(e->e.getKey()+"*"+e.getValue()).collect(java.util.stream.Collectors.joining(",")));
                String created=sales.create(actor,order);db.update("INSERT INTO service_sale VALUES(?,?)",work,created);
            }
            return;
        }
        if(key.equals("setVehicle") || key.equals("deleteVehicle")) {
            String id=str(n,"vehicleId",40);row(db,"SELECT id FROM vehicles WHERE id=?",id);
            if(key.equals("deleteVehicle")) {
                if(db.queryForObject("SELECT COUNT(*) FROM workorders WHERE vehicleId=?",Integer.class,id)>0)throw new ApiProblem(400,"存在历史工单，请停用车辆");
                db.update("DELETE FROM maintenance WHERE vehicle_id=?",id);db.update("DELETE FROM vehicle_profile WHERE vehicle_id=?",id);db.update("DELETE FROM vehicles WHERE id=?",id);
            } else {
                db.update("UPDATE vehicles SET model=? WHERE id=?",str(n,"model",32),id);
                db.update("DELETE FROM vehicle_profile WHERE vehicle_id=?",id);
                db.update("INSERT INTO vehicle_profile VALUES(?,?,?,?)",id,num(n,"mileage",0,9999999),str(n,"brand",60),num(n,"active",0,1));
            }
            return;
        }
        if(!key.equals("mileage")) throw new ApiProblem(400,"未知车辆操作");
        String id=str(n,"vehicleId",40);
        if(actor.role().equals("member")) row(db,"SELECT id FROM vehicles WHERE id=? AND memberId=?",id,actor.id());
        else row(db,"SELECT id FROM vehicles WHERE id=?",id);
        int km=num(n,"mileage",0,9999999);String brand=str(n,"brand",60);
        if(db.queryForObject("SELECT COUNT(*) FROM vehicle_profile WHERE vehicle_id=?",Integer.class,id)==0)
            db.update("INSERT INTO vehicle_profile(vehicle_id,mileage,brand) VALUES(?,?,?)",id,km,brand);
        else db.update("UPDATE vehicle_profile SET mileage=?,brand=? WHERE vehicle_id=?",km,brand,id);
    }
}

