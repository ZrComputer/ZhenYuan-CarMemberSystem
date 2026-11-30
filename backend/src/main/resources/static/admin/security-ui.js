'use strict';
// 两套后台共用的安全对话框，只使用 DOM API 写入文本，避免 HTML 注入。
function formDialog(title, fields, options = {}) {
    return new Promise(resolve => {
        const dialog=document.createElement('dialog'), form=document.createElement('form');
        const heading=document.createElement('h2');heading.textContent=title;form.append(heading);
        const inputs=new Map();
        for(const field of fields){
            const label=document.createElement('label');label.textContent=field.label;
            const input=document.createElement(field.options?'select':'input');
            if(field.options)for(const option of field.options){const node=document.createElement('option');node.value=option.value;node.textContent=option.label;input.append(node);}
            else input.type=field.type||'text';
            input.required=field.required!==false;input.value=field.value??'';
            if(field.min!=null)input.min=field.min;if(field.max!=null)input.max=field.max;
            if(field.maxLength)input.maxLength=field.maxLength;if(field.minLength)input.minLength=field.minLength;
            if(field.type==='password')input.autocomplete=field.key==='currentPassword'?'current-password':'new-password';
            label.append(input);form.append(label);inputs.set(field.key,input);
        }
        const message=document.createElement('p');message.setAttribute('role','alert');
        const actions=document.createElement('div');actions.className='toolbar';
        const cancel=document.createElement('button');cancel.type='button';cancel.textContent=options.required?'退出登录':'取消';
        const submit=document.createElement('button');submit.type='submit';submit.textContent=options.submitLabel||'确认';submit.className='primary';
        actions.append(cancel,submit);form.append(message,actions);dialog.append(form);document.body.append(dialog);
        let busy=false,finished=false;
        const close=value=>{
            if(finished)return;
            finished=true;
            inputs.forEach(input=>{if(input.type==='password')input.value='';});
            dialog.close();dialog.remove();resolve(value);
        };
        dialog.addEventListener('cancel',event=>{if(options.required||busy)event.preventDefault();else close(null);});
        cancel.onclick=async()=>{if(busy)return;if(options.required){try{await fetch('/api/logout',{method:'POST',headers:{Authorization:'Bearer '+token}})}finally{sessionStorage.removeItem(TOKEN_KEY);location.reload();}}else close(null);};
        form.onsubmit=async event=>{
            event.preventDefault();if(busy)return;
            const values=Object.fromEntries([...inputs].map(([key,input])=>[key,input.value]));
            busy=true;submit.disabled=cancel.disabled=true;inputs.forEach(input=>input.disabled=true);message.textContent='';
            try{
                if(options.save){
                    await options.save(values);
                    for(const [key,input] of inputs)if(input.type==='password')values[key]='';
                    close(true);
                }else close(values);
            }
            catch(error){message.textContent=error.message;}
            finally{busy=false;submit.disabled=cancel.disabled=false;inputs.forEach(input=>input.disabled=false);}
        };
        dialog.showModal();
    });
}

async function workPasswordDialog(required=false) {
    const result=await formDialog(required?'首次登录请修改密码':'修改登录密码',[
        {key:'currentPassword',label:'当前密码',type:'password',maxLength:128},
        {key:'newPassword',label:'新密码（12至128位）',type:'password',minLength:12,maxLength:128},
        {key:'repeatPassword',label:'再次输入新密码',type:'password',minLength:12,maxLength:128}
    ],{required,submitLabel:'保存新密码',save:async values=>{
        if(values.newPassword!==values.repeatPassword)throw Error('两次新密码不一致');
        const response=await fetch('/api/manage/password',{method:'POST',headers:{'Content-Type':'application/json',Authorization:'Bearer '+token},body:JSON.stringify({currentPassword:values.currentPassword,newPassword:values.newPassword})});
        const body=await response.json();if(!response.ok)throw Error(body.message||'修改失败');
        token=body.token;sessionStorage.setItem(TOKEN_KEY,token);
    }});
    if(result){if(typeof boot==='function')await boot();else await loadIdentity();}
}

async function showTextDialog(title,text) {
    const dialog=document.createElement('dialog'),heading=document.createElement('h2'),content=document.createElement('pre');
    heading.textContent=title;content.textContent=text;content.style.whiteSpace='pre-wrap';
    const close=document.createElement('button');close.textContent='关闭';close.onclick=()=>{dialog.close();dialog.remove();};
    const copy=document.createElement('button');copy.textContent='复制';copy.onclick=async()=>{try{await navigator.clipboard.writeText(text);copy.textContent='已复制';}catch{copy.textContent='请选中文本复制';}};
    dialog.append(heading,content,copy,close);document.body.append(dialog);dialog.showModal();
}
