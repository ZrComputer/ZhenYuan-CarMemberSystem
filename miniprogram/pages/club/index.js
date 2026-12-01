/**
 * 会员模块化工作台。
 *
 * 后端下发当前会员可访问的视图、动作和表单定义；本页只负责安全渲染、
 * 分页读取、表单收集以及支付/订阅消息等必须由小程序发起的客户端流程。
 */
const api=require('../../lib/api')
const {labels,states}=require('../../lib/display')
const {id,money,yuanToFen}=require('../../lib/rules')
const {toast,confirm}=require('../../lib/page')
const timestamp=k=>['created_at','expires_at'].includes(k)
const moneyKeys=new Set(['priceFen','price_fen','balance_fen','amount_fen','bonus_fen','total_fen','paid_fen','quoted_fen','fee'])
const fieldUsesYuan=(field,values)=>!!field.money||!!field.moneyWhen&&field.moneyWhen.values.includes(values[field.moneyWhen.field])
const valueUsesYuan=(key,row)=>moneyKeys.has(key)||key==='delta'&&row.asset==='balance'||['amount','remaining'].includes(key)&&['discount','stored'].includes(row.kind)
const cellValue=(key,row)=>row[key]==null?'—':timestamp(key)?new Date(Number(row[key])).toLocaleString():valueUsesYuan(key,row)?'¥'+money(row[key]):states[row[key]]||String(row[key])
Page({
  data:{demo:api.demoMode,modules:[],rows:[],fields:[],pageNo:1,busy:false,error:''},
  onLoad(){this.reload()},
  // 先读取公开渠道开关，再获取经过后端权限过滤的会员模块定义。
  async reload(){
    if(api.demoMode)return
    try{const settings=await api.publicConfig();this.setData({channels:settings.channels||{}});const m=await api.remote('/member/modules','GET');const mods=m.modules.filter(x=>x.views.length||x.actions.length);this.setData({modules:mods,error:''});await this.select(mods.find(x=>x.id==='sales')||mods[0])}
    catch(e){this.setData({error:e.message})}
  },
  async select(m){ if(!m)return;this._formVersion=(this._formVersion||0)+1;this.setData({module:m,view:m.views[0]||null,form:null,qr:null,pageNo:1});await this.list()},
  chooseModule(e){this.select(this.data.modules.find(m=>m.id===e.currentTarget.dataset.id))},
  chooseView(e){this.setData({view:this.data.module.views.find(v=>v.id===e.currentTarget.dataset.id),pageNo:1,qr:null});this.list()},
  turn(e){this.setData({pageNo:this.data.pageNo+Number(e.currentTarget.dataset.step)});this.list()},
  // run 序号用于丢弃切换模块后才返回的旧请求，避免过期结果覆盖当前视图。
  async list(){const {module:m,view:v,pageNo}=this.data,run=(this._run||0)+1;this._run=run;this.setData({rows:[],error:''});if(!v)return
    try{const rows=await api.remote('/member/'+m.id+'/views/'+v.id+'?page='+pageNo,'GET');if(run!==this._run)return
      this.setData({rows:rows.map((raw,i)=>({raw,rowKey:raw.id||String(i),cells:v.columns.map(key=>({key,title:labels[key]||key,value:cellValue(key,raw)}))}))})}catch(e){if(run===this._run)this.setData({error:e.message})}},
  // 表单下拉来源沿用模块视图，并按后端固定的 50 条分页读取完整选项。
  async options(source){const [m,v]=source.split('.');let all=[];for(let page=1;;page++){const chunk=await api.remote('/member/'+m+'/views/'+v+'?page='+page,'GET');all=all.concat(chunk);if(chunk.length<50)return all}},
  // 根据模块动作定义补齐下拉选项、购物车商品和默认值。
  async open(e){const form=this.data.module.actions.find(a=>a.id===e.currentTarget.dataset.id);const seq=++this._formVersion;this.values={};this.qty={};this.sig='';this.setData({form:null,fields:[],error:''})
    try{const fields=await Promise.all(form.fields.map(async f=>{const field=Object.assign({},f);if(f.source){const rows=await this.options(f.source);if(f.type==='cart')field.goods=rows.map(g=>({...g,price:money(g.price_fen)}));else field.choices=rows.map(r=>({value:r.id,label:r.name||r.title||r.id}))}else if(f.options)field.choices=f.options
      if(f.optional&&field.choices)field.choices.unshift({value:'',label:'留空'})
      if(f.default!=null){this.values[f.key]=f.default;field.value=f.default}return field}));for(const field of fields)if(field.default!=null&&fieldUsesYuan(field,this.values)){const value=money(field.default);this.values[field.key]=value;field.value=value}if(seq===this._formVersion)this.setData({form,fields,qr:null})}catch(err){toast(err.message)}},
  input(e){const key=e.currentTarget.dataset.key;this.values[key]=e.detail.value;if(this.data.fields.some(f=>f.key===key&&f.type==='date'))this.setData({fields:this.data.fields.map(f=>f.key===key?{...f,value:e.detail.value}:f)})},
  pick(e){const key=e.currentTarget.dataset.key,f=this.data.fields.find(x=>x.key===key),opt=f.choices[Number(e.detail.value)];this.values[key]=opt.value;this.setData({fields:this.data.fields.map(x=>x===f?{...x,display:opt.label}:x)})},
  cartQty(e){this.qty[e.currentTarget.dataset.id]=Number(e.detail.value)},
  close(){this._formVersion++;this.setData({form:null})},
  // 将动态表单转换为后端动作参数，并复用同一内容的请求编号保证重复提交幂等。
  async save(){if(this.data.busy)return;const {form,module:m,fields}=this.data,b={};try{for(const f of fields){let x=this.values[f.key];if(f.type==='cart')x=Object.entries(this.qty).filter(([,q])=>q>0).map(([k,q])=>k+'*'+q).join(',');if((x==null||x==='')&&!f.optional)return toast('请填写'+f.title);b[f.key]=f.type==='moneyOrCount'?String(x||'').trim():fieldUsesYuan(f,this.values)?yuanToFen(x,f.min,f.max):f.type==='number'?Number(x):x||''}}catch(e){return toast(e.message)}
    this.setData({busy:true});try{if(!await confirm(form.title,'确认按所填内容提交？'))return;
    // 微信订阅消息必须由用户手势在客户端授权，后端只记录已经同意的模板。
    if(m.id==='delivery' && form.id==='consent'){
      const templates=await this.options('delivery.templates');const tpl=templates.find(t=>t.id===b.templateId);
      if(!tpl)throw Error('模板已失效');
      if(tpl.channel==='wechat'){const key=tpl.template_key;const reply=await new Promise((resolve,reject)=>wx.requestSubscribeMessage({tmplIds:[key],success:resolve,fail:reject}));if(reply[key]!=='accept')throw Error('本次未授权微信订阅消息')}
    }
    const sig=JSON.stringify(b);if(sig!==this.sig){this.sig=sig;this.req=id()}b.requestId=this.req;await api.remote('/member/'+m.id+'/actions/'+form.id,'POST',b);this.close();await this.list();toast('已保存')}catch(e){toast(e.message)}finally{this.setData({busy:false})}},
  async code(e){try{const qr=await api.remote('/member/code','POST',{voucherId:e.currentTarget.dataset.id||''});this.setData({qr});wx.pageScrollTo({scrollTop:999999,duration:250})}catch(err){toast(err.message)}},
  // 门店码只接受受限格式，并在提交前再次从后端确认门店仍处于营业状态。
  async scanStore(){if(this.data.busy)return;
    try{const scanned=await new Promise((resolve,reject)=>wx.scanCode({scanType:['qrCode'],success:resolve,fail:reject}));const match=/^ZYSHOP:([a-zA-Z0-9_-]{1,40})$/.exec(scanned.result);if(!match)throw Error('请扫描门店买单码');
      const stores=await this.options('stores.available'),store=stores.find(s=>s.id===match[1]);if(!store)throw Error('门店未营业');
      const r=await new Promise(resolve=>wx.showModal({title:store.name,editable:true,placeholderText:'消费金额（元）',success:resolve}));if(!r.confirm)return;
      const amountFen=yuanToFen(r.content,1,9999999),sig=store.id+'/'+amountFen;
      if(this._scanSig!==sig){this._scanSig=sig;this._scanId=id()}await api.remote('/member/sales/actions/inStore','POST',{storeId:store.id,amountFen,requestId:this._scanId});this._scanSig='';
      const mod=this.data.modules.find(x=>x.id==='sales');this.setData({module:mod,view:mod.views.find(v=>v.id==='mine'),pageNo:1});await this.list();toast('已生成待支付订单')
    }catch(e){toast(e.message||'已退出扫码')}},
  async closeSale(e){if(!await confirm('取消订单','关闭支付后将释放预留库存。'))return;try{await api.remote('/member/wx-sale/'+e.currentTarget.dataset.id+'/close','POST',{});await this.list()}catch(err){toast(err.message)}},
  async syncSale(e){try{const r=await api.remote('/member/wx-sale/'+e.currentTarget.dataset.id+'/sync','POST',{});toast(r.paid?'已支付':'尚未确认支付');await this.list()}catch(err){toast(err.message)}},
  // 客户端支付返回不等于最终到账，必须再向后端同步微信支付结果。
  async paySale(e){if(this.data.busy)return;this.setData({busy:true});try{const path='/member/wx-sale/'+e.currentTarget.dataset.id;const r=await api.remote(path,'POST',{});if(!r.paid)await new Promise((resolve,reject)=>wx.requestPayment({...r.payment,success:resolve,fail:reject}));const result=await api.remote(path+'/sync','POST',{});toast(result.paid?'已支付':'等待支付确认')}catch(err){toast(err.message||'支付未完成')}finally{this.setData({busy:false});await this.list()}},
  recharge(){wx.navigateTo({url:'/pages/recharge/index'})}
})

