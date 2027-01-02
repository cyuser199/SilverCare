// ============================================================================
// 银发暖诊 · 语音输入（演示环境）
// 优先使用浏览器语音识别，不支持时提供“模拟语音”示例语句。
// ============================================================================

const Voice = (() => {
  const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
  const supported = !!SR;

  // 演示用示例语句（模拟语音输入）
  const samples = [
    '下周二去市一医院心内科复诊',
    '改到下周三',
    '取消',
  ];
  let idx = 0;

  /**
   * 开始语音输入。
   * @param {(text:string)=>void} onResult 识别结果回调
   */
  function start(onResult,onError) {
    if (!supported) {
      // 无语音识别能力时，模拟语音：填入一条示例语句
      onResult(samples[idx % samples.length]);
      idx += 1;
      return;
    }
    const rec = new SR();
    rec.lang = 'zh-CN';
    rec.interimResults = false;
    rec.maxAlternatives = 1;
    rec.onresult = (e) => onResult(e.results[0][0].transcript);
    rec.onerror = onError;
    try {rec.start()} catch {onError()}
  }

  return { supported, start };
})();
