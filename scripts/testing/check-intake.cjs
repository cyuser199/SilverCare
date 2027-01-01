// Use only in an isolated, empty four-service demo. Adds one mock appointment.
const { chromium } = require("playwright-core");
const assert = require("node:assert/strict");
const port=Number(process.env.SC_PORT||18687);
const host=n=>"http://127.0.0.1:"+(port+n);
const agent=host(0)+"/api/agent";
const get=async url=>{const r=await fetch(url);assert(r.ok);return r.json()};
async function main() {
  assert((await get(agent+"/mode")).integrated);
  const day=(await get(host(3)+"/api/coordination/demo")).seedDay;
  const counts=async()=>[
    (await get(host(1)+"/api/v1/appointments?userId=u_demo_001")).data.appointments.length,
    (await get(host(1)+"/api/v1/slots?hospitalId=H001&departmentId=D001&date="+day)).data.totalRemaining,
    (await get(host(3)+"/api/coordination/schedule?day="+day)).length
  ];
  const before=await counts();
  assert.equal(before[0],0,"requires an unused demo");
  const b=await chromium.launch({channel:"chrome"});
  try {
    const p=await b.newPage({viewport:{width:390,height:844}});
    p.setDefaultTimeout(8000);
    const errors=[];
    p.on("pageerror",e=>errors.push(e.message));
    const action=name=>p.locator("#actions").getByText(name,{exact:true}).click();
    const step=async (trigger,state)=>{
      const [r]=await Promise.all([p.waitForResponse(r=>r.url()===agent),trigger()]);
      const d=await r.json();
      assert.equal(d.state,state,d.message);
      await p.waitForFunction(m=>document.querySelector("#message").textContent===m,d.message);
      assert(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
      if(!["REVIEW","INVITE"].includes(state)) assert(!d.token);
      return d;
    };
    const say=(s,state)=>step(async()=>{await p.fill("#input",s);await p.press("#input","Enter")},state);
    const choose=(s,state)=>step(()=>action(s),state);
    const open=(i,state)=>step(()=>p.locator("[data-intent]").nth(i).click(),state);
    const start=async()=>{
      const x=await step(()=>p.click("#btn-start"),"ASK");
      assert.equal(x.prompts.length,5);
      assert(!x.message.includes("医院"));
    };
    await p.goto(host(0));
    assert.equal(await p.locator("[data-intent]").count(),5);
    assert.match(await p.innerText("h1"),/有什么可以帮/);
    await start();
    await say("你好","ASK");
    await p.reload();
    assert.match((await open(1,"INFO")).message,/没有/);
    await p.reload();
    assert.match((await open(3,"INFO")).message,/身份证/);
    await p.reload();
    await open(2,"GUIDE");
    await choose("市一医院","GUIDE");
    await choose("市中心","GUIDE");
    await choose("公交","GUIDE");
    assert.match((await say("下午2点","INFO")).message,/13:15/);
    assert.match((await choose("换成打车","INFO")).message,/13:25/);
    await p.reload();
    await open(4,"GUIDE");
    assert.match((await say("儿子","GUIDE")).message,/授权/);
    assert.match((await say("女儿","INFO")).message,/尚未发送/);
    assert.deepEqual(await counts(),before);
    console.log("PASS welcome, schedule, materials, travel, family, no accidental writes");
    await p.reload();
    assert.match((await open(0,"ASK")).message,/哪家医院/);
    await say("明天市一医院心内科，只看明天，自己去，提醒我，不通知","REVIEW");
    await choose("确认并模拟办理","DONE");
    assert.match((await say("查看我的日程","INFO")).message,/14:00/);
    const old=await say("请女儿陪我去","INVITE");
    await choose("取消通知","INFO");
    assert.equal((await (await p.request.post(agent,{data:{confirm:old.token}})).json()).state,"INVALID");
    const active=await say("通知女儿","INVITE");
    assert.match(active.message,/女儿/);
    const invited=await choose("确认并模拟通知","INFO");
    assert.match(invited.card.notification,/已发送给女儿/);
    assert.match((await say("我几点走？","INFO")).message,/13:15/);
    assert.match((await say("通知女儿","INFO")).message,/未重复/);
    assert.deepEqual(await counts(),[1,before[1]-1,before[2]+1]);
    assert.deepEqual(errors,[]);
    console.log("PASS one visit, explicit invitation, cancellation, replay protection");
  } finally { await b.close(); }
}
main().catch(e=>{console.error(e);process.exitCode=1});
