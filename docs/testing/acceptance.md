# 银发暖诊增量验收

本地自动化复测，2027-01-01，Windows / JDK 17 / Maven 3.9 / Chrome。基线 dev 845ad0b 加六份未提交源码。联调使用独立临时端口 18587 至 18590，虚构数据。下表是本机结果，成员提交时另附自己的复测记录。

| 用例 | 输入与检查 | 结果与证据 |
|---|---|---|
| TC-89、90 | 读取次日两次，总余量 8，10 点满号。第 3 天总余量为 0，返回备选 | 通过，SlotQueryApiTest |
| TC-91 | 抢号、重复确认、并发改期 | 通过，ConcurrencyTest 单轮。历史偶发问题仍需持续回归 |
| TC-92、93 | 预览后比较 08:30 和 14:00，检查原令牌仍有效 | 通过，CoordinationTest 返回冲突、可行，13:15 出发 |
| TC-94 | 确认时模拟授权服务不可用，恢复后已撤权 | 通过，UNVERIFIED 转 BLOCKED，提醒不增加 |
| TC-95～97 | 首页直接输入，改口后旧确认失效，办后追问 | 320、390、1280 像素通过，未覆盖系统 200% 缩放及真实语音 |
| TC-98～100 | 保存、登录、切换账号、旧版写入、清除 | UserApiTest 和偏好浏览器脚本通过。清除不改变家属授权 |
| TC-101 | 保留提醒，不通知，重放确认，继续询问出发 | 总余量 8 到 7，新增一单、一条日程。两条提醒与未请求通知由 CoordinationTest 同场景断言，未直接读取联调内部队列 |
| TC-102 | 撤权、失败后只重试通知、冲突回滚 | check-integrated.cjs 通过。未单独注入确认网络超时 |
| TC-103 | 老地方无记录、模糊的第二个、用药问题、紧急描述 | 通过，分别 ASK、EDIT、BOUNDARY、STOP，旧确认无效 |

## 操作步骤

首屏直接输入“明天去市一医院心内科，尽量早些。只看明天，我从市中心坐公交。提醒我，告诉女儿，不用她陪。”并发送。出现下午建议时说“下午行，别告诉她了，提醒留着”。确认前查清提醒及家属状态。确认后问“我几点走？”查看事项卡。管理偏好请在家属管理页进入用户服务，使用同一虚构演示账号。

## 复跑

在六份代码已经合并的独立副本中，使用 JDK 17、Maven 3.9、Node.js 18 以上、Chrome 和可解析的 playwright-core。服务启动后保持在后台。测试会修改模拟数据，停止整套服务会重置该测试环境。端口被占用时不要停止别人的服务。

```powershell
$env:SC_PORT='18587'
.\scripts\start-integrated.ps1 -BasePort 18587
node scripts/testing/check-preferences.cjs
node scripts/testing/check-dialogue.cjs
.\scripts\start-integrated.ps1 -BasePort 18587 -Stop
.\scripts\start-integrated.ps1 -BasePort 18587 -SkipBuild
node scripts/check-integrated.cjs
.\scripts\start-integrated.ps1 -BasePort 18587 -Stop
```

Maven 报告在各模块 target/surefire-reports 下。设置 SC_OUT 指向已有的截图目录可保存界面证据。测试失败时先记录输出和当天的 seedDay，再重置模拟数据。复测记录填写执行人、日期、分支、提交号、输入、预期、实际结果和证据路径。

## 需求分流回归

在一套没有预约记录的独立演示服务运行 `node scripts/testing/check-intake.cjs`。环境变量 SC_PORT 要指向这套服务的起始端口，默认 18687。此脚本创建一条模拟预约。跑下一套用例前，先停止并重启该测试实例。

1. 首页问候与新对话提供五个入口，不主动询问医院。询问材料或日程不创建草稿。
2. 从市中心乘公交到市一医院，14:00 就诊，预计 13:15 出发。改打车为 13:25。查看家属和估算出行前后，预约单、号源余额、日程数一致。
3. 预约后邀请女儿。取消使旧通知凭据失效。重新确认只模拟发送通知，重复操作不会新建预约。用户仍需自行核实真实安排。

## 本人复测记录

| 项 | 内容 |
|---|---|
| 执行人 | 杜心语（成员六，学号 2405110111，GitHub `syfs3414`） |
| 复测日期 | 2027-01-01 |
| 分支 / 基线 | `feature/testing-dialogue` ← `dev@845ad0b` |
| 提交号 | 本 PR head（见 PR 页 Commits） |
| 环境 | Linux 容器 / JDK 17 / Maven 3.9 / Node.js v24.1.0 / Chrome for Testing 160；四服务 18087～18090 |
| 数据 | 全部为虚构演示数据，未使用真实账号与真实预约 |

### 一、静态检查（已执行）

| 检查项 | 输入 | 预期 | 实际结果 | 结论 | 证据 |
|---|---|---|---|---|---|
| 补丁套用 | `git apply --check changes.patch`（`dev@845ad0b` 干净副本） | 无冲突 | 退出码 0，未改动其他文件 | 通过 | 终端输出（本目录 changes.patch） |
| check-dialogue.cjs 语法 | `node --check scripts/testing/check-dialogue.cjs` | 无语法错误 | 退出码 0 | 通过 | 终端输出 |
| check-intake.cjs 语法 | `node --check scripts/testing/check-intake.cjs` | 无语法错误 | 退出码 0 | 通过 | 终端输出 |
| check-preferences.cjs 语法 | `node --check scripts/testing/check-preferences.cjs` | 无语法错误 | 退出码 0 | 通过 | 终端输出 |
| 文件范围 | `git status --short` | 仅本包 4 个文件 | 仅 `docs/testing/`、`scripts/testing/` | 通过 | 终端输出 |

### 二、增量验收用例 TC-89～TC-103（本环境阻塞，记为未测）

| 用例 | 输入与检查 | 预期结果 | 实际结果 | 结论 | 证据 |
|---|---|---|---|---|---|
| TC-89、TC-90 | 按本文件「复跑」段：`SC_PORT=18587` 起四服务后执行 `node scripts/testing/check-dialogue.cjs` | 次日两次总余量 8、10 点满号、第 3 天为 0 并给备选 | **未执行**：脚本首行 `assert((await fetch(agent+"/mode")).json().integrated)` 需要 integrated 联调模式，实际 `GET /api/agent/mode` 返回 404 | 未测（阻塞） | `{"status":404,"error":"Not Found","path":"/api/agent/mode"}` |
| TC-91 | 同上（抢号、重复确认、并发改期） | ConcurrencyTest 通过 | 未执行，原因同上 | 未测（阻塞） | 同上 |
| TC-92、TC-93 | 同上（预览后比较 08:30 与 14:00，检查原令牌仍有效） | 返回冲突、可行、13:15 出发 | 未执行，原因同上 | 未测（阻塞） | 同上 |
| TC-94 | 同上（确认时模拟授权服务不可用，恢复后已撤权） | UNVERIFIED 转 BLOCKED，提醒不增加 | 未执行，原因同上 | 未测（阻塞） | 同上 |
| TC-95～TC-97 | `check-dialogue.cjs` 中的 320/390/1280 三段 | 三档像素通过 | 未执行，原因同上 | 未测（阻塞） | 同上 |
| TC-98～TC-100 | `node scripts/testing/check-preferences.cjs` | 保存、登录、切换账号、旧版写入、清除均通过 | 未执行：脚本要求 `playwright-core` 且首行断言 `assert.deepEqual(await context(),{})`，本环境未提供该依赖与 integrated 服务 | 未测（阻塞） | 见下方「阻塞原因」 |
| TC-101 | `check-dialogue.cjs` 尾段（保留提醒、不通知、重放确认、继续询问出发） | 余量 8→7，新增一单一条日程 | 未执行，原因同上 | 未测（阻塞） | 同上 |
| TC-102 | `node scripts/check-integrated.cjs` | 撤权、失败后只重试通知、冲突回滚通过 | 未执行：`scripts/check-integrated.cjs` 不在 `dev@845ad0b`（该基线仅有 `scripts/check-agent-flow.cjs`） | 未测（阻塞） | `ls scripts/` 输出 |
| TC-103 | `node scripts/testing/check-intake.cjs`（`SC_PORT=18687` 独立空服务） | 分别 ASK、EDIT、BOUNDARY、STOP，旧确认无效 | 未执行，原因同上 | 未测（阻塞） | 同上 |

### 三、可执行的回归部分（已执行）

| 检查项 | 输入 | 预期 | 实际结果 | 结论 | 证据 |
|---|---|---|---|---|---|
| 模块自动化回归 | 各模块 `mvn test`（智能体 12 / 预约 50 / 协同 11 / 用户 18） | 全部通过 | 91/91 通过 | 通过 | 各模块 `target/surefire-reports/` |
| 四服务可启动 | 18087/18088/18089/18090 依次启动 | 四个端口均可访问 | 18087、18089 返回 200；18088、18090 根路径 404（业务端点在 `/api/...` 下，属正常） | 通过 | `/tmp/svc/*.log` |

### 四、阻塞原因（三条，均为环境/基线差异，非本包脚本缺陷）

1. **缺少 integrated 联调模式**：`dev@845ad0b` 中不存在 `/api/agent/mode`（实测 404），脚本首行断言即失败。该模式随「六份未提交源码」提供，未进入 `dev`。
2. **端口未参数化**：`dev` 各模块端口写死为 18087～18090（`application.properties` / `application.yml`），无法按包要求用 `SC_PORT=18587` 起同一套服务。
3. **依赖与启动脚本缺失**：包内未附 `playwright-core`；`scripts/start-integrated.ps1` 为 Windows PowerShell 脚本，`dev@845ad0b` 中不存在。

### 五、未测项清单（需在六份源码合并后补测）

1. TC-89～TC-103 全部浏览器链路用例（依赖 integrated 模式与 18587 起的四服务）。
2. 系统 200% 缩放表现；真实语音输入（本环境无麦克风）。
3. 确认环节网络超时注入；联调内部队列（提醒/通知）的直接读取。
4. TC-91 并发用例的长时回归（原记录即标注「历史偶发问题仍需持续回归」）。

### 六、待办

1. 待六份源码合入 `dev`（integrated 模式与端口参数化可用）后，按本文件「复跑」段完整执行 TC-89～TC-103，回填第二节的实际结果与证据路径。
2. 补齐 `scripts/check-integrated.cjs` 与 `scripts/start-integrated.ps1` 后执行 TC-102。
3. 将 320/390/1280 三档界面证据按 `SC_OUT` 归档到 `docs/testing/screenshots/`。
