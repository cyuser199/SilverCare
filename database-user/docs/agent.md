# 用户接口与 Agent 交接

独立服务 `127.0.0.1:18089`，API 前缀 `/api/v1`。本分支未接管 `POST /api/agent`，也未替换团队现有对话入口。所有 JSON 字段用小驼峰，拒绝未知字段；写操作要求同源并带请求头 `X-SilverCare: 1`，有请求体时用 `Content-Type: application/json`。保留服务端发放的 `SCUSERSESSION`（HttpOnly、SameSite=Strict，空闲 20 分钟失效），不要拿 Agent 的 JSESSIONID 代替。仅返回脱敏电话。

| 方法与路径 | 输入 | 输出 |
|---|---|---|
| POST /session | `{"account":"u_demo_001","password":"Demo-001!"}` | 200：`name,phone,version`；旧会话作废 |
| DELETE /session | 无 | 204，销毁会话 |
| GET /me | 无 | 200，本人资料 |
| PUT /me | `{"name":"模拟甲","version":0}`，可另传完整 phone | 200，版本加一 |
| GET /family | 无 | 200，数组，每项 `id,name,relation,phone,allowed,version` |
| GET /family/{id} | 无 | 200，本人家属 |
| POST /family | `{"name":"模拟乙","relation":"女儿","phone":"13900000031"}` | 201，默认不允许通知 |
| PUT /family/{id} | `{"name":"模拟乙","relation":"儿子","version":0}`，可选 phone | 200，同时撤销原授权 |
| DELETE /family/{id}?version=0 | 版本来自最新记录 | 204，移除、清手机号、撤权 |
| PUT /family/{id}/permission | `{"allowed":true,"version":0}` | 200，新状态及版本 |
| POST /family/{id}/preview | 无 | 200，`token,recipient,message,accompany`，不写回执 |
| DELETE /preview | 无 | 204，取消本会话当前预览 |
| POST /confirm | `{"token":"本会话最近预览返回的 UUID"}` | 200，模拟完成说明；不发真实短信 |

姓名 2～20 个汉字或英文字母，号码匹配 `1[3-9][0-9]{9}`。新增家属不能带版本、归属或授权字段。更新时不换号码请省略 phone，不能回传掩码。400 检查参数，401 重新登录，403 无许可或来源被拒，404 无可见记录，409 版本冲突、重复、无有效日程或核对失效。失败时读取中文提示；响应未知时先核查，不自动重试写请求。

## 同步约定（待团队集成）

1. 对话接口每次只传 text 或 confirm。ASK 逐项追问，REVIEW 仅展示计划；修改或取消先撤掉旧确认。DONE 按 card 分项展示，不以 HTTP 200 判断成功。INVALID 重新核对，ERROR 说明并核实，CANCELLED、BOUNDARY、STOP 不继续写入。
2. Agent 的 `plan.recipient` 是女儿、儿子或无，不是权限凭证。同关系多人要由本人明确选定 ID。受信任服务端适配器从已认证会话取得 owner，调用 `FamilyAccess.mayNotify(owner,familyId)` 作预检。禁止把模型、表单或 URL 里的 owner 当作身份；不能直接用来自客户端的 userId 代办。该接口不授权写入，也不暴露电话。
3. 对话确认和本地通知确认不是同一凭据。通知预览限同一会话最新一次、5 分钟有效；发起新的预览时旧凭据立即失效，即使新预览失败也要重新核对；同一进程内，同一会话的预览、取消和确认顺序执行；确认时重新加锁核对家属版本、授权、最近有效日程和展示内容。多实例或分布式会话需要额外的共享锁或原子状态存储，当前实现不提供跨进程同步。独立页面仅演示最近一条日程。团队接入指定订单时要绑定确切预约号与已核对日程，不能直接套用“最近一条”。
4. `available(plan)` 查实际号源；共享样本里的 09:30 不是可用号源承诺。日期按北京时间，日程关联服务返回的预约号。日程与通知组维护正式冲突检查、出发建议、材料和提醒。预约扣号必须同事务。通知失败不得重建预约；`FAILED` 状态仅预留，后续重试须在原回执上更新并再次授权校验。
5. 不记录会话、确认凭据、姓名、联系方式；联调日志仅保留用例号、状态和耗时。跨模块及人工验收缺口见 `appendix-A.csv` TC-74～85。
