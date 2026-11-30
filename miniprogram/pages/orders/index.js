/** 服务工单页面：按状态筛选共享快照，并允许会员取消自己的待接单预约。 */
const {page, confirm} = require('../../lib/page')
const R = require('../../lib/rules')
page({
  data:{filter:'all', filters:[{key:'all',name:'全部'}].concat(Object.keys(R.statuses).map(key => ({key,name:R.statuses[key]})))},
  derive(s) { return {rows:s.orders.filter(o => this.data.filter === 'all' || o.status === this.data.filter)} },
  filterBy(e) { this.setData({filter:e.currentTarget.dataset.key}); this.renderState(this._state) },
  async advance(e) {
    const {id,type} = e.currentTarget.dataset
    const order = this._state.orders.find(o => o.id === id)
    // 小程序端目前只开放会员取消；接单和完工由后台工作台处理。
    if (type !== "cancel" || !order || this.data.busy) return
    const prompts = {
      cancel:['取消预约', order.cardId ? '取消后，预留的 1 次服务将恢复可用。' : '确认取消本次预约？'],
      accept:['确认接单',order.plate + ' · ' + order.serviceName],
      finish:['确认完工', order.cardId ? '完工后将核销已预留的 1 次服务。' : '请确认服务已完成，到店自付工单仅登记完工。']
    }
    if (await confirm(...prompts[type])) await this.submit({type,orderId:id},'工单已更新')
  }
})
