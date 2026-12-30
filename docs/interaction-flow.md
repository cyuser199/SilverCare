# 银发暖诊 · 交互流程图

> 成员四（feature/frontend）。图可贴到 PR 说明，或导出为图片放附录。

## 1. 主流程（对话 → 计划确认 → 办理结果）

```mermaid
flowchart TD
    A[首页] --> B[开始复诊]
    B --> C{输入/语音 需求}
    C -->|发送 text| D[POST /api/agent]
    D --> E{返回 state}

    E -->|ASK| F[展示问题 + 输入区]
    F --> C

    E -->|REVIEW| G[展示计划确认卡<br/>医院/科室/日期/陪同/提醒/通知对象]
    G --> H{用户操作}
    H -->|确认并模拟办理| I[POST confirm:token]
    I --> D
    H -->|修改计划| C
    H -->|取消办理| J[POST text:取消]

    E -->|DONE| K[展示复诊事项卡<br/>预约时间/科室/材料/出发时间/通知状态]
    K --> L[查看日程 / 重新开始]

    J -->|CANCELLED| M[已取消 + 重新开始]
    M --> B
```

## 2. 异常状态分支

```mermaid
flowchart TD
    X[任意输入] --> S{服务端判定}
    S -->|紧急词:胸痛/呼吸困难/晕倒…| STOP[红色求助 + 重新开始]
    S -->|诊断/用药等| BOUNDARY[引导咨询医生 + 重新开始]
    S -->|确认令牌失效| INVALID[确认失效 + 重新开始]
    S -->|工具不可用| ERROR[说明原因 + 重试/重新查看]
    STOP --> R[重新开始]
    BOUNDARY --> R
    INVALID --> R
    ERROR --> R
    R --> HOME[首页重新开始]
```

## 3. 计划修改与冲突分支

```mermaid
flowchart LR
    REV[REVIEW 计划卡] -->|修改计划| TXT[输入改期/换院]
    TXT --> D[POST text]
    D --> CHK{有无冲突/号源}
    CHK -->|周三冲突/周日无号| ASK2[提示原因 + 重新选日期]
    ASK2 --> TXT
    CHK -->|可约| REV2[返回新的 REVIEW]
    REV2 --> CONFIRM[确认并模拟办理]
```
