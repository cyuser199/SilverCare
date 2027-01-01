// Run on a fresh, isolated fixture. Never clear an existing user's preferences.
const {chromium}=require("playwright-core");
const assert=require("node:assert/strict");
const port=Number(process.env.SC_PORT||18587);
const app="http://127.0.0.1:"+port;
(async()=>{
  const browser=await chromium.launch({channel:"chrome"});
  try {
    const p=await browser.newPage({viewport:{width:390,height:850}});
    p.setDefaultTimeout(7000);
    const context=async()=> (await p.request.get(app+"/api/agent/context")).json();
    assert.deepEqual(await context(),{},"Requires empty preferences");
    await p.goto("http://127.0.0.1:"+(port+2));
    await p.fill('[name="account"]','u_demo_001');
    await p.fill('[name="password"]','Demo-001!');
    await p.click('#login button');
    await p.click('[data-op="preferences"]');
    await p.selectOption('#place','H002-D006');
    await p.selectOption('#transport','CAR');
    await p.click('#remember');
    await p.waitForSelector('[data-op="preferences"]');
    const saved=await context();
    assert.equal(saved.department,"针灸推拿科");
    assert.equal(saved.transport,"CAR");
    let r=await (await p.request.post(app+"/api/agent",{data:{text:"明天去老地方，接受其他日期，自己去，提醒我，不通知"}})).json();
    if (r.state==="ASK") {
      assert.match(r.message,/可改选/);
      assert(!r.token);
      r=await (await p.request.post(app+"/api/agent",{data:{text:"就这天"}})).json();
    }
    assert.equal(r.state,"REVIEW",r.message);
    assert.equal(r.plan.hospital,"市中医院",r.message);
    assert.equal(r.plan.recipient,"无");
    await p.request.post(app+"/api/agent",{data:{text:"取消"}});
    await p.click('[data-op="preferences"]');
    await p.click('#forget');
    await p.waitForSelector('[data-op="preferences"]');
    assert.deepEqual(await context(),{});
    console.log("PASS save, recall and clear, no default recipient");
  } finally {await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
