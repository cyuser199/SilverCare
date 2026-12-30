'use strict';
const $=s=>document.querySelector(s), view=$('#view'), feedback=$('#feedback');
let me, family=[], busy=false, pending=null, back;
const esc=value=>String(value??'').replace(/[&<>"']/g,c=>`&#${c.charCodeAt(0)};`);
function say(text,error=false){feedback.className=error?'bad':'';feedback.textContent=text;}
function screen(title,html,previous){
  back=previous; $('#back').style.visibility=previous?'visible':'hidden';
  document.title=title+' · 银发暖诊'; $('#title').textContent=title; say(''); view.innerHTML=html;
  $('#title').focus(); window.scrollTo(0,0);
}
function button(label,op,style=''){return `<button type="button" class="${style}" data-op="${op}">${label}</button>`;}
async function api(path,method='GET',data){
  const response=await fetch('/api/v1'+path,{method,headers:{'Content-Type':'application/json','X-SilverCare':'1'},
    body:data?JSON.stringify(data):undefined,signal:AbortSignal.timeout(10000)});
  if(response.status===204)return;
  const result=await response.json();
  if(!response.ok){if(response.status===401&&path!='/session')login(); throw Error(result.message||'请核实资料后再试。');}
  return result;
}
async function run(task){
  if(busy)return; busy=true; say('正在办理…');
  const controls=[...document.querySelectorAll('#view button,#back')];controls.forEach(b=>b.disabled=true);
  try{await task(); if(feedback.textContent==='正在办理…')say('');}
  catch(e){
    const unknown=e instanceof TypeError||e.name==='TimeoutError';
    say(unknown?'暂时无法确认操作结果，请先刷新核实，切勿重复提交。':e.message,true);
    if(unknown && !$('[data-op="reload"]'))view.insertAdjacentHTML('beforeend',button('重新核实资料','reload'));
    feedback.scrollIntoView({block:'nearest'});
  }finally{busy=false;controls.forEach(b=>b.disabled=false);}
}
function field(name,title,value='',type='text',hint=''){
  return `<label>${title}<input name="${name}" value="${esc(value)}" type="${type}" autocomplete="off" aria-describedby="${name}Error">
    ${hint?`<span class="hint">${hint}</span>`:''}<span class="err" id="${name}Error" role="alert"></span></label>`;
}
function login(){
  me=null; family=[]; pending=null;
  screen('登录个人中心',`<form class="fields" id="login">${field('account','模拟账号')}${field('password','模拟密码','','password')}
    <button class="primary">登录并查看家属</button></form><details><summary>查看模拟账号说明</summary><p>账号 u_demo_001，密码 Demo-001!。将两处 001 同时换成 002 或 003，可验证不同家庭和空列表。请勿输入真实资料。</p></details>`);
}
async function home(msg=''){
  const profile=await api('/me'), rows=await api('/family');me=profile;family=rows;pending=null;
  screen('家属管理',`<article><h2>我的资料</h2><p>${esc(me.name)}　${esc(me.phone)}</p><div class="actions">${button('修改个人资料','profile')}${button('退出登录','logout')}</div></article>
   <p>您有 ${rows.length} 位家属。允许通知与需要陪同是两件事，通知前还需您确认。</p>
   ${button('添加家属','new','primary')}${!rows.length?'<article>您还没有添加家属。</article>':''}
   ${rows.map(m=>`<article data-id="${m.id}"><h2>${esc(m.relation)} · ${esc(m.name)}</h2><p>${esc(m.phone)}</p>
   <p class="${m.allowed?'good':'warn'}">${m.allowed?'已允许通知':'尚未授权通知'}</p>
   <div class="actions">${button('编辑资料','edit')}${button(m.allowed?'撤销授权':'允许通知','grant')}${m.allowed?button('核对通知','preview'):''}${button('移除家属','remove','bad')}</div></article>`).join('')}`);
  say(msg);
}
function edit(m,personal=false){
  const label=personal?'修改个人资料':m?'编辑家属资料':'添加家属';
  screen(label,`<form class="fields" id="edit">${field('name','姓名',m?.name)}
    ${personal?'':`<label>与您的关系<select name="relation"><option>女儿</option><option ${m?.relation==='儿子'?'selected':''}>儿子</option></select></label>`}
    ${field('phone',m?'新手机号':'手机号','','tel',m?`当前 ${esc(m.phone)}，留空保留原号码。`:'请填写 11 位模拟手机号。')}
    ${!personal&&m?'<p class="warn">保存后将撤销原通知授权，需重新允许。</p>':''}
    <button class="primary">${label==='添加家属'?'保存新家属':'保存修改'}</button>${button('取消修改','back')}</form>`,()=>home());
  $('#edit').onsubmit=e=>{
    e.preventDefault();const f=e.target, data=Object.fromEntries(new FormData(f));let first;
    for(const [key,valid,msg] of [['name',/^[\p{Script=Han}a-zA-Z]{2,20}$/u.test(data.name),'请填写 2 至 20 个汉字或英文字母。'],
      ['phone',(m&&!data.phone)||/^1[3-9][0-9]{9}$/.test(data.phone),'请填写以 1 开头的 11 位模拟手机号。']]){
      $('#'+key+'Error').textContent=valid?'':msg;f.elements[key].setAttribute('aria-invalid',String(!valid));if(!valid)first??=key;
    }
    if(first){f.elements[first].focus();return;}
    if(!data.phone)delete data.phone;if(m)data.version=m.version;
    run(async()=>{await api(personal?'/me':m?'/family/'+m.id:'/family',m?'PUT':'POST',data);await home('资料已保存。');});
  };
}
function review(title,body,action,submit,cancel=()=>home()){
  screen(title,`<article>${body}<button id="submit" class="primary">${action}</button>${button('取消办理','back')}</article>`,cancel);
  $('#submit').onclick=()=>run(submit);
}
$('#help').onclick=()=>$('dialog').showModal();$('#back').onclick=()=>run(back);
view.addEventListener('submit',e=>{
  if(e.target.id!=='login')return;e.preventDefault();const credentials=Object.fromEntries(new FormData(e.target));
  run(async()=>{await api('/session','POST',credentials);await home();});
});
view.onclick=e=>{
  const op=e.target.dataset.op;if(!op||busy)return;
  const m=family.find(x=>x.id===Number(e.target.closest('article')?.dataset.id));
  const path='/family/'+m?.id, who=m?`<h2>${esc(m.relation)} · ${esc(m.name)}</h2><p>${esc(m.phone)}</p>`:'';
  switch(op){
    case 'reload':run(()=>home());break;
    case 'back':run(back);break;
    case 'logout':run(async()=>{await api('/session','DELETE');login();say('您已退出登录。');});break;
    case 'new':edit(null);break;
    case 'profile':edit(me,true);break;
    case 'edit':edit(m);break;
    case 'grant':review('核对通知授权',who+`<p>${m.allowed?'撤销后，对方将不再收到新的复诊通知。':'允许后，仍须逐次确认才会模拟通知，不会自动安排陪同。'}</p>`,m.allowed?'确认撤销授权':'确认允许通知',async()=>{
      await api(path+'/permission','PUT',{allowed:!m.allowed,version:m.version});await home(m.allowed?'通知授权已撤销。':'已允许通知。');});break;
    case 'remove':review('核对移除家属',who+'<p>将从您的列表移除此人，并撤销通知授权。原有预约不会取消。</p>','确认移除家属',async()=>{
      await api(path+'?version='+m.version,'DELETE');await home('已移除家属并撤销授权。');});break;
    case 'preview':run(async()=>{
      pending=await api(path+'/preview','POST');
      review('核对复诊通知',`<h2>通知对象</h2><p>${esc(pending.recipient)}</p><h2>将发送的内容</h2><section>${esc(pending.message)}</section><p>仅模拟通知，不会修改预约或陪同安排。</p>`,'确认并模拟通知',async()=>{
        const result=await api('/confirm','POST',{token:pending.token});pending=null;
        screen('通知结果',`<article><h2 class="good">${esc(result.message)}</h2>${button('返回家属管理','back','primary')}</article>`,()=>home());
      },async()=>{await api('/preview','DELETE');await home('已取消，未发送通知。');});});break;
  }
};
run(()=>home());
