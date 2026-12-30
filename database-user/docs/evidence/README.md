# 验收证据 · 2026-12-30

- `backend.txt`：Surefire 结果摘录，仅保留测试方法、状态与耗时。原始 XML 在执行 `mvn test` 后生成于 `target/surefire-reports/`，不随库提交。
- `browser.txt`：Edge 经回环 CDP 连接的验收日志，时间戳为 UTC。TC-66：family-320/390/640/1280.png；TC-67：validation.png；TC-68：preview.png；TC-69：empty.png；TC-72：network-error.png；TC-73：zoom-200.png。截图是完整页面，实际像素宽可能扣除滚动条。
- TC-70、71 用请求结果而非视觉截图作证。浏览器菜单缩放和读屏验收另列 TC-84。
- `../appendix-A.csv` 的 TC-01～50 引自团队预约分支 11652a5，仅转录结果，敏感字段已删减。可在仓库根目录用 `git show 11652a5:appointment/docs/test_results.csv` 核对对应行、原执行人及日志。
