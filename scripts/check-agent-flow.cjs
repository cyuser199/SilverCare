const {chromium}=require("playwright-core"), assert=require("node:assert/strict");
(async()=>{
 const browser=await chromium.launch({channel:"chrome",headless:true});
 try{
 await Promise.all([320,390,1280].map(async width=>{
 const page=await browser.newPage({viewport:{width,height:850}});
 page.setDefaultTimeout(5000);
 const errors=[];
 page.on("pageerror",e=>errors.push(e.message));
 const click=selector=>page.locator(selector).click();
 const action=label=>page.locator("#actions").getByText(label,{exact:true}).click();
 const call=async (fn,state)=>{
 const [resp]=await Promise.all([page.waitForResponse(r=>r.url().endsWith('/api/agent')),fn()]);
 const data=await resp.json();assert.equal(data.state,state);
 await page.waitForFunction(t=>document.querySelector('#message').textContent===t,data.message);
 assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));return data};
 const send=(text,state)=>call(async()=>{await page.fill("#input",text);await click("#btn-send")},state);
 const full="市一医院心内科，下周二，接受其他日期，需要陪同，需要提醒，通知女儿";
 await page.goto("http://127.0.0.1:18087");
 await call(()=>click('#btn-start'),'ASK');
 const original=await send(full,'REVIEW');
 await call(()=>action('修改计划'),'EDIT');
 assert.equal(await page.getByText('确认并模拟办理').count(),0);
 const old=await page.request.post("http://127.0.0.1:18087/api/agent",{data:{confirm:original.token}});
 assert.equal((await old.json()).state,'INVALID');
 await send('不通知','REVIEW');
 const card=await call(()=>action('确认并模拟办理'),'DONE');
 assert.equal(card.card.notification,'未通知');
 await call(()=>click('#btn-start'),'ASK');
 const conflict=await send(full,'ASK');assert.match(conflict.message,/冲突/);
 await send('下周四','REVIEW');
 await call(()=>action('确认并模拟办理'),'DONE');
 await page.reload();await click('#btn-schedule');
 await page.locator('#schedule-list .card').nth(1).waitFor();
 assert.equal(await page.locator('#schedule-list .card').count(),2);
 assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
 await click('#btn-back');await call(()=>click('#btn-start'),'ASK');
 await call(()=>action('取消办理'),'CANCELLED');
 assert.deepEqual(errors,[]);console.log(width,'PASS');
 }));
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1})
