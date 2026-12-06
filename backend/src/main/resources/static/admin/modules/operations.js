'use strict';
// 通用模块渲染器之外的生产运维、账号、退款和实体卡特殊操作。
let operatorProfile, runtimeConfig;
Object.assign(labels,{priceFen:'价格（元）',price_fen:'价格（元）',balance_fen:'余额（元）',paid_fen:'实收金额（元）',total_fen:'订单金额（元）',amount_fen:'金额（元）',bonus_fen:'赠送金额（元）',quoted_fen:'服务计价（元）',fee:'佣金金额（元）',version:'资料版本',must_change_password:'待修改初始密码',target_id:'操作对象',detail:'操作说明'});
async function productionBoot(result) {
    operatorProfile=await api('manage/me');$('overviewButton').hidden=operatorProfile.role!=='admin';
    if(operatorProfile.mustChangePassword){workPasswordDialog(true);return false;}
    try{const response=await fetch('/api/config');runtimeConfig=await response.json();
        document.querySelectorAll('.mark').forEach(node=>node.textContent=runtimeConfig.brand);
    }catch{runtimeConfig={channels:{}};}
    return true;
}

async function dashboard() {
    if(operatorProfile?.role!=='admin')return;
    version++;mod=null;view=null;selected=null;location.hash='overview';
    $('title').textContent='营业工作台';$('actions').replaceChildren();$('tabs').replaceChildren();$('special').replaceChildren();
    $('dataSection').hidden=true;$('overview').hidden=false;status('正在加载营业概况……');
    try{
        const data=await api('manage/dashboard');$('overview').replaceChildren();
        const grid=el('div');grid.className='metric-grid';
        for(const [key,label] of [['members','会员'],['vehicles','车辆'],['pending','待接单'],['working','施工中'],['afterSales','待处理售后'],['messageFailures','投递失败']]){
            const card=el('article');card.className='metric';card.append(el('span',label),el('strong',String(data[key])));grid.append(card);
        }
        const channels=el('div');channels.className='channel-status';
        for(const [key,label] of [['wechatLogin','微信登录'],['wechatPay','微信支付'],['counter','柜台扫码收银'],['message','消息投递']])
            channels.append(el('span',label+' · '+(runtimeConfig?.channels?.[key]?'已配置':'未开通')));
        $('overview').append(grid,el('h2','服务状态'),channels,el('p','从左侧选择业务模块处理会员、车辆、卡券、工单和订单。'));status('');
    }catch(error){status(error.message);}
}

function accountButtons() {
    if(mod?.id==='coupons'&&view?.id==='physical'&&operatorProfile?.role==='admin'){
        const button=btn('重新下载选中批次',async()=>{if(!selected?.id)throw Error('请先选择实体卡批次');saveCodes(await api('manage/physical-batches/'+encodeURIComponent(selected.id)+'/codes'));});
        button.dataset.accountControl='true';$('special').append(button);
    }

    if(mod?.id==='sales'&&operatorProfile?.role==='admin'&&runtimeConfig?.channels?.wechatPay){
        for(const [action,label] of [['','微信订单原路退款'],['/sync','查询微信退款结果']]){
            const button=btn(label,async()=>{if(!selected?.id)throw Error('请先选择小程序微信支付订单');const id=selected.id;
                if(!action&&!await formDialog('确认向原微信支付订单整单退款',[],{submitLabel:'确认提交退款'}))return;
                const result=await api('manage/wechat-refunds/'+encodeURIComponent(id)+action,'POST',{});await loadView();
                status('微信退款状态：'+({SUCCESS:'已退款',PROCESSING:'处理中',ABNORMAL:'退款异常，请在商户平台处理',CLOSED:'退款已关闭，请核查商户平台'}[result.state]||result.state));});
            button.dataset.accountControl='true';$('special').append(button);
        }
    }
    if(mod?.id!=='members'||view?.id!=='team'||operatorProfile?.role!=='admin')return;
    const buttons=[btn('调整选中工作账号',async()=>{
        if(!selected?.id)throw Error('请先选择一位工作账号');
        const current=selected;
        const result=await formDialog('调整 '+current.name+' 的账号',[
            {key:'role',label:'岗位',value:current.roleName,options:[{value:'staff',label:'员工'},{value:'admin',label:'管理员'}]},
            {key:'enabled',label:'账号状态',value:String(current.enabled),options:[{value:'1',label:'启用'},{value:'0',label:'停用'}]}
        ],{save:values=>api('manage/accounts/'+encodeURIComponent(current.id),'PUT',{role:values.role,enabled:Number(values.enabled),version:current.version})});
        if(result){await loadView();status('工作账号已更新，原会话已撤销');}
    }),btn('重置选中账号密码',async()=>{
        if(!selected?.id)throw Error('请先选择一位工作账号');const current=selected;
        const result=await formDialog('重置 '+current.name+' 的临时密码',[
            {key:'password',label:'临时密码（对方首次登录后必须修改）',type:'password',minLength:12,maxLength:128}
        ],{save:values=>api('manage/accounts/'+encodeURIComponent(current.id)+'/reset-password','POST',values)});
        if(result)status('临时密码已重置，原会话已撤销');
    })];buttons.forEach(node=>node.dataset.accountControl='true');$('special').append(...buttons);
}

$('overviewButton').onclick=dashboard;
$('refresh').onclick=()=>mod?loadView():dashboard();
$('passwordButton').onclick=()=>workPasswordDialog(false);
if(token)boot().catch(error=>{reset();$('loginStatus').textContent=error.message;});

function saveCodes(result){
    const link=el('a');link.href=URL.createObjectURL(new Blob([result.codes.join('\n')],{type:'text/plain;charset=utf-8'}));
    link.download=result.batch+'.txt';link.click();setTimeout(()=>URL.revokeObjectURL(link.href),1000);
}
async function generatePhysicalBatch(){
    if(!selected?.id||view?.id==='physical')throw Error('请先在券种列表中选择券种');
    const type=selected.id,storageKey=STORAGE_PREFIX+'-physical:'+actorId;
    let previous;try{previous=JSON.parse(sessionStorage.getItem(storageKey)||'null')}catch{previous=null;}
    const modes=previous?[{value:'retry',label:'继续或重新下载上一次请求'},{value:'new',label:'生成新批次'}]:[{value:'new',label:'生成新批次'}];
    const values=await formDialog('生成实体卡兑换码',[
        {key:'quantity',label:'张数（1至100）',type:'number',min:1,max:100,value:previous?.quantity||1},
        {key:'mode',label:'操作',value:previous?'retry':'new',options:modes}
    ]);if(!values)return;
    const quantity=Number(values.quantity);
    if(values.mode==='retry'&&(!previous||previous.type!==type||previous.quantity!==quantity))throw Error('重试需要选择原券种及原张数；已生成的批次也可在实体卡批次列表重新下载');
    const attempt=values.mode==='retry'?previous:{type,quantity,requestId:crypto.randomUUID()};
    sessionStorage.setItem(storageKey,JSON.stringify(attempt));
    const result=await api('manage/physical','POST',{typeId:attempt.type,quantity:attempt.quantity,requestId:attempt.requestId});
    saveCodes(result);status('批次已生成，可在实体卡批次列表重新下载。新建下一批时请明确选择“生成新批次”。');
}
