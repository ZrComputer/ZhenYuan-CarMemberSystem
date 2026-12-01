'use strict'
// 配置驱动的模块化工作台：只用 DOM textContent 渲染服务端数据。
const $=id=>document.getElementById(id)
const el=(tag,text)=>{const node=document.createElement(tag); if(text!=null)node.textContent=text; return node}
const btn=(label,run)=>{const b=el('button',label);b.type='button';b.onclick=()=>Promise.resolve(run()).catch(e=>status(e.message));return b}
const status=text=>{$('status').textContent=text||''}
const STORAGE_PREFIX='car-member-v111',TOKEN_KEY=STORAGE_PREFIX+'-token'
let token=sessionStorage.getItem(TOKEN_KEY)||'', menu=[], mod,view,rows=[],page=1,selected=null,version=0,formVersion=0
let formAction,requestKey,signature,physicalAttempt,readField=new Map(),searchTimer,actorId='',formSaving=false
const MONEY_KEYS=new Set(['priceFen','price_fen','balance_fen','amount_fen','bonus_fen','total_fen','paid_fen','quoted_fen','fee'])
function fenToYuan(fen){const value=Number(fen);if(!Number.isSafeInteger(value))throw Error('金额数据无效');return (value/100).toFixed(2)}
function yuanToFen(raw,minFen,maxFen){
  const text=String(raw??'').trim(),match=/^(-?)(\d+)(?:\.(\d{1,2}))?$/.exec(text)
  if(!match)throw Error('请输入有效的元金额，最多两位小数')
  const sign=match[1]?-1:1,fen=sign*(Number(match[2])*100+Number((match[3]||'').padEnd(2,'0')))
  if(!Number.isSafeInteger(fen)||fen<minFen||fen>maxFen)throw Error('金额超出允许范围')
  return fen
}
function fieldUsesYuan(field){
  if(field.money)return true
  if(!field.moneyWhen)return false
  const get=readField.get(field.moneyWhen.field)
  return !!get&&field.moneyWhen.values.includes(get())
}
function valueUsesYuan(key,row){
  if(MONEY_KEYS.has(key))return true
  if(key==='delta')return row?.asset==='balance'
  return ['amount','remaining'].includes(key)&&['discount','stored'].includes(row?.kind)
}
async function api(path,method='GET',body) {
  const headers={};if(body!==undefined)headers['Content-Type']='application/json';if(token&&path!=='manage/login')headers.Authorization='Bearer '+token
  const res=await fetch('/api/'+path,{method,headers,body:body===undefined?undefined:JSON.stringify(body)})
  const data=await res.text(); let result;try{result=data?JSON.parse(data):{}}catch{throw Error('服务未返回可识别的数据')}
  if(!res.ok){if(res.status===401 && path!=='manage/login')reset();const error=Error(result.message||'请求失败，请检查服务状态');error.status=res.status;throw error}return result
}
function reset(){sessionStorage.removeItem(TOKEN_KEY);token='';menu=[];mod=view=selected=null;rows=[];actorId='';version++;$('login').hidden=false;$('app').hidden=true}
async function boot(){const result=await api('manage/modules');menu=result.modules;actorId=result.me.id;if(typeof productionBoot==='function'&&!await productionBoot(result))return;$('identity').textContent=result.me.name+' · '+(states[result.me.role]||'');$('login').hidden=true;$('app').hidden=false
  const nav=$('modules');nav.replaceChildren();for(const m of menu){const b=btn(m.title,()=>openModule(m.id));b.dataset.id=m.id;nav.append(b)}
  if(typeof dashboard==='function'&&operatorProfile?.role==='admin'&&(!location.hash||location.hash==='#overview')){await dashboard();return;}
  await openModule(menu.find(m=>m.id===location.hash.slice(1))?.id||'workshop');if(pendingIssue())status('存在结果未确认的发卡请求，请重新打开“发服务次卡”核对后重试。')
}
function shown(k,v,row={}){if(v==null)return '—';if(valueUsesYuan(k,row))return '¥'+fenToYuan(v);if(['created_at','expires_at'].includes(k))return new Date(Number(v)).toLocaleString('zh-CN',{hour12:false});return (['status','state','roleName','kind','asset','tender'].includes(k)?states[v]:null)||String(v)}
function showReceipt(r){let node=$('printArea');if(!node){node=el('div');node.id='printArea';node.hidden=true;document.body.append(node)}node.replaceChildren(el('h2',r.sale.store+' · 订单小票'),el('p',r.sale.id+' · '+r.sale.customer),el('p',shown('state',r.sale.state)));for(const l of r.lines)node.append(el('p',l.name+' × '+l.quantity+'　¥'+(l.price_fen/100).toFixed(2)));node.append(el('p','实收 ¥'+(r.sale.paid_fen/100).toFixed(2)));window.print()}
async function openModule(id){if($('overview'))$('overview').hidden=true;if($('dataSection'))$('dataSection').hidden=false;mod=menu.find(m=>m.id===id)||menu[0];if(!mod)return;location.hash=mod.id;view=mod.views[0];page=1;selected=null;$('search').value='';$('title').textContent=mod.title
  for(const e of $('modules').children)e.classList.toggle('active',e.dataset.id===mod.id)
  $('actions').replaceChildren(...mod.actions.map(a=>btn(a.title,()=>openForm(a))));$('special').replaceChildren()
  if(mod.id==='stores')$('special').append(btn('打印门店买单码',async()=>{if(!selected?.id)throw Error('请点选营业门店');const r=await api('manage/store-code/'+encodeURIComponent(selected.id));let node=$('printArea');if(!node){node=el('div');node.id='printArea';node.hidden=true;document.body.append(node)}const img=el('img');img.src=r.image;node.replaceChildren(el('h2',r.name),el('p','微信小程序内打开会员服务，点击扫码买单。'),img);await img.decode();window.print()}))
  if(mod.id==='members' && mod.actions.some(a=>a.id==='import'))$('special').append(btn('生成老会员绑定码',async()=>{if(!selected?.id)throw Error('请先点选已导入的会员');const r=await api('manage/link-code','POST',{memberId:selected.id});await showTextDialog('核实本人身份后交付，有效期10分钟',r.code)}))
  if(mod.id==='coupons' && mod.actions.some(a=>a.id==='template'))$('special').append(btn('生成实体卡兑换码',()=>generatePhysicalBatch()))
  if(mod.id==='sales'){$('special').append(btn('打印选中订单小票',async()=>{if(!selected?.id)throw Error('请先在订单列表点选一行');showReceipt(await api('manage/receipt/'+encodeURIComponent(selected.id)))}),btn('识别会员码',async()=>{const entry=await formDialog('识别会员码',[{key:'code',label:'扫描或粘贴会员码',maxLength:64}]);const code=entry?.code;if(code){const m=await api('manage/identify','POST',{code});status(m.name+' · '+m.id)}}))}
  if(mod.id==='sales'&&(typeof runtimeConfig==='undefined'||runtimeConfig?.channels?.counter))for(const [action,title] of [['charge','付款码收银'],['status','渠道查单'],['refund','渠道退款']]) {
    if(action==='refund' && !mod.actions.some(a=>a.id==='review'))continue;
    $('special').append(btn(title,async()=>{
      if(!selected?.id)throw Error('请先在订单列表点选一行');const body={saleId:selected.id};
      if(action==='charge'){const entered=await formDialog('付款码收银',[{key:'channel',label:'收款渠道',value:'wechat',options:[{value:'wechat',label:'微信支付'},{value:'alipay',label:'支付宝'}]},{key:'authCode',label:'顾客付款码',maxLength:24}]);if(!entered)return;body.channel=entered.channel;body.authCode=entered.authCode}
      if(action==='refund' && !await formDialog('向原支付渠道提交整单退款',[],{submitLabel:'确认退款'}))return;
      const result=await api('manage/counter/'+action,'POST',body);await loadView();status('渠道订单状态 · '+shown('state',result.state))
    }))
  }
  await loadView()
}
async function loadView(){const current=++version;selected=null;rows=[];draw();status('');$('tabs').replaceChildren(...mod.views.map(v=>{const b=btn(v.title,async()=>{view=v;page=1;$('search').value='';await loadView()});b.classList.toggle('active',v.id===view?.id);return b}))
  if(!view)return true;try{const x=await api('manage/'+mod.id+'/views/'+view.id+'?page='+page+'&q='+encodeURIComponent($('search').value.trim()));if(current===version){rows=x;draw();if(typeof accountButtons==='function'){ $('special').querySelectorAll('[data-account-control]').forEach(node=>node.remove()); accountButtons(); }return true;}return null;}catch(e){if(current===version){status(e.message);return false;}return null;}}
function filtered(){return rows}
function draw(){const cols=view?.columns||[];let tr=el('tr');for(const k of cols)tr.append(el('th',labels[k]||k));$('thead').replaceChildren(tr);let body=$('tbody');body.replaceChildren();for(const r of filtered()){const row=el('tr');row.tabIndex=0;const choose=()=>{selected=r;for(const child of body.children)child.style.background='';row.style.background='#daebdb'};row.onclick=choose;row.onkeydown=e=>{if(e.key==='Enter')choose()};for(const k of cols)row.append(el('td',shown(k,r[k],r)));body.append(row)}
  if(!body.children.length){tr=el('tr');const cell=el('td','暂无记录');cell.colSpan=cols.length||1;tr.append(cell);body.append(tr)}$('page').textContent='第 '+page+' 页';$('prev').disabled=page<=1;$('next').disabled=rows.length<50}
async function sourceSelector(field, seq, initial) {
  const [module, view] = field.source.split('.'), input = selector([]), controls = el('div');
  controls.className = 'select-search';
  const search = el('input'), info = el('span');search.type='search';search.maxLength=40;search.placeholder='搜索候选项';
  let page=1,request=0,timer;
  const prev=btn('上一页',()=>load(Math.max(1,page-1))),next=btn('下一页',()=>load(page+1));
  controls.append(search,prev,info,next);
  async function load(target) {
    const run=++request,chosen=input.value,chosenLabel=input.selectedOptions?.[0]?.textContent;
    input.disabled=true;prev.disabled=next.disabled=true;info.textContent='加载中';
    try {
      const values=await api('manage/'+module+'/views/'+view+'?page='+target+'&q='+encodeURIComponent(search.value.trim()));
      if(seq!==formVersion||run!==request)return;
      const nodes=[new Option('请选择',''),...values.map(r=>new Option(r.label||r.name||r.title||r.id,r.value??r.id))];
      input.replaceChildren(...nodes);
      const selected=chosen||initial;
      if(selected&&!values.some(r=>(r.value??r.id)===selected))input.append(new Option(chosenLabel||('已选：'+selected),selected));
      input.value=selected||'';initial=null;input.disabled=false;page=target;
      prev.disabled=page<=1;next.disabled=values.length<50;info.textContent='第 '+page+' 页';
    }catch(e){if(seq===formVersion&&run===request)info.textContent=e.message+'，请重新搜索'}
  }
  search.oninput=()=>{request++;input.disabled=true;clearTimeout(timer);timer=setTimeout(()=>load(1),250)};
  await load(1);return {input,controls};
}
function pendingIssue(){try{return JSON.parse(sessionStorage.getItem(STORAGE_PREFIX+'-pending-card:'+actorId)||'null')}catch{return null}}
function selector(items){const s=el('select');s.append(new Option('请选择',''));for(const r of items)s.append(new Option(r.label||r.name||r.title||r.id,r.value??r.id));return s}
async function openForm(a){const seq=++formVersion;formAction=a;signature='';const pending=mod.id==='workshop'&&a.id==='issue'?pendingIssue():null;if(pending){signature=JSON.stringify(pending.body);requestKey=pending.requestId}readField=new Map();$('formTitle').textContent=a.title;$('fields').replaceChildren();$('formStatus').textContent='';$('submit').disabled=true;$('fields').disabled=false;$('dialog').showModal()
  try{for(const f of a.fields){let input,get,lookup;const box=el('label',f.title);
    if(f.type==='cart'){const list=el('div'),add=async()=>{const selected=await sourceSelector(f,seq);if(seq!==formVersion)return;const row=el('div'),n=el('input');row.className='cartrow';n.type='number';n.min=1;n.max=999;n.value=1;selected.input.required=true;n.required=true;row.append(selected.input,n,btn('移除',()=>row.remove()),selected.controls);list.append(row)};await add();box.append(list,btn('添加商品',add));get=()=>Array.from(list.children,r=>r.children[0].value+'*'+r.children[1].value).join(',')}
    else{if(f.source){lookup=await sourceSelector(f,seq,pending?.body?.[f.key]);if(seq!==formVersion)return;input=lookup.input}else if(f.options)input=selector(f.options);else if(f.type==='boolean')input=selector([{value:'true',label:'是'},{value:'false',label:'否'}]);else{input=el(f.type==='textarea'?'textarea':'input');if(input.tagName==='INPUT'){input.type=(f.money||f.moneyWhen||f.type==='moneyOrCount')?'text':(f.type||'text');if(f.money||f.moneyWhen||f.type==='moneyOrCount')input.inputMode='decimal'}if(f.maxLength)input.maxLength=f.maxLength;if(!f.money&&!f.moneyWhen&&f.type!=='moneyOrCount'){if(f.min!=null)input.min=f.min;if(f.max!=null)input.max=f.max}}
    const initial=pending?.body?.[f.key]??(a.fields[0].key==='id'&&a.fields[0].optional?selected?.[f.key]:null)??f.default;if(initial!=null)input.value=fieldUsesYuan(f)?fenToYuan(initial):initial;input.required=!f.optional;box.append(input);if(lookup)box.append(lookup.controls);get=()=>f.type==='moneyOrCount'?input.value.trim():fieldUsesYuan(f)?yuanToFen(input.value,f.min,f.max):f.type==='number'?Number(input.value):f.type==='boolean'?input.value==='true':f.type==='password'?input.value:input.value.trim()}
    if(seq!==formVersion)return;readField.set(f.key,get);$('fields').append(box)}$('submit').disabled=false}catch(e){if(seq===formVersion)$('formStatus').textContent=e.message}}
$('editor').onsubmit=async e=>{e.preventDefault();let b;try{b=Object.fromEntries([...readField].map(([k,get])=>[k,get()]))}catch(error){$('formStatus').textContent=error.message;return}const sig=JSON.stringify(b);if(formSaving)return;const issuing=mod.id==='workshop'&&formAction.id==='issue';const pending=issuing?pendingIssue():null;if(pending&&JSON.stringify(pending.body)!==sig&&!confirm('上次发卡结果尚未确认，修改内容将开始一次新的发卡。请先核对已有次卡，是否继续？'))return;if(sig!==signature){signature=sig;requestKey=globalThis.crypto?.randomUUID?crypto.randomUUID():Array.from(crypto.getRandomValues(new Uint8Array(16)),b=>b.toString(16).padStart(2,"0")).join("")}if(issuing){try{sessionStorage.setItem(STORAGE_PREFIX+'-pending-card:'+actorId,JSON.stringify({body:b,requestId:requestKey,memberLabel:pending?.body?.memberId===b.memberId?(pending.memberLabel||b.memberId):b.memberId,serviceLabel:pending?.body?.serviceId===b.serviceId?(pending.serviceLabel||b.serviceId):b.serviceId}))}catch{$('formStatus').textContent='无法保存请求编号，请检查浏览器存储后重试';return}}b.requestId=requestKey;formSaving=true;$('fields').disabled=true;$('submit').disabled=true;$('close').disabled=true
  let saved=false;
  try{await api('manage/'+mod.id+'/actions/'+formAction.id,'POST',b);saved=true;}
  catch(e){$('formStatus').textContent=e.message;}
  finally{formSaving=false;$('fields').disabled=false;$('submit').disabled=false;$('close').disabled=false;}
  if(!saved)return;
  if(issuing){try{sessionStorage.removeItem(STORAGE_PREFIX+'-pending-card:'+actorId);}catch{/* 已确认成功，不因本地存储清理失败报告保存失败。 */}}
  $('dialog').close();
  try{
    if(mod.id==='system'){await boot();status('已保存');}
    else{const refreshed=await loadView();if(refreshed!==null)status(refreshed?'已保存':'已保存，列表刷新失败，请点击刷新重试');}
  }catch{status('已保存，页面刷新失败，请重新加载页面');}
}
$('dialog').oncancel=e=>{if(formSaving)e.preventDefault()}
$('dialog').onclose=()=>{formVersion++;readField.clear();$('fields').replaceChildren();formAction=null}
$('close').onclick=()=>$('dialog').close()
$('credentials').onsubmit=async e=>{
  e.preventDefault();const f=e.target,button=f.querySelector('button[type="submit"]');if(f.dataset.busy==='true')return
  f.dataset.busy='true';button.disabled=true;$('loginStatus').textContent='正在登录……'
  try{const r=await api('manage/login','POST',Object.fromEntries(new FormData(f)));token=r.token;sessionStorage.setItem(TOKEN_KEY,token);f.reset();$('loginStatus').textContent='';await boot()}
  catch(err){$('loginStatus').textContent=err.message}
  finally{f.dataset.busy='false';button.disabled=false}
}
$('logout').onclick=async()=>{try{await api('logout','POST',{})}finally{reset()}};$('refresh').onclick=loadView;$('search').oninput=()=>{version++;clearTimeout(searchTimer);searchTimer=setTimeout(()=>{page=1;loadView()},250)}
$('prev').onclick=()=>{page--;loadView()};$('next').onclick=()=>{page++;loadView()}
$('export').onclick=()=>{if(!view)return;const csv=v=>{let s=String(v??'');if(/^\s*[=+@-]|^[\t\r\n]/.test(s))s="'"+s;return '"'+s.replace(/"/g,'""')+'"'};const lines=[view.columns.map(k=>labels[k]||k),...filtered().map(r=>view.columns.map(k=>shown(k,r[k],r)))];const blob=new Blob(['\ufeff'+lines.map(a=>a.map(csv).join(',')).join('\r\n')],{type:'text/csv;charset=utf-8'});const link=el('a');link.href=URL.createObjectURL(blob);link.download=view.title+'.csv';link.click();setTimeout(()=>URL.revokeObjectURL(link.href),500)}
// 会话恢复由 operations.js 在所有控件就绪后执行。

