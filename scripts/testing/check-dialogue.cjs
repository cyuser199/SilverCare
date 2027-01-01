// Requires an unused integrated demo. Creates one simulated appointment.
const {chromium} = require("playwright-core");
const assert = require("node:assert/strict");
const port=Number(process.env.SC_PORT || 18587);
const coord="http://127.0.0.1:"+(port+3)+"/api/coordination";
const read=async url=>{const r=await fetch(url);assert(r.ok);return r.json()};
const app="http://127.0.0.1:"+port, agent=app+"/api/agent";
const appointments="http://127.0.0.1:"+(port+1)+"/api/v1";
const books=async()=> (await (await fetch(appointments+"/appointments?userId=u_demo_001")).json()).data.appointments;
async function run(){
  assert((await (await fetch(agent+"/mode")).json()).integrated);
  assert.equal((await books()).length,0,"Start with fresh demo data");
  const day=(await read(coord+"/demo")).seedDay;
  const events=async()=> (await read(coord+"/schedule?day="+day)).length;
  const remaining=async()=> (await read(appointments+"/slots?hospitalId=H001&departmentId=D001&date="+day)).data.totalRemaining;
  const initial={events:await events(),slots:await remaining()};
  const browser=await chromium.launch({channel:"chrome",headless:true});
  try {
    const probe=await browser.newPage();
    const turn=async data=>(await probe.request.post(agent,{data:typeof data==="string"?{text:data}:data})).json();
    assert.equal((await turn("老地方")).state,"ASK");
    assert.equal((await turn("就你说的第二个")).state,"EDIT");
    assert.equal((await turn("药怎么吃")).state,"BOUNDARY");
    const old=await turn("明天去市一医院心内科，只看明天，自己去，要提醒，不通知");
    assert.equal(old.state,"REVIEW");
    assert.equal((await turn("胸痛")).state,"STOP");
    assert.equal((await turn({confirm:old.token})).state,"STOP");
    assert.equal((await books()).length,0);
    console.log("TC-103 PASS");
    await probe.close();
    for (const width of [320,1280,390]) {
      const page=await browser.newPage({viewport:{width,height:850}});
      page.setDefaultTimeout(9500);
      const errors=[];
      page.on("pageerror",e=>errors.push(e.message));
      const check=async()=>assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),"overflow "+width);
      const shot=async name=>{
        if(process.env.SC_OUT) await page.screenshot({path:process.env.SC_OUT+"/"+width+"-"+name+".png"});
      };
      const step=async (trigger,state)=>{
        const [r]=await Promise.all([page.waitForResponse(r=>r.url()===agent && r.request().postDataJSON().text!=="修改计划"),trigger()]);
        const data=await r.json();
        assert.equal(data.state,state,data.message);
        await page.waitForFunction(m=>document.querySelector("#message").textContent===m,data.message);
        await check();
        return data;
      };
      const send=(s,state)=>step(async()=>{await page.fill("#input",s);await page.click("#btn-send")},state);
      const act=label=>page.locator("#actions").getByText(label,{exact:true}).click();
      await page.goto(app);
      await page.click("#btn-help");
      await page.click("#close-help");
      await check();
      await shot("home");
      await page.click("#font");
      await check();
      if(width!==320) await page.click("#font");
      await page.fill("#input","明天去市一医院心内科，尽量早些。只看明天，我从市中心坐公交。提醒我，告诉女儿，不用她陪。");
      const offer=await step(()=>page.click("#btn-send"),"ASK");
      assert.match(offer.message,/08:30.*冲突.*10:00.*已满.*14:00.*下午可以吗/);
      assert(!offer.token);
      await shot("offer");
      if(width===320){
        const no=await send("下午不行。","ASK");
        assert.match(no.message,/哪天/);
        assert(!no.token);
        await step(()=>act("取消办理"),"CANCELLED");
      }else{
        const review=await send("下午行，别告诉她了，提醒留着。","REVIEW");
        assert.equal(review.time,"14:00");
        assert.equal(review.plan.recipient,"无");
        assert(review.plan.remind && !review.plan.accompany && !review.plan.flexible);
        assert.equal((await books()).length,0);
        assert.equal(await events(),initial.events);
        assert.equal(await remaining(),initial.slots);
        await shot("review");
        if(width===1280){
          const changed=await send("改从城北打车","REVIEW");
          assert.equal(changed.plan.origin,"NORTH");
          assert.equal(changed.plan.transport,"CAR");
          const stale=await page.request.post(agent,{data:{confirm:review.token}});
          assert.equal((await stale.json()).state,"INVALID");
          await step(()=>act("取消办理"),"CANCELLED");
        }else{
          const done=await step(()=>act("确认并模拟办理"),"DONE");
          assert.equal(done.card.departure,"13:15");
          assert.match(done.card.reminder,/已创建/);
          assert.equal(done.card.notification,"未通知");
          const replay=await (await page.request.post(agent,{data:{confirm:review.token}})).json();
          assert.equal(replay.card.booking,done.card.booking);
          await shot("done");
          for(const [q,expected] of [["我几点走？",/13:15/],["要带什么？",/身份证|社保卡/],["通知了谁？",/未通知/],["我啥时候从家动身",/13:15/]]){
            const info=await send(q,"INFO");
            assert.match(info.message,expected);
            assert(!info.token);
            console.log(q,info.message);
          }
          await shot("info");
          assert.equal((await books()).length,1);
          assert.equal(await events(),initial.events+1);
          assert.equal(await remaining(),initial.slots-1);
          console.log("TC-101 PASS",day,"remaining",initial.slots,"->",await remaining());
          assert.equal((await (await page.request.get(agent+"/schedule")).json()).length,1);
        }
      }
      assert.deepEqual(errors,[]);
      console.log(width,"PASS");
      await page.close();
    }
  }finally{await browser.close()}
}
run().catch(e=>{console.error(e);process.exitCode=1});
