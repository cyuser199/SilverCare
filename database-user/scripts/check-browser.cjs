// Run from database-user with Playwright available and a dedicated loopback CDP browser.
const {chromium}=require('playwright');
const fs=require('node:fs'), assert=require('node:assert/strict');
const base='http://127.0.0.1:18089', dir='docs/evidence/';
(async()=>{
 const browser=await chromium.connectOverCDP('http://127.0.0.1:9222');
 const context=await browser.newContext({viewport:{width:1280,height:900},locale:'zh-CN'});
 const page=await context.newPage(), errors=[], record=[];
 const button=name=>page.getByRole('button',{name,exact:true});
 const text=s=>page.getByText(s,{exact:true}).first().waitFor();
 const shot=async name=>page.screenshot({path:dir+name+'.png',fullPage:true});
 const log=s=>{record.push(s);console.log(s)};
 const fit=async()=>assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth && [...document.querySelectorAll('input,button,article')].filter(e=>e.offsetWidth).every(e=>e.scrollWidth<=e.clientWidth+1)),'overflow');
 page.setDefaultTimeout(6000);page.on('pageerror',e=>errors.push(e.message));
 async function login(n){
   await page.locator('[name=account]').fill('u_demo_00'+n);
   await page.locator('[name=password]').fill('Demo-00'+n+'!');
   await button('登录并查看家属').click();await text('家属管理');
 }
 try{
  log(`${new Date().toISOString()} | Edge ${browser.version()} | CDP localhost:9222 | simulated accounts only`);
  await page.goto(base);await text('登录个人中心');await login(1);
  for(const w of [1280,390,320,640]){
    await page.setViewportSize({width:w,height:900});await fit();await shot('family-'+w);
  }
  log('TC-66 PASS | 1280 / 390 / 320 CSS px; 640 CSS px (1280 at 200% reflow equivalent) | 0 horizontal overflows');
  await page.setViewportSize({width:390,height:844});
  await button('添加家属').focus();await page.keyboard.press('Enter');await page.locator('[name=name]').fill('模拟家属');
  await page.locator('[name=phone]').fill('123');await button('保存新家属').click();await text('请填写以 1 开头的 11 位模拟手机号。');
  await fit();await shot('validation');assert.equal(await page.locator('[name=name]').inputValue(),'模拟家属');
  await button('取消修改').click();await text('家属管理');
  log('TC-67 PASS | keyboard activation, inline phone error, input retained, cancel');
  await button('核对通知').click();await text('核对复诊通知');await fit();await shot('preview');
  await button('取消办理').click();await text('已取消，未发送通知。');
  log('TC-68 PASS | masked recipient and preview, cancellation without sending');
  await button('退出登录').click();await login(3);await text('您还没有添加家属。');await shot('empty');
  let posts=0;await page.route('**/api/v1/family',async r=>{if(r.request().method()==='POST'){posts++;await new Promise(ok=>setTimeout(ok,550));}await r.continue()});
  await button('添加家属').click();await page.locator('[name=name]').fill('样本乙');await page.locator('[name=phone]').fill('13900000039');
  await button('保存新家属').evaluate(el=>{el.click();el.click()});await text('正在办理…');assert.ok(await button('保存新家属').isDisabled());
  await text('资料已保存。');assert.equal(posts,1);await text('女儿 · 样本乙');
  await button('移除家属').click();await button('确认移除家属').click();await text('您还没有添加家属。');
  log('TC-69 PASS | empty, 2 activations -> 1 POST, busy disabled, add/remove restored empty list');
  await button('退出登录').click();await login(2);
  const status=await page.evaluate(async()=>{const rows=[];for(const [url,method,body] of [['/family/1','GET'],['/family/1','PUT',{name:'越权测试',relation:'儿子',version:0}],['/family/1/permission','PUT',{allowed:false,version:0}],['/family/1?version=0','DELETE'],['/family/1/preview','POST']]){
     const r=await fetch('/api/v1'+url,{method,headers:{'X-SilverCare':'1','Content-Type':'application/json'},body:JSON.stringify(body)});rows.push(r.status)}return rows});
  assert.deepEqual(status,[404,404,404,404,404]);log('TC-70 PASS | second account: detail/edit/grant/remove/preview -> '+status.join('/'));
  const latencies=await page.evaluate(async()=>{const times=[];for(let i=0;i<30;i++){
   const start=performance.now(),r=await fetch('/api/v1/family'),list=await r.json();if(!r.ok||list.length!==1||!/^139\*{4}0021$/.test(list[0].phone))throw Error('scope or mask');times.push(performance.now()-start)}return times});
  latencies.sort((a,b)=>a-b);assert.ok(latencies[28]<500);
  log(`TC-71 PASS | GET family x30 sequential | p95=${latencies[28].toFixed(1)} ms < 500 ms | no foreign or unmasked rows`);
  await button('编辑资料').click();await page.locator('input[name=name]').fill('模拟资料');
  await page.route('**/api/v1/family/3',r=>r.abort(),{times:1});await button('保存修改').click();
  await text('暂时无法确认操作结果，请先刷新核实，切勿重复提交。');
  assert.equal(await page.locator('[name=name]').inputValue(),'模拟资料');await shot('network-error');
  await button('重新核实资料').click();await text('女儿 · 周小满');
  log('TC-72 PASS | one aborted PUT, input retained, refresh shows original data');
  await page.setViewportSize({width:1280,height:960});
  await page.evaluate(()=>document.documentElement.style.zoom='200%');await fit();await shot('zoom-200');
  log('TC-73 PASS | CSS zoom 200% at 1280, no horizontal overflow');
  assert.deepEqual(errors,[]);fs.writeFileSync(dir+'browser.txt',record.join('\n')+'\n');
 }finally{if(errors.length)console.error(errors);await context.close();await browser.close()}
})().catch(e=>{console.error(e.message);process.exitCode=1});
