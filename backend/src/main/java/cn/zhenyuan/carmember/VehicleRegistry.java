package cn.zhenyuan.carmember;

import tools.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;

/** 统一工作台车辆登记动作的轻量适配器。 */
@Service
class VehicleRegistry {
    private final VehicleService vehicles;
    VehicleRegistry(VehicleService vehicles) { this.vehicles = vehicles; }
    /** 以当前会员身份登记车辆，所有权由 VehicleService 强制绑定。 */
    void addVehicle(Accounts.Actor actor, JsonNode body) { vehicles.createForMember(actor, body); }
}
