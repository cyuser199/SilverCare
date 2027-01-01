# 系统级自动化测试执行记录（脚本生成）

- 执行时间：2027-01-01 17:57:14
- 执行脚本：`tests/system/silvercare_system_test.py`
- 用例总数 33，通过 33，失败 0，通过率 100.0%

| 类型 | 用例数 | 通过 |
| --- | --- | --- |
| 异常 | 12 | 12 |
| 性能 | 2 | 2 |
| 权限 | 6 | 6 |
| 正常 | 8 | 8 |
| 确认机制 | 5 | 5 |

## 逐条结果

| 用例编号 | 需求/评分项 | 类型 | 用例名称 | 预期结果 | 实际结果 | 结论 | 证据定位 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| TC-101 | FR-01 对话办理（正常） | 正常 | 一句话完成信息收集并生成待确认计划 | 200；state=REVIEW，plan 含医院/科室/日期/陪同/提醒/通知对象，token 非空 | 200；state=REVIEW，plan={"hospital": "市一医院", "department": "眼科", "date": "2027-01-02", "flexible": true, "accompany": true, "remind": true, "recipient": "女儿"}，token=有 | 通过 | results/run.log#L2 |
| TC-102 | NFR 关键操作确认机制 | 确认机制 | 未确认时不得产生任何办理结果 | 200；返回空数组（未确认不写入） | 200；[] | 通过 | results/run.log#L5 |
| TC-103 | NFR 关键操作确认机制（异常） | 异常 | 伪造确认令牌被拒绝 | 200；state=INVALID，不产生办理结果 | 200；state=INVALID，message=确认已失效，请重新查看计划。 | 通过 | results/run.log#L8 |
| TC-104 | NFR 关键操作确认机制 | 确认机制 | 修改计划后原确认令牌失效 | 先返回 EDIT；随后返回 INVALID，旧令牌不可复用 | 修改后 state=EDIT；旧 token 确认 state=INVALID | 通过 | results/run.log#L13 |
| TC-105 | FR-03 确认办理（正常） | 正常 | 确认后办理完成并写入当前会话日程 | 200；state=DONE 且返回复诊事项卡；日程新增 1 条 | 200；state=DONE，card.plan={"hospital": "市一医院", "department": "眼科", "date": "2027-01-02", "flexible": true, "accompany": true, "remind": true, "recipient": "女儿"}，日程 1 条 | 通过 | results/run.log#L20 |
| TC-106 | NFR 重复提交幂等（正常） | 确认机制 | 同一令牌确认两次只产生一次办理结果 | 200；仍返回 DONE 与同一张事项卡；日程条数不变（1 条） | 200；state=DONE，日程 1 条 | 通过 | results/run.log#L25 |
| TC-107 | FR-08 紧急求助（异常） | 异常 | 出现紧急症状时暂停普通预约并提示求助 | 200；state=STOP，提示立即联系急救，不返回计划与令牌 | 200；state=STOP，message=请立即联系当地急救服务或寻求身边人员帮助。普通预约已暂停。 | 通过 | results/run.log#L28 |
| TC-108 | FR-09 服务边界（异常） | 异常 | 诊断用药类问题不进入预约流程 | 200；state=BOUNDARY，引导咨询医生 | 200；state=BOUNDARY，message=我只协助办理复诊事项。诊断、用药和检查结果请咨询医生。 | 通过 | results/run.log#L31 |
| TC-109 | FR-02 日期校验（异常） | 异常 | 过去日期不予受理并要求重新选择 | 200；state=ASK，提示请选择明天或之后的日期 | 200；state=ASK，message=请选择明天或之后的日期。哪天去复诊？请说下周几，或输入年-月-日，例如 2027-01-05。 | 通过 | results/run.log#L34 |
| TC-132 | FR-03 无号源处理（异常） | 异常 | 当天无号源时说明原因并推荐可改选日期 | 200；state=ASK，提示「当天没有号源」并给出可改选日期，不生成令牌 | 200；state=ASK，message=当天没有号源。可改选 2027-01-04。哪天去复诊？请说下周几，或输入年-月-日，例如 2027-01-05。 | 通过 | results/run.log#L37 |
| TC-133 | FR-11 日程冲突处理（异常） | 异常 | 当天已有日程时提示冲突并推荐可改选日期 | 200；state=ASK，提示「当天已有日程冲突」并给出可改选日期，不生成令牌 | 200；state=ASK，message=当天已有日程冲突。可改选 2027-01-07。哪天去复诊？请说下周几，或输入年-月-日，例如 2027-01-05。 | 通过 | results/run.log#L40 |
| TC-110 | NFR 访问权限-会话隔离 | 权限 | 他人会话无法使用本会话的确认令牌 | B 的确认返回 INVALID；B 的日程为空，看不到 A 的办理结果 | B 确认 state=INVALID；B 日程 [] | 通过 | results/run.log#L45 |
| TC-111 | NFR 响应时间 | 性能 | 对话接口 12 次采样响应时间达标 | P95 < 800ms 且最大 < 1500ms | 平均 2.5ms，P95 3.2ms，最大 3.6ms | 通过 | results/run.log#L70 |
| TC-112 | FR-01 号源查询（正常） | 正常 | 按医院、科室、日期查询可预约时段 | 200；返回 3 家医院；眼科当日至少 1 个可约时段 | 200；医院 3 家；眼科时段 2 个 | 通过 | results/run.log#L75 |
| TC-113 | FR-02 预约办理（正常） | 正常 | 预约成功并同步扣减号源余量 | 201；返回预约单号，号源余量减 1 | 201；预约单 APT-20270101-0001，余量 4→3 | 通过 | results/run.log#L82 |
| TC-114 | FR-03 重复预约拦截（异常） | 异常 | 同一就诊人同日同科室重复预约被拒绝 | 409；code=DUPLICATE_APPOINTMENT，返回已有预约单 | 409；code=DUPLICATE_APPOINTMENT，message=就诊人 测试老人 于 2027-01-02 在眼科已有有效预约（预约单 APT-20270101-0001，08:30-09:30 林晓梅 主任医师），请勿重复提交；如需调整时间请使用改期 | 通过 | results/run.log#L85 |
| TC-115 | FR-03 日期窗口校验（异常） | 异常 | 超出 14 天窗口的日期被拒绝 | 400；code=DATE_OUT_OF_RANGE，并给出可预约范围 | 400；code=DATE_OUT_OF_RANGE，message=仅支持查询今天起 14 天内的号源（最晚 2027-01-14） | 通过 | results/run.log#L88 |
| TC-116 | FR-03 字段校验（异常） | 异常 | 手机号格式非法时拒绝并提示字段 | 400；code=VALIDATION_ERROR，指出 phone 字段 | 400；code=VALIDATION_ERROR，data={"errors": ["phone：手机号需为 11 位中国大陆手机号"]} | 通过 | results/run.log#L91 |
| TC-117 | FR-02 取消与号源恢复（正常） | 正常 | 取消预约后号源余量恢复并可再次预约 | 200；状态 CANCELLED，号源余量加 1 | 200；余量 3→4 | 通过 | results/run.log#L98 |
| TC-118 | NFR 响应时间 | 性能 | 号源查询接口 15 次采样响应时间达标 | P95 < 500ms 且最大 < 1000ms | 平均 3.9ms，P95 4.9ms，最大 5.0ms | 通过 | results/run.log#L129 |
| TC-119 | FR-08 账号登录（正常） | 正常 | 登录成功并读取本户家属（手机号脱敏） | 200；姓名=王秀兰；家属 2 位，联系方式均脱敏 | 200；姓名=王秀兰，家属 2 位，phone=['139****0011', '139****0012'] | 通过 | results/run.log#L134 |
| TC-120 | FR-08 登录鉴权（异常） | 异常 | 错误口令登录失败且不下发会话 | 401；不返回用户资料、不下发可用会话 | 401；body={"message": "账号或密码不正确，请核对后重试。"}，会话 cookie=None | 通过 | results/run.log#L137 |
| TC-121 | NFR 访问权限-写操作防护 | 权限 | 缺少防护头的写请求被拒绝 | 403；拒绝执行并提示来源不受信任 | 403；body={"timestamp": "2027-01-01T09:57:13.482+00:00", "status": 403, "error": "Forbidden", "path": "/api/v1/session"} | 通过 | results/run.log#L140 |
| TC-122 | FR-08 访问权限-越权防护 | 权限 | B 户无法读取 A 户的家属资料 | 404；响应不包含 A 户家属姓名与联系方式 | 404；body={"message": "该家属不存在或不可访问，请刷新列表。"} | 通过 | results/run.log#L145 |
| TC-123 | NFR 访问权限-未登录 | 权限 | 未登录不得读取家属列表 | 401；提示请先登录 | 401；body={"message": "请先登录模拟账号。"} | 通过 | results/run.log#L148 |
| TC-124 | FR-08 账号状态（异常） | 异常 | 停用账号登录被拒绝 | 401/403；提示账号不可用 | 401；body={"message": "账号或密码不正确，请核对后重试。"} | 通过 | results/run.log#L151 |
| TC-125 | FR-11 协同预览（正常） | 正常 | 已授权家属可生成出发时间、材料与通知预览 | 200；state=REVIEW，返回出发时间、材料清单、脱敏家属信息与一次性令牌 | 200；state=REVIEW，出发=2027-01-02T13:30:00，家属=王晓晴/139****0011 | 通过 | results/run.log#L154 |
| TC-126 | FR-11 确认办理（正常） | 正常 | 确认后写入 1 条日程、创建 2 条提醒并通知已授权家属 | 200；state=DONE，提醒=CREATED 且为「出发提醒」「复诊提醒」2 条，通知=SENT，当日日程数 +1 | 200；state=DONE，提醒=CREATED/2 条 ['出发提醒', '复诊提醒']，通知=SENT，日程 1→2 | 通过 | results/run.log#L161 |
| TC-127 | NFR 重复确认幂等 | 确认机制 | 同一令牌重复确认返回原卡片，日程与提醒不重复写入 | 200；state=DONE，返回与原确认完全相同的 card（含 2 条提醒），当日日程数不变 | 200；state=DONE，卡片一致=True，提醒 2 条，日程 2→2 | 通过 | results/run.log#L166 |
| TC-128 | FR-11 冲突检测（异常） | 异常 | 与既有日程冲突时不生成确认令牌 | 200；state=CONFLICT，返回冲突事件与备选时间，token 为空 | 200；state=CONFLICT，冲突 1 条，token=无 | 通过 | results/run.log#L169 |
| TC-129 | FR-08 家属通知授权（异常） | 权限 | 未授权家属不能作为通知对象 | 200；state=ERROR，提示无法核实通知授权，不生成令牌 | 200；state=ERROR，message=无法核实所选家属的通知授权，请重新选择家属或选择不通知。 | 通过 | results/run.log#L172 |
| TC-130 | NFR 访问权限-会话校验 | 权限 | 无用户会话时无法核实授权 | 200；state=ERROR，不生成确认令牌 | 200；state=ERROR，message=无法核实所选家属的通知授权，请重新选择家属或选择不通知。 | 通过 | results/run.log#L175 |
| TC-131 | NFR 关键操作确认机制 | 确认机制 | 协同办理必须携带有效令牌 | 200；state=INVALID，不写入日程、不发送通知 | 200；state=INVALID，message=确认已失效，请重新核对计划。 | 通过 | results/run.log#L178 |
