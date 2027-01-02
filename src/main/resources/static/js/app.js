// ============================================================================
// 银发暖诊 · 前端主逻辑（成员四）
// 视图切换 + 按 /api/agent 返回的 state 渲染界面
// state 取值：ASK / EDIT / REVIEW / DONE / INFO / CANCELLED / INVALID / ERROR / STOP / BOUNDARY
// ============================================================================

const $ = (id) => document.getElementById(id);

const ui = {
  back: $('btn-back'),
  help: $('btn-help'),
  helpBox: $('help'),
  dialog: $('dialog'),
  message: $('message'),
  form: $('form'),
  input: $('input'),
  voice: $('btn-voice'),
  planBox: $('plan-box'),
  cardBox: $('card-box'),
  actions: $('actions'),
  scheduleList: $('schedule-list'),
  familyList: $('family-list'),
};

let token = null;     // REVIEW 返回的一次性令牌
let busy = false;
let inviting = false;
let currentView = 'home';

// ---------------- 视图切换 ----------------
function showView(name) {
  currentView = name;
  $('view-home').hidden = name !== 'home';
  $('view-schedule').hidden = name !== 'schedule';
  $('view-family').hidden = name !== 'family';
  ui.back.hidden = name === 'home';
  for (const key of ['start','schedule','family']) $('btn-'+key).hidden = name !== 'home';   // 首页省略返回
  window.scrollTo(0, 0);
}

$('btn-start').onclick = () => { showView('home'); startFlow(); };
$('btn-schedule').onclick = () => { showView('schedule'); renderSchedule(); };
$('btn-family').onclick = () => { showView('family'); renderFamily(); };
ui.back.onclick = () => showView('home');
ui.help.onclick = () => {
  ui.helpBox.hidden = !ui.helpBox.hidden;
  ui.help.setAttribute('aria-expanded',String(!ui.helpBox.hidden));
};
$('close-help').onclick = () => ui.help.click();
$('font').onclick = () => {
  const large=document.documentElement.classList.toggle('large');
  $('font').setAttribute('aria-pressed',String(large));
  $('font').textContent = large ? '标准' : '大字';
};
for (const task of document.querySelectorAll('[data-intent]')) {
  task.onclick=()=>send({text:task.dataset.intent});
}
function archive(body) {
  if (!ui.dialog.hidden && ui.message.textContent) {
    const last = document.createElement('div');
    last.className = 'said';
    const label=document.createElement('strong');
    label.textContent='暖诊助手';
    last.append(label,document.createElement('br'),ui.message.textContent);
    $('history').appendChild(last);
  }
  const mine=document.createElement('div');
  mine.className='mine';
  mine.textContent=body.text || (inviting?'确认并模拟通知':'确认并模拟办理');
  if(body.text!=='重新开始') $('history').appendChild(mine);
  $('examples').hidden=true;
  $('welcome').hidden=true;
  ui.dialog.hidden=false;

  ui.input.value='';
  ui.input.placeholder='继续告诉我您的想法…';
  $('voice-status').textContent='';
}
function choices(...labels) {
  for (const label of labels) addAction(label,'secondary',()=>send({text:label}));
}
function suggestions(msg) {
  if (msg.includes('下午可以吗')) return choices('下午行','换个日期');
  if (msg.includes('可改选')) return choices('就这天','换个日期');
  if (msg.includes('哪家医院')) return msg.includes('中心医院') ? choices('市一医院','中心医院') : choices('市一医院','市中医院','市二医院');
  if (msg.includes('针灸推拿科')) return choices('中医内科','针灸推拿科');
  if (msg.includes('骨科')) return choices('骨科');
  if (msg.includes('内分泌科')) return choices('心内科','内分泌科','神经内科','眼科');
  if (msg.includes('心内科')) return choices('心内科','眼科');
  if (msg.includes('哪天')) return choices('明天','后天');
  if (msg.includes('哪位家属')) return choices('女儿','儿子','不通知');
  if (/接受其他日期|需要家属陪同|您需要复诊/.test(msg)) return choices('是','否');
}


function startFlow() {
  ui.input.value = '';
  $('history').replaceChildren();
  ui.dialog.hidden = true;
  clearBoxes();
  send({ text: '重新开始' });
}

function setMessage(text) { ui.message.textContent = text || ''; }

function showInput(visible) {
  ui.form.hidden = !visible;
  if (visible) ui.input.disabled = false;
}

function clearBoxes() {
  ui.planBox.innerHTML = '';
  ui.cardBox.innerHTML = '';
  ui.actions.innerHTML = '';
}

function addAction(label, kind, handler) {
  const b = document.createElement('button');
  b.type = 'button';
  b.className = 'btn ' + (kind === 'primary' ? 'btn-primary' : 'btn-secondary') + ' btn-block';
  b.textContent = label;
  b.onclick = handler;
  ui.actions.appendChild(b);
}

function setBusy(b) {
  document.querySelectorAll('button').forEach((x) => (x.disabled = b));
  if (b) setMessage('正在核对…');
}

// ---------------- 发送 ----------------
async function send(body) {
  if (busy) return;
  busy = true;
  archive(body);
  clearBoxes();
  token = null;
  ui.actions.replaceChildren();
  showInput(false);
  setBusy(true);
  try {
    if (editing) { await editing; editing=null; }
    const reply = await Api.send(body);
    render(reply);
  } catch (err) {
    // 网络/服务器异常：说明原因、保留输入、提供重试
    token = null;
    setMessage('暂时无法确认是否预约成功，请先查看预约记录，或稍后重试。');
    showInput(false);
    clearBoxes();
    if (body.confirm) {
      addAction('查看我的日程', 'primary', () => { showView('schedule'); renderSchedule(); });
    } else {
      setMessage('网络连接失败，您可以修改后重新发送。');
      showInput(true);
      ui.input.value=body.text||'';
      addAction('重试', 'primary', () => send(body));
    }
    addAction('重新开始', 'secondary', () => send({ text: '重新开始' }));
  } finally {
    busy = false;
    setBusy(false);
    ui.dialog.scrollIntoView({block:'start'});
    if(!ui.form.hidden && window.innerWidth>700) ui.input.focus({preventScroll:true});
  }
}

// ---------------- 状态机渲染 ----------------
function render(r) {
  clearBoxes();
  const state = r.state;
  const msg = r.message || '';

  inviting=state==='INVITE';
  if (inviting) {
    token=r.token;
    setMessage(msg);
    showInput(true);
    addAction('确认并模拟通知','primary',()=>send({confirm:token}));
    addAction('取消通知','secondary',()=>send({text:'取消通知'}));
    return;
  }
  if (state==='GUIDE' || (r.prompts?.length && (state==='ASK'||state==='INFO'))) {
    setMessage(msg);
    showInput(true);
    choices(...r.prompts);
    if (state==='GUIDE') addAction('新对话','secondary',startFlow);
    return;
  }
  if (state === 'ASK' || state === 'EDIT') {
    ui.dialog.hidden = false;
    setMessage(msg);
    showInput(true);
    if (r.choices?.length) {
      for(const item of r.choices.slice(0,2)) addAction(item.label,'secondary',()=>send({text:item.text}));
    } else if (state==='ASK' || msg.includes('下午可以吗')) suggestions(msg);
    addAction('取消办理', 'secondary', () => send({ text: '取消' }));
    return;
  }

  if (state === 'REVIEW') {
    token = r.token || null;
    ui.dialog.hidden = false;
    setMessage(msg);
    if (r.changes?.length) {
      const summary=document.createElement('strong');
      summary.textContent=r.changes.join(' · ');
      ui.planBox.appendChild(summary);
    }
    renderPlan(r.plan, r.time);
    showInput(true);
    ui.input.placeholder='想修改？例如“不通知女儿，提醒留着”';
    addAction('确认并模拟办理', 'primary', () => send({ confirm: token }));
    addAction('修改计划', 'secondary', () => send({ text: '修改计划' }));
    addAction('取消办理', 'secondary', () => send({ text: '取消' }));
    return;
  }

  if (state === 'DONE' || state === 'INFO') {
    token = null;
    ui.dialog.hidden = false;
    setMessage(msg);
    renderCard(r.card);
    if (r.card && r.card.notification.includes('可单独重试')) {
      addAction('仅重试通知', 'secondary', () => send({text:'重试通知'}));
    }

    showInput(true);
    ui.input.placeholder='可以继续问我，例如“需要带什么？”';
    if (r.card) choices('我几点走？','要带什么？','通知了谁？');
    addAction('新对话', 'secondary', startFlow);
    return;
  }

  if (state === 'CANCELLED' || state === 'INVALID') {
    token = null;
    ui.dialog.hidden = false;
    setMessage(msg);
    showInput(false);
    addAction('重新开始', 'primary', () => send({ text: '重新开始' }));
    return;
  }

  if (state === 'STOP') {
    token = null;
    ui.dialog.hidden = false;
    setMessage(msg);
    banner('err', '复诊办理已暂停。');
    showInput(false);
    addAction('重新开始', 'primary', () => send({ text: '重新开始' }));
    return;
  }

  if (state === 'BOUNDARY') {
    ui.dialog.hidden = false;
    setMessage(msg);
    showInput(false);
    addAction('重新开始', 'secondary', () => send({ text: '重新开始' }));
    return;
  }

  if (state === 'ERROR') {
    token = null;
    ui.dialog.hidden = false;
    setMessage(msg);
    showInput(false);
    addAction('修改计划', 'secondary', () => send({ text: '修改计划' }));
    addAction('重新查看计划', 'secondary', () => send({ text: '重新查看计划' }));
    addAction('重新开始', 'secondary', () => send({ text: '重新开始' }));
    return;
  }

  // 未知状态兜底
  setMessage(msg || '暂未收到有效回复，请重试。');
  showInput(true);
}

function banner(kind, text) {
  const d = document.createElement('div');
  d.className = 'status status-' + kind;
  d.textContent = text;
  ui.planBox.appendChild(d);
}

// ---------------- 计划确认卡（REVIEW） ----------------
function escapeText(value) {
  const node = document.createElement('span');
  node.textContent = value;
  return node.innerHTML;
}

function renderPlan(plan, time) {
  if (!plan) return;
  const rows = [
    ['医院', plan.hospital],
    ['科室', plan.department],
    ['日期', formatDate(plan.date) + ' ' + time],
    ['陪同', plan.accompany ? '需要家属陪同' : '无需陪同'],
    ['提醒', plan.remind ? '创建复诊及出发提醒' : '不创建提醒'],
    ['通知对象', plan.recipient === '无' ? '不通知家属' : plan.recipient],
  ];
  const box = document.createElement('div');
  box.className = 'card';
  box.innerHTML = '<p class="card-title">请核对复诊计划</p><div class="detail">'
    + rows.map(([k, v]) =>
        '<div class="detail-row"><span class="detail-label">' + k + '</span><span class="detail-value">' + escapeText(v) + '</span></div>')
      .join('')
    + '</div>';
  ui.planBox.appendChild(box);
}

// ---------------- 复诊事项卡（DONE） ----------------
function renderCard(card, container = ui.cardBox) {
  if (!card) return;
  const rows = [
    ['医院科室', card.plan.hospital + ' · ' + card.plan.department],
    ['出发时间', '建议 ' + card.departure + ' 出发'],
    ['携带材料', card.materials.join('、')],
  ];
  const tags = [
    tagOf(card.booking),
    tagOf(card.reminder),
    tagOf(card.notification),
  ].join('');
  const box = document.createElement('div');
  box.className = 'card';
  box.innerHTML = '<p class="card-title">复诊事项</p>'
    + '<p class="big-time">' + formatDate(card.plan.date) + ' ' + escapeText(card.time) + '</p>'
    + '<div class="detail">'
    + rows.map(([k, v]) =>
        '<div class="detail-row"><span class="detail-label">' + k + '</span><span class="detail-value">' + escapeText(v) + '</span></div>')
      .join('')
    + '</div>'
    + '<p>' + tags + '</p>';
  container.appendChild(box);
}

function tagOf(text) {
  const t = text || '';
  let cls = 'tag-ok';
  if (t.includes('失败') || t.includes('核实')) cls = 'tag-err';
  else if (t.indexOf('未') >= 0 || t.indexOf('不通知') >= 0) cls = 'tag-warn';
  return '<span class="tag ' + cls + '">' + escapeText(t) + '</span>';
}

// ---------------- 日程页 ----------------
let scheduleRequest = 0;
async function renderSchedule() {
  const id = ++scheduleRequest;
  const list = ui.scheduleList;
  list.textContent = '正在读取日程…';
  try {
    const cards = await Api.schedule();
    if (id !== scheduleRequest) return;
    list.replaceChildren();
    if (cards.length) {
      cards.forEach(card => renderCard(card, list));
      return;
    }
    list.textContent = '本次会话暂无复诊安排。';
  } catch {
    if (id !== scheduleRequest) return;
    list.textContent = '日程读取失败，请稍后重试。';
    const retry = document.createElement('button');
    retry.className = 'btn btn-secondary btn-block';
    retry.textContent = '重新读取';
    retry.onclick = renderSchedule;
    list.appendChild(retry);
    return;
  }
  const start = document.createElement('button');
  start.className = 'btn btn-primary btn-block';
  start.textContent = '开始复诊';
  start.onclick = () => { showView('home'); startFlow(); };
  list.appendChild(start);
}

async function renderFamily() {
  const list = ui.familyList;
  list.textContent = '正在读取授权信息…';
  try {
    const res = await fetch('/api/agent/family', { cache: 'no-store' });
    if (!res.ok) throw Error();
    const {members, integrated} = await res.json();
    list.textContent = integrated ? '当前为演示账号 u_demo_001。' : '单机演示资料';
    members.forEach(f => {
      const box = document.createElement('div');
      box.className = 'card';
      const title = document.createElement('p');
      title.className = 'card-title';
      title.textContent = f.relation + ' · ' + f.name;
      const info = document.createElement('p');
      info.textContent = f.phone + (f.allowed ? ' · 已授权通知' : ' · 未授权通知');
      box.append(title,info);
      list.appendChild(box);
    });
    if (!members.length) list.append('暂无家属。');
    if (integrated) {
      const link = document.createElement('a');
      link.href = location.protocol+'//'+location.hostname+':'+(Number(location.port)+2)+'/';
      link.target = '_blank';
      link.rel = 'noopener';
      link.textContent = '管理授权与复诊偏好（使用同一演示账号）';
      list.appendChild(link);
    }
  } catch {
    list.textContent = '无法读取家属授权，请确认用户服务已启动后重试。';
  }
}

fetch('/api/agent/mode').then(r => r.json()).then(({integrated}) => {
  document.querySelector('footer .lead').textContent = integrated
    ? '四模块联调'
    : '单机模拟';
}).catch(() => {});

function formatDate(dateStr) {
  if (!dateStr) return '';
  const d = new Date(dateStr + 'T00:00:00');
  if (isNaN(d.getTime())) return dateStr;
  const weeks = ['日', '一', '二', '三', '四', '五', '六'];
  return dateStr + '（周' + weeks[d.getDay()] + '）';
}

// ---------------- 事件绑定 ----------------
ui.form.onsubmit = (e) => {
  e.preventDefault();
  const text = ui.input.value.trim();
  if (!text) return;
  send({ text });
};

function startEditing() {
  if (token) {
    token = null;
    ui.actions.replaceChildren();
    ui.planBox.replaceChildren();
    setMessage('正在修改，请发送新的要求，重新核对后再办理。');
    addAction(inviting?'新对话':'取消办理','secondary',inviting?startFlow:()=>send({text:'取消'}));
    // Invalidate the server token immediately. Wait for this before a later change.
    editing = Api.send({text:inviting?'取消通知':'修改计划'}).catch(()=>null);
  }
}
let editing;
ui.input.addEventListener('input',startEditing);
ui.input.onkeydown = e => {
  if (e.key==='Enter' && !e.shiftKey && !e.isComposing) {
    e.preventDefault();
    ui.form.requestSubmit();
  }
};
ui.voice.onclick = () => {
  const status=$('voice-status');
  status.textContent=Voice.supported?'请说话，识别后请核对再发送。':'已填入模拟语音示例，请核对。';
  Voice.start(text => {
    if (busy || ui.form.hidden) return;
    startEditing();
    ui.input.value=text;
    ui.input.focus();
  },()=>{status.textContent='语音暂不可用，请检查麦克风权限，或直接输入文字。'});
};
