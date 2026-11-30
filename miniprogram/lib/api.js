/** 小程序网络、微信登录、令牌缓存和共享业务状态适配层。 */
const config = require('../config')
const R = require('./rules')
let environment = 'develop'
try { environment = wx.getAccountInfoSync().miniProgram.envVersion } catch (_) {}
const official = environment === 'release' || environment === 'trial'
const apiBase = official ? (config.productionApiBase || config.apiBase) : config.apiBase
// 令牌按应用版本和服务地址隔离；升级后首次访问会重新执行微信登录。
const tokenKey = 'zy.auth.v111.' + apiBase
let loggingIn, settingsPromise, settingsAt=0

/** 发起底层请求；正式/体验环境拒绝非 HTTPS 地址。 */
function request(path, method, data, token) {
  if (official && !/^https:\/\//.test(apiBase)) return Promise.reject(new Error('正式版本尚未配置 HTTPS 服务地址'))
  return new Promise((resolve, reject) => wx.request({
    url:apiBase + path, method, data, timeout:20000,
    header:token ? {Authorization:'Bearer ' + token} : {},
    success(res) {
      if (res.statusCode >= 200 && res.statusCode < 300) return resolve(res.data)
      const error = new Error((res.data && res.data.message) || '门店服务暂时不可用')
      error.status = res.statusCode
      error.requestId = res.header && (res.header['X-Request-Id'] || res.header['x-request-id'])
      reject(error)
    },
    fail() { reject(new Error('连接门店服务失败，请检查网络后重试')) }
  }))
}
/** 合并并发登录请求，避免多个页面同时调用 wx.login 产生凭证竞争。 */
function login() {
  if (loggingIn) return loggingIn
  loggingIn = new Promise((resolve,reject)=>wx.login({
    success:r=>r.code?resolve(r.code):reject(new Error('微信登录未返回凭证')),
    fail:()=>reject(new Error('微信登录失败，请重试'))
  })).then(code=>request('/login','POST',{code}))
    .then(result=>{wx.setStorageSync(tokenKey,result.token);return result.token})
  loggingIn=loggingIn.then(value=>{loggingIn=null;return value},error=>{loggingIn=null;throw error})
  return loggingIn
}
/** 携带会员令牌访问接口；首次 401 会清除旧令牌、重新登录并重试一次。 */
async function remote(path,method,body) {
  const token=wx.getStorageSync(tokenKey)||await login()
  try{return await request(path,method,body,token)}
  catch(error){
    if(error.status!==401)throw error
    if(wx.getStorageSync(tokenKey)===token)wx.removeStorageSync(tokenKey)
    return request(path,method,body,wx.getStorageSync(tokenKey)||await login())
  }
}
/** 读取无需登录的品牌和渠道开关，并缓存一分钟以减少重复请求。 */
function publicConfig() {
  if(settingsAt && Date.now()-settingsAt>60000)settingsPromise=null
  if(!settingsPromise)settingsPromise=request('/config','GET').then(value=>{settingsAt=Date.now();return value}).catch(error=>{settingsPromise=null;throw error})
  return settingsPromise
}
/** 把后端原始快照转换为页面直接使用的显示状态和派生次数。 */
function decorate(state) {
  const short=id=>id.length>16?id.slice(0,5)+'…'+id.slice(-6):id
  const names={};state.members.forEach(member=>{names[member.id]=member.name})
  const orders=state.orders.map(order=>Object.assign({},order,{
    memberName:names[order.memberId]||'会员',staffName:names[order.staffId]||'',shortId:short(order.id),
    label:R.statuses[order.status],price:R.money(order.priceFen)
  }))
  const cards=state.cards.map(card=>Object.assign({},card,{
    held:orders.filter(order=>order.cardId===card.id&&R.active(order)).length,left:R.available(card,orders)
  }))
  return Object.assign({},state,{orders,cards,me:Object.assign({},state.me,{shortId:short(state.me.id)}),
    roleName:R.roles[state.me.role],services:state.services.map(service=>Object.assign({},service,{price:R.money(service.priceFen)}))})
}
module.exports={demoMode:false,changeIdentity:null,publicConfig,remote,
  async state(){return decorate(await remote('/state','GET'))},
  async action(body){return decorate(await remote('/actions','POST',body))},
  async logout(){try{await remote('/logout','POST',{})}finally{wx.removeStorageSync(tokenKey)}},
  async bindOffline(code){const result=await remote('/member/link','POST',{code});wx.setStorageSync(tokenKey,result.token)}
}
