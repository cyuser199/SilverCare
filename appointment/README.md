# 预约模块（appointment）

银发暖诊“医院与预约管理”模块：维护模拟医院、科室与号源数据，提供号源查询、预约、改期、取消与面向智能体的工具接口。负责人：吴宇森（软工 2401 班，2405110288），开发分支 `feature/appointment`。

- 技术栈：JDK 17 · Maven 3.9 · Spring Boot 3.5.16（`spring-boot-starter-web` / `jdbc` / `validation`）· H2 内存库（`MODE=MySQL`）· JUnit 5 + MockMvc
- 默认端口：`18088`（仅监听 `127.0.0.1`）

## 快速开始

```bash
cd appointment

# 1. 运行全部测试（50 条用例：接口/集成测试，含并发与幂等用例）
mvn -B test
# 无外网时加 -o 离线构建；需要镜像时加 -s /path/to/settings.xml（使用阿里云 Maven 镜像）

# 2. 构建可执行 jar 并启动（真实进程）
mvn -B clean package -DskipTests
java -Dfile.encoding=UTF-8 -jar target/appointment-0.1.0.jar
# 启动后访问：http://127.0.0.1:18088/api/v1/health

# 3. 另开终端：真实进程接口联调演示（自动重置模拟数据、重写 docs/接口联调演示记录.md）
python scripts/api_demo.py --out docs/接口联调演示记录.md --server-log server.log

# 4. 由 surefire 报告重新生成测试执行记录与 CSV
python scripts/build_test_record.py --mvn-log mvn-test.log

# 5. 重绘第二章流程图（需要 Pillow 与微软雅黑字体，Windows 字体路径见脚本）
python scripts/diagrams/render_flowcharts.py
```

> 说明：`mvn` 与 `java` 需为 JDK 17+（本机使用 JDK 21 运行 jar）。`scripts/*.py` 仅依赖 Python 3 标准库与 Pillow（绘图用）。

## 接口速查

统一响应：`{"success": boolean, "code": string, "message": string, "data": object}`；日期 `YYYY-MM-DD`，时刻 `HH:mm`。完整参数、示例与错误码见 [`docs/第二章_预约模块设计与接口说明.md`](docs/第二章_预约模块设计与接口说明.md)。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/v1/hospitals?includeDepartments=` | 医院列表（可含科室） |
| GET | `/api/v1/hospitals/{hospitalId}/departments` | 医院科室列表（含最近可约日期） |
| GET | `/api/v1/slots?hospitalId=&departmentId=&date=&period=&onlyAvailable=` | 按医院/科室/日期查询号源；无号时返回 `alternatives` |
| GET | `/api/v1/slots/{slotId}` | 单个号源详情（实时余量） |
| POST | `/api/v1/appointments` | 提交预约（`confirmId` 幂等：首次 201，回放 200 且 `replayed=true`） |
| GET | `/api/v1/appointments?userId=&status=` | 预约单列表（含操作轨迹 `history`） |
| GET | `/api/v1/appointments/{appointmentNo}` | 预约单详情 |
| POST | `/api/v1/appointments/{appointmentNo}/reschedule` | 改期（同一医院同一科室） |
| POST | `/api/v1/appointments/{appointmentNo}/cancel` | 取消并释放号源 |
| GET | `/api/v1/agent/tools` | 智能体工具清单（OpenAI function calling，8 个工具） |
| POST | `/api/v1/agent/invoke` | 按工具名调用：`available` `book` `reschedule` `cancel` `querySlots` `listHospitals` `listDepartments` `getAppointment` |
| GET | `/api/v1/health` | 健康检查与数据概况 |
| POST | `/api/v1/admin/reset` | 重置模拟数据（可指定基准日 `{"date":"2026-12-29"}`） |

### 示例

```bash
curl http://127.0.0.1:18088/api/v1/slots?hospitalId=H001&departmentId=D001&date=2026-12-30

curl -X POST http://127.0.0.1:18088/api/v1/appointments \
  -H "Content-Type: application/json" \
  -d '{"userId":"u_demo_001","patientName":"王秀兰","phone":"13800000001","hospitalId":"H001","departmentId":"D004","slotId":"D004-20261231-02","confirmId":"CONF-DEMO-0001"}'

curl -X POST http://127.0.0.1:18088/api/v1/agent/invoke \
  -H "Content-Type: application/json" \
  -d '{"tool":"available","arguments":{"plan":{"hospital":"市一医院","department":"眼科","date":"2026-12-31"}}}'
```

## 模拟数据

- `src/main/resources/seed/mock-data.json`：3 家医院（H001 市第一人民医院、H002 市中医院、H003 市第二人民医院）、7 个科室（D001~D007）、51 条号源模板（`dayOffset` 相对基准日）。
- 启动时 `DataInitializer` 若发现库为空则按业务钟当天物化号源并写入 `slot`（号源编号 `{科室编号}-{yyyyMMdd}-{序号:02d}`）。
- 号源模板偏移 `d+1`~`d+7`，窗口为今天起 14 天；`POST /api/v1/admin/reset` 可固定基准日，使联调与测试可重复。
- 医院/科室支持口语别名解析（如“市一医院 / 眼科”“市中医院 / 针灸”）。

## 目录结构

```
appointment/
├── pom.xml
├── src/main/java/com/silvercare/appointment/
│   ├── AppointmentApplication.java
│   ├── common/        ApiResponse、BusinessException、ErrorCode、GlobalExceptionHandler
│   ├── config/        ClockConfig（Asia/Shanghai）
│   ├── controller/    Agent / Appointment / Slot / Hospital / Admin 控制器
│   ├── dto/           请求与视图 record（BookResult、AvailableView、AlternativesView…）
│   ├── model/         Hospital、Department、Slot、Appointment、AppointmentEvent、枚举
│   ├── repository/    JdbcTemplate 仓储（SlotRepository.tryReserve 条件扣减）
│   └── service/       AppointmentService、SlotQueryService、AgentToolService、MockDataService…
├── src/main/resources/
│   ├── application.yml  schema.sql  agent-tools.json  seed/mock-data.json
├── src/test/java/.../api/   5 个测试类（50 条用例）
├── scripts/           test_case_catalog.json、build_test_record.py、api_demo.py、diagrams/
└── docs/              第二章设计文档、测试用例执行记录、接口联调演示记录、图表与日志
```

## 文档与交付物

| 文档 | 说明 |
| --- | --- |
| [`docs/第二章_预约模块设计与接口说明.md`](docs/第二章_预约模块设计与接口说明.md) | 模块设计、数据模型、流程图、接口说明、错误码、协作接口与测试结果 |
| [`docs/测试用例执行记录.md`](docs/测试用例执行记录.md) | 50 条正常/异常/并发用例的输入、预期、实际、结论、执行人与日志位置 |
| [`docs/test_results.csv`](docs/test_results.csv) | 测试结果明细（UTF-8-BOM） |
| [`docs/接口联调演示记录.md`](docs/接口联调演示记录.md) | 真实 jar 进程的 32 个联调场景记录（请求/响应/断言/日志脱敏核验） |
| `docs/images/fig-2-1-booking-flow.png` 等 | 图 2-1 预约主流程、图 2-2 状态机与号源流转、图 2-3 分层架构 |
| `docs/logs/` | surefire 测试报告副本、Maven 测试汇总、联调服务端日志 |

## 设计要点

- **事务与一致性**：预约、改期、取消都在 `TransactionTemplate` 单事务内完成，号源扣减/释放与预约单、事件轨迹同提交，任一步失败整体回滚。
- **并发防超卖**：`UPDATE slot SET booked = booked + 1 WHERE id = ? AND status = 'OPEN' AND booked < capacity`（条件更新 + 行锁），表级 `CHECK (booked >= 0 AND booked <= capacity)` 兜底；20 线程抢最后 1 个号源仅 1 人成功。
- **幂等去重**：`confirm_id` 唯一约束 + 事务前后查重回放，同一确认编号重复/并发提交只办理一次，回放返回 `replayed=true`，号源不二次扣减。
- **重复预约拦截**：同一就诊人 + 同一医院 + 同一科室 + 同一日期仅允许 1 个 `CONFIRMED` 预约；有效预约上限 5 个。
- **状态迁移幂等**：取消、改期以 `WHERE status='CONFIRMED' AND slot_id=?` 条件更新预约单（CAS），只有迁移成功的事务才释放/扣减号源；并发取消或并发改期同一预约单只生效一次，失败事务整体回滚（TC-49、TC-50）。
- **无号备选**：同日其他时段 → 之后 7 天有号日期 → 窗口内兜底（`searchMode=window_fallback`），统一放在 `alternatives{sameDateSlots, otherDates, summary, searchMode}`。
- **脱敏**：接口仅输出 `phoneMasked`；日志只记录预约单号、号源编号与业务动作，不打印姓名、手机号、确认编号、会话标识。

## 已知边界

- 模块不包含登录鉴权，`userId` 由上游（联合入口 / 前端）透传；不签发令牌、不读写会话。
- `appointment.status` 已预留 `COMPLETED`（已完成）、`NO_SHOW`（已爽约），其状态登记由后续就诊流程或定时任务驱动；非 `CONFIRMED` 的预约单不可改期/取消。
- 演示使用 H2 内存库，进程重启后数据重建；接入 MySQL 时替换 `spring.datasource` 即可（`schema.sql` 为 MySQL 兼容语法）。
- `POST /api/v1/admin/reset` 仅供演示与测试，不应暴露到公网。
