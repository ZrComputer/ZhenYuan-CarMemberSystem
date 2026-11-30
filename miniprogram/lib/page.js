/** 普通业务页面共用的状态加载、幂等提交、提示和导航封装。 */
const api = require('./api')
const R = require('./rules')
const {brand} = require('../config')
const paths = ['home','orders','profile']
function toast(title) { wx.showToast({title, icon:'none', duration:2200}) }
function confirm(title, content) {
  return new Promise(resolve => wx.showModal({title, content, confirmColor:'#a84020',
    success:r => resolve(r.confirm), fail:() => resolve(false)}))
}
/**
 * 用共享生命周期扩展页面定义。
 *
 * 页面只需实现 derive(state) 和自己的交互方法；封装负责并发加载保护、
 * 请求去重、错误展示以及 tabBar 与普通页面之间的正确跳转方式。
 */
function page(options) {
  const initial = options.data || {}
  Page(Object.assign({
    onShow() { this.reload() },
    async reload() {
      // load 序号确保较早返回的请求不能覆盖最新页面状态。
      const run = (this._load || 0) + 1
      this._load = run
      this.setData({error:''})
      try {
        const state = await api.state()
        if (this._load === run) this.renderState(state)
      } catch (err) {
        if (this._load === run) this.setData({ready:false,error:err.message})
      }
    },
    renderState(state) {
      this._state = state
      this.setData(Object.assign({ready:true,error:'',me:state.me,roleName:state.roleName},this.derive(state)))
    },
    derive() { return {} },
    async submit(body, message) {
      if (this.data.busy) return false
      const signature = JSON.stringify(body)
      // 同一表单内容重复提交时复用 requestId，由后端幂等层返回同一结果。
      if (this._signature !== signature) { this._requestId = R.id(); this._signature = signature }
      this.setData({busy:true})
      this._load = (this._load || 0) + 1
      try {
        const state = await api.action(Object.assign({requestId:this._requestId},body))
        this._signature = ''
        this.renderState(state)
        if (message) toast(message)
        return true
      } catch (err) { toast(err.message); return false }
      finally { this.setData({busy:false}) }
    },
    go(e) {
      const dest = e.currentTarget.dataset.page
      if (paths.includes(dest)) wx.switchTab({url:'/pages/' + dest + '/index'})
      else wx.navigateTo({url:'/pages/' + dest + '/index'})
    },
  }, options, {data:Object.assign({brand,ready:false,busy:false,error:'',demoMode:api.demoMode}, initial)}))
}
module.exports = { page, toast, confirm }
