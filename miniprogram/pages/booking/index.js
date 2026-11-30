/** 会员预约页面：从共享快照派生车辆、门店、次卡和仍可预约的时段。 */
const {page, toast} = require('../../lib/page')
const R = require('../../lib/rules')
page({
  data:{serviceId:'',vehicleId:'',cardId:'',date:'',slot:'',today:'',lastDay:''},
  onLoad(q) { this.setData({serviceId:q.serviceId || '', date:R.day(1),today:R.day(),lastDay:R.day(30)}) },
  // 每次共享状态刷新或用户切换条件后，重新计算相互依赖的选择项。
  derive(s) {
    const stores = s.stores || [{id:"MAIN",name:"振远汽修"}]
    const store = stores.find(x=>x.id===this.data.storeId) || stores[0]
    const service = s.services.find(v => v.id === this.data.serviceId && v.active)
    const vehicles = s.vehicles
    const vehicle = vehicles.find(v => v.id === this.data.vehicleId) || vehicles[0]
    const cards = s.cards.filter(c => c.serviceId === this.data.serviceId && c.left > 0)
    const payment = [{id:'',name:'到店自付'}].concat(cards.map(c => ({id:c.id,name:'服务次卡 · 可用 ' + c.left + ' 次（' + c.id.slice(-4) + '）'})))
    const chosen = payment.find(v => v.id === this.data.cardId) || payment[0]
    const slots = R.slots.filter(slot => R.future(this.data.date,slot) && !s.orders.some(o => vehicle && o.vehicleId === vehicle.id && o.date === this.data.date && o.slot === slot && R.active(o)))
    return {stores,store:store||null,storeId:store?store.id:"",service:service || null,vehicles,vehicle:vehicle || null,vehicleId:vehicle ? vehicle.id : '',
      vehicleIndex:Math.max(0,vehicles.indexOf(vehicle)),payIndex:payment.indexOf(chosen),
      payment,payName:chosen.name,cardId:chosen.id,slots,slot:slots.includes(this.data.slot) ? this.data.slot : slots[0] || ''}
  },
  update(values) { this.setData(values); this.renderState(this._state) },
  setStore(e) { this.update({storeId:this.data.stores[e.detail.value].id}) },
  setVehicle(e) { this.update({vehicleId:this.data.vehicles[e.detail.value].id}) },
  setPay(e) { this.update({cardId:this.data.payment[e.detail.value].id}) },
  setDate(e) { this.update({date:e.detail.value}) },
  setSlot(e) { this.setData({slot:e.currentTarget.dataset.slot}) },
  async book() {
    const d = this.data
    if (!d.slot || !d.vehicleId) return toast('请选择车辆和可用时段')
    // submit 会携带幂等请求编号；选择次卡时，后端先预留一次而非立即核销。
    if (await this.submit({type:'book',storeId:d.storeId,serviceId:d.serviceId,vehicleId:d.vehicleId,date:d.date,slot:d.slot,cardId:d.cardId},'预约成功')) {
      wx.switchTab({url:'/pages/orders/index'})
    }
  }
})
