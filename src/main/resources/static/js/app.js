// ============================================================================
// 银发暖诊 · 前端主逻辑（成员四）
// 视图切换 + 按 /api/agent 返回的 state 渲染界面
// state 取值：ASK / REVIEW / DONE / CANCELLED / INVALID / ERROR / STOP / BOUNDARY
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
let currentView = 'home';

// ---------------- 视图切换 ----------------
function showView(name) {
  currentView = name;
  $('view-home').hidden = name !== 'home';
  $('view-schedule').hidden = name !== 'schedule';
  $('view-family').hidden = name !== 'family';
  ui.back.hidden = name === 'home';   // 首页省略返回
  window.scrollTo(0, 0);
}

$('btn-start').onclick = () => { showView('home'); startFlow(); };
$('btn-schedule').onclick = () => { showView('schedule'); renderSchedule(); };
$('btn-family').onclick = () => { showView('family'); renderFamily(); };
ui.back.onclick = () => showView('home');
ui.help.onclick = () => { ui.helpBox.hidden = !ui.helpBox.hidden; };

function startFlow() {
  ui.input.value = '';
  ui.dialog.hidden = false;
  clearBoxes();
  send({ text: '重新开始' });
}

function setMessage(text) { ui.message.textContent = text || ''; }

function showInput(visible) {
  ui.form.hidden = !visible;
  if (visible) ui.input.focus();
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
  if (b) setMessage('正在办理…');
}

// ---------------- 发送 ----------------
async function send(body) {
  if (busy) return;
  busy = true;
  token = null;
  ui.actions.replaceChildren();
  showInput(false);
  setBusy(true);
  try {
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
      setMessage('网络连接失败，您可以重试。');
      addAction('重试', 'primary', () => send(body));
    }
    addAction('重新开始', 'secondary', () => send({ text: '重新开始' }));
  } finally {
    busy = false;
    setBusy(false);
  }
}

// ---------------- 状态机渲染 ----------------
function render(r) {
  clearBoxes();
  const state = r.state;
  const msg = r.message || '';

  if (state === 'ASK' || state === 'EDIT') {
    ui.dialog.hidden = false;
    setMessage(msg);
    showInput(true);
    addAction('取消办理', 'secondary', () => send({ text: '取消' }));
    return;
  }

  if (state === 'REVIEW') {
    token = r.token || null;
    ui.dialog.hidden = false;
    setMessage(msg);
    renderPlan(r.plan);
    showInput(false);
    addAction('确认并模拟办理', 'primary', () => send({ confirm: token }));
    addAction('修改计划', 'secondary', () => send({ text: '修改计划' }));
    addAction('取消办理', 'secondary', () => send({ text: '取消' }));
    return;
  }

  if (state === 'DONE') {
    token = null;
    ui.dialog.hidden = false;
    setMessage(msg);
    renderCard(r.card);

    showInput(false);
    addAction('查看我的日程', 'secondary', () => { showView('schedule'); renderSchedule(); });
    addAction('重新开始', 'primary', () => send({ text: '重新开始' }));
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
    banner('err', '请立即联系当地急救服务或寻求身边人员帮助。');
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
function renderPlan(plan) {
  if (!plan) return;
  const rows = [
    ['医院', plan.hospital],
    ['科室', plan.department],
    ['日期', formatDate(plan.date) + ' 09:00'],
    ['陪同', plan.accompany ? '需要家属陪同' : '无需陪同'],
    ['提醒', plan.remind ? '创建复诊及出发提醒' : '不创建提醒'],
    ['通知对象', plan.recipient === '无' ? '不通知家属' : plan.recipient],
  ];
  const box = document.createElement('div');
  box.className = 'card';
  box.innerHTML = '<p class="card-title">请核对复诊计划</p><div class="detail">'
    + rows.map(([k, v]) =>
        '<div class="detail-row"><span class="detail-label">' + k + '</span><span class="detail-value">' + v + '</span></div>')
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
    + '<p class="big-time">' + formatDate(card.plan.date) + ' ' + card.time + '</p>'
    + '<div class="detail">'
    + rows.map(([k, v]) =>
        '<div class="detail-row"><span class="detail-label">' + k + '</span><span class="detail-value">' + v + '</span></div>')
      .join('')
    + '</div>'
    + '<p>' + tags + '</p>';
  container.appendChild(box);
}

function tagOf(text) {
  const t = text || '';
  let cls = 'tag-ok';
  if (t.indexOf('失败') >= 0) cls = 'tag-err';
  else if (t.indexOf('未') >= 0 || t.indexOf('不通知') >= 0) cls = 'tag-warn';
  return '<span class="tag ' + cls + '">' + t + '</span>';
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

function renderFamily() {
  // 演示数据：真实数据由成员五（database-user）提供
  const families = [
    { rel: '女儿', name: '王*丽', phone: '138****1234', accompany: true, notify: true },
    { rel: '儿子', name: '王*强', phone: '139****5678', accompany: false, notify: true },
  ];
  ui.familyList.textContent = '以下为模拟家属资料，仅供演示。';
  families.forEach((f) => {
    const box = document.createElement('div');
    box.className = 'card';
    box.innerHTML = '<p class="card-title">' + f.rel + ' ' + f.name + '</p>'
      + '<p class="help">电话 ' + f.phone + '</p>'
      + '<div class="detail">'
      + '<div class="detail-row"><span class="detail-label">需要陪同</span><span class="detail-value">' + (f.accompany ? '是' : '否') + '</span></div>'
      + '<div class="detail-row"><span class="detail-label">发送通知</span><span class="detail-value">' + (f.notify ? '是' : '否') + '</span></div>'
      + '</div>';
    ui.familyList.appendChild(box);
  });
  const note = document.createElement('p');
  note.className = 'help';
  note.textContent = '通知内容将在发送前展示，未经授权不会发送。联系方式已脱敏。';
  ui.familyList.appendChild(note);
}

// ---------------- 日期格式化（补全年份与星期） ----------------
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
  ui.input.value = '';
  send({ text });
};

ui.voice.onclick = () => {
  Voice.start((text) => { ui.input.value = text; });
};
