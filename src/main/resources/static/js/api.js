// ============================================================================
// 银发暖诊 · 接口封装（成员四维护）
// 集中封装 POST /api/agent：同一浏览器会话由 fetch 自动带上 JSESSIONID。
// 一次只传 text 或 confirm 之一。
// 返回值字段：state、message、plan、token、card（后三项允许为空）。
// ============================================================================

const Api = {
  async schedule() {
    const res = await fetch('/api/agent/schedule', { cache: 'no-store' });
    if (!res.ok) throw new Error('HTTP ' + res.status);
    return res.json();
  },
  /**
   * 发送一条消息。
   * @param {{text?: string, confirm?: string}} body
   * @returns {Promise<{state:string, message:string, plan:object, token:string, card:object}>}
   */
  async send(body) {
    const res = await fetch('/api/agent', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    });
    if (!res.ok) throw new Error('HTTP ' + res.status);
    return res.json();
  },
};
