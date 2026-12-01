/**
 * 微信充值页面。
 *
 * 本地保存最近充值单和未完成尝试的幂等请求编号；微信客户端返回后仍通过
 * 后端同步接口确认真实到账状态。
 */
const api=require('../../lib/api'),{id,money,yuanToFen}=require('../../lib/rules')
Page({data:{amount:'',last:'',busy:false,message:''},async onLoad(q){try{const settings=await api.publicConfig();this.setData({enabled:!!settings.channels?.wechatPay});if(!settings.channels?.wechatPay)this.setData({message:'门店尚未开通微信充值'});this.setData({plans:await api.remote("/member/wallet/views/plans","GET")})}catch(e){this.setData({message:e.message})}this.setData({last:q.id||wx.getStorageSync('zy.recharge.last')||''})},plan(e){const p=this.data.plans[e.detail.value];this.setData({planId:p.id,amount:money(p.amount_fen)})},input(e){this.setData({amount:e.detail.value,planId:''})},
 async pay(){if(!this.data.enabled)return this.setData({message:'门店尚未开通微信充值'});if(this.data.busy)return;const val=this.data.amount;if(!/^\d{1,5}(\.\d{1,2})?$/.test(val)||Number(val)<=0)return this.setData({message:'请输入有效的元金额，最多两位小数'})
 // 相同金额和方案在支付未完成前复用 requestId，避免重复创建充值单。
 let amount;try{amount=yuanToFen(val,1,9999999)}catch(e){return this.setData({message:e.message})}let attempt=wx.getStorageSync('zy.recharge.attempt');const planId=this.data.planId||'';if(!attempt||attempt.amount!==amount||attempt.planId!==planId){attempt={amount,planId,requestId:id()};wx.setStorageSync('zy.recharge.attempt',attempt)}
 this.setData({busy:true,message:''});try{const rec=await api.remote('/member/recharge','POST',attempt);wx.setStorageSync('zy.recharge.last',rec.id);this.setData({last:rec.id});if(!rec.paid)await new Promise((resolve,reject)=>wx.requestPayment({...rec.payment,success:resolve,fail:reject}));await this.check()}catch(e){this.setData({message:e.message||'支付未完成，可查询到账结果'})}finally{this.setData({busy:false})}},
 async check(){try{const r=await api.remote('/member/recharge/'+encodeURIComponent(this.data.last)+'/sync','POST',{});if(r.paid)wx.removeStorageSync('zy.recharge.attempt');this.setData({message:r.paid?'已到账，可在钱包查看流水':'尚未确认到账，请稍后查询'})}catch(e){this.setData({message:e.message})}}
})

