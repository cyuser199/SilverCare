# 银发暖诊 · 用户与数据库

本地分支 `feature/database-user`，从 `dev` 基点 `c0258e5` 开发。独立 Spring Boot 模块，用于演示个人中心、家属管理、逐人通知授权和核对后模拟通知；不连接真实医院，不发短信。只使用虚构资料。

## 启动与演示

从 IDEA 打开本目录的 `pom.xml`，选择 JDK 17，运行 `UserApplication`（VM 选项 `-Duser.timezone=Asia/Shanghai`），或在本目录执行：

```sh
mvn clean package
java -Duser.timezone=Asia/Shanghai -jar target/database-user-0.1.0.jar
```

PowerShell 下可写成 `java "-Duser.timezone=Asia/Shanghai" -jar target/database-user-0.1.0.jar`。浏览器访问 <http://127.0.0.1:18089/>。仅监听回环地址；同一端口不要重复启动。运行时已内置模拟数据，无须安装 MySQL 或填写密钥。H2 内存库重启即重置，跨天演示请重启生成相对日期。

| 虚构账号 | 演示口令 | 复现路径 |
|---|---|---|
| u_demo_001 | Demo-001! | 查看两位家属 → 核对女儿通知 → 取消；给儿子授权再撤销；编辑后旧授权失效 |
| u_demo_002 | Demo-002! | 只看到本户女儿；不能读取、修改、授权、移除、预览 001 的家属 |
| u_demo_003 | Demo-003! | 空列表 → 添加家属 → 输入短号码看提示 → 保存 → 移除 |
| u_demo_004 | Demo-004! | 停用样本，登录失败 |

## 文件索引

- [报告（Word）](docs/银发暖诊-需求规格与数据库设计.docx)：第一章需求与用例、第二章 E-R 和字典、附录 A 汇总与截图。
- [需求与验收标准](docs/requirements.csv) · [用例规约](docs/use-cases.csv) · [用例图](docs/figures/use-cases.png) · [E-R 图](docs/figures/er.png) · [本地字段字典](docs/data-dictionary.csv)。
- [建表](src/main/resources/schema.sql) → [初始化](src/main/resources/data.sql)：只对独立空库执行。使用 H2 MySQL 兼容模式，非生产 MySQL 迁移脚本。按启动日生成样本，不将日期存成文案。
- [共享样本索引](fixtures/scenarios.json) 给出账号、家属、日程、材料和预览预期。`MOCK-APT-*` 为本地模拟关联，不代表预约组库存，不向其他模块写表。
- [接口及联调说明](docs/agent.md) · [附录 A 逐条追踪](docs/appendix-A.csv) · [测试证据](docs/evidence/README.md)。CSV 为带 BOM 的 UTF-8，编号按文本导入。

## 测试与边界

运行 `mvn test`（原 TC-51～65 及新增回归测试，测试事务回滚）。界面验收在本服务已启动、数据为初始状态时运行 `node scripts/check-browser.cjs`，需 Node.js、可解析的 `playwright` 和专用 Edge/Chrome 仅本机调试端口 `127.0.0.1:9222`。脚本创建临时浏览上下文，测试使用虚构账号，更新 `docs/evidence/` 里的画面与浏览器日志。脚本会在 003 添加后移除一条虚构记录，重新启动可重置数据库。不要用个人浏览器资料或将调试端口暴露到局域网。图稿可在装有微软雅黑及 Pillow 的 Windows 上运行 `python scripts/figures.py` 重绘。

2026-12-31 优化后端回归：18 项测试通过，详见 [本次回归记录](docs/evidence/optimization-2026-12-31.md)。原交付的 15 项后端、8 项浏览器测试记录保留为历史证据。2027-01-02 并发优化后 20 项后端测试通过，详见 [并发回归记录](docs/evidence/concurrency-2027-01-02.md)；未重跑浏览器验收。用户分支没有合并预约组代码。TC-01～50 是 `11652a5` 的原记录，不是本分支复跑；TC-74～85 为待联调或待验收。参见附录 A，日期、实际结果与证据以对应记录为准。CSS 放大不是浏览器菜单缩放实测。未接入统一 Agent、外部提醒或真实通知；模拟账号、内存库和当前会话方案只用于本地课程演示。
