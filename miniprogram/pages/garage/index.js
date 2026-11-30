/** 会员车辆页面：展示本人车辆，并通过共享幂等提交入口绑定新车辆。 */
const {page} = require('../../lib/page')
page({
  data:{plate:'',model:''},
  derive(s) { return {vehicles:s.vehicles} },
  input(e) { this.setData({[e.currentTarget.dataset.field]:e.detail.value}) },
  async save() {
    // 车牌统一转为大写；最终格式和归属仍由后端校验。
    if (await this.submit({type:'vehicle',plate:this.data.plate.trim().toUpperCase(),model:this.data.model.trim()},'车辆已绑定')) {
      this.setData({plate:'',model:''})
    }
  }
})
