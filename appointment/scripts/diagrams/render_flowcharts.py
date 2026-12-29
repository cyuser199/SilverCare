# -*- coding: utf-8 -*-
"""离线绘制第二章流程图（不依赖 graphviz / mermaid-cli，使用 Pillow + 微软雅黑）。

用法：
    python scripts/diagrams/render_flowcharts.py
输出（docs/images/）：
    fig-2-1-booking-flow.png        预约主流程（available -> book -> 改期/取消）
    fig-2-2-state-and-slot.png      预约单状态机与号源余量流转
    fig-2-3-architecture.png        预约模块分层架构
"""
import math
import os
import re

from PIL import Image, ImageDraw, ImageFont

BASE = os.path.dirname(os.path.abspath(__file__))
OUT_DIR = os.path.normpath(os.path.join(BASE, "..", "..", "docs", "images"))
os.makedirs(OUT_DIR, exist_ok=True)

FONT_REG = "C:/Windows/Fonts/msyh.ttc"
FONT_BOLD = "C:/Windows/Fonts/msyhbd.ttc"
_font_cache = {}


def F(size, bold=False):
    key = (size, bold)
    if key not in _font_cache:
        _font_cache[key] = ImageFont.truetype(FONT_BOLD if bold else FONT_REG, size)
    return _font_cache[key]


PAL = {
    "start": ("#E8F1FB", "#2F6FB2"),
    "proc": ("#F4F7FB", "#5B7FA6"),
    "dec": ("#FFF6E5", "#D08B1E"),
    "err": ("#FDECEC", "#C0392B"),
    "ok": ("#E9F7EF", "#2E8B57"),
    "note": ("#F7F9FC", "#9FB3C8"),
}
INK = "#1F2D3D"
ARROW = "#44586E"
LABEL_INK = "#8A4B08"

_TOKEN_RE = re.compile(r"[A-Za-z0-9_./<>=+\-*()'_{}|:,;]+|.")


def wrap(draw, text, fnt, max_w):
    lines = []
    for para in text.split("\n"):
        cur = ""
        for tk in _TOKEN_RE.findall(para):
            if draw.textlength(cur + tk, font=fnt) <= max_w or not cur:
                cur += tk
            else:
                lines.append(cur.rstrip())
                cur = tk if tk.strip() else ""
        lines.append(cur.rstrip())
    return lines


def text_block(draw, box, text, fnt, fill=INK, max_w=None, line_gap=5, align="center"):
    x0, y0, x1, y1 = box
    if max_w is None:
        max_w = (x1 - x0) - 26
    lines = wrap(draw, text, fnt, max_w)
    asc, desc = fnt.getmetrics()
    lh = asc + desc
    total = len(lines) * lh + (len(lines) - 1) * line_gap
    y = (y0 + y1) / 2 - total / 2
    for ln in lines:
        w = draw.textlength(ln, font=fnt)
        x = (x0 + x1) / 2 - w / 2 if align == "center" else x0 + 14
        draw.text((x, y), ln, font=fnt, fill=fill)
        y += lh + line_gap


def node(draw, cx, cy, w, h, kind="proc", text="", size=19, bold=False, radius=None):
    fill, outline = PAL[kind]
    box = (cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
    if radius is None:
        radius = 26 if kind in ("start", "ok", "err") else 14
    draw.rounded_rectangle(box, radius=radius, fill=fill, outline=outline, width=3)
    text_block(draw, box, text, F(size, bold), max_w=w - 30 if kind not in ("start", "ok", "err") else w - 56)
    return box


def diamond(draw, cx, cy, w, h, text, size=19):
    fill, outline = PAL["dec"]
    pts = [(cx, cy - h / 2), (cx + w / 2, cy), (cx, cy + h / 2), (cx - w / 2, cy)]
    draw.polygon(pts, fill=fill)
    draw.line(pts + [pts[0]], fill=outline, width=3, joint="curve")
    inner = (cx - w * 0.30, cy - h * 0.34, cx + w * 0.30, cy + h * 0.34)
    text_block(draw, inner, text, F(size), max_w=w * 0.58)
    return pts


def arrow(draw, pts, color=ARROW, width=3, label=None, lpos=None, lsize=17, head=13, bg="#FFFFFF"):
    pts = [(float(x), float(y)) for x, y in pts]
    # 线在箭头根部收一点，避免盖住箭头
    (x1, y1), (x2, y2) = pts[-2], pts[-1]
    ang = math.atan2(y2 - y1, x2 - x1)
    draw.line(pts[:-1] + [(x2 - head * 0.6 * math.cos(ang), y2 - head * 0.6 * math.sin(ang))],
              fill=color, width=width, joint="curve")
    a1 = ang + math.radians(152)
    a2 = ang - math.radians(152)
    draw.polygon([(x2, y2), (x2 + head * math.cos(a1), y2 + head * math.sin(a1)),
                  (x2 + head * math.cos(a2), y2 + head * math.sin(a2))], fill=color)
    if label:
        fnt = F(lsize)
        if lpos is None:
            mx, my = (x1 + x2) / 2, (y1 + y2) / 2
        else:
            mx, my = lpos
        w = draw.textlength(label, font=fnt)
        asc, desc = fnt.getmetrics()
        h = asc + desc
        draw.rectangle((mx - w / 2 - 5, my - h / 2 - 1, mx + w / 2 + 5, my + h / 2 + 1), fill=bg)
        draw.text((mx - w / 2, my - h / 2), label, font=fnt, fill=LABEL_INK)


def title(draw, text, sub=None, w=1640):
    draw.rectangle((0, 0, w, 74), fill="#F2F6FA")
    draw.text((32, 18), text, font=F(28, True), fill=INK)
    if sub:
        sw = draw.textlength(sub, font=F(17))
        draw.text((w - 32 - sw, 28), sub, font=F(17), fill="#5A6B7B")


# ---------------------------------------------------------------- 图 2-1
def fig_booking_flow():
    W, H = 1660, 1700
    img = Image.new("RGB", (W, H), "#FFFFFF")
    d = ImageDraw.Draw(img)
    title(d, "图 2-1  预约主流程（available → book → 改期 / 取消）", "银发暖诊 · 预约模块")

    MX, MY = 760, 0
    MW = 520
    # 主流程
    node(d, MX, 126, 590, 72, "start", "开始：智能体收到预约意图（Plan：医院/科室/日期）", 18)
    node(d, MX, 238, MW, 84, "proc",
         "调用 available(plan)\n解析医院 / 科室（编号 > 名称 > 别名）并校验日期窗口", 18)
    diamond(d, MX, 380, 520, 150, "目标日期 / 时段\n有可约号源？", 19)
    node(d, MX, 532, MW, 84, "proc",
         "返回 available=true、可约时段列表与推荐时段（recommendedSlotId）", 18)
    node(d, MX, 648, MW, 84, "proc",
         "用户确认后调用 book(plan, slotId, confirmId, 就诊人信息)", 17)
    diamond(d, MX, 782, 520, 140, "同一 confirmId\n已办理成功过？", 19)
    diamond(d, MX, 952, 560, 176,
            "事务内校验通过？\n医院/科室/号源归属与日期窗口\n号源 OPEN 且余量 > 0\n无重复预约且未超有效预约上限", 16)
    node(d, MX, 1112, MW, 92, "proc",
         "条件扣减号源：booked+1（WHERE booked < capacity）\n生成预约单号 APT-yyyyMMdd-####，写预约单与事件，提交事务", 17)
    diamond(d, MX, 1252, 480, 140, "条件扣减成功？\n（影响行数 = 1）", 18)
    node(d, MX, 1392, MW, 88, "ok",
         "返回 201 Created：appointment、slot.remaining、nextSteps\n智能体展示预约卡片", 18)

    # 左侧：无号 → 备选
    LX = 232
    node(d, LX, 372, 384, 132, "proc",
         "生成备选方案：\n① 同日其他时段\n② 之后 7 天有号日期（最多 5 个）\n③ 日期窗口内兜底（searchMode=window_fallback）", 16)
    node(d, LX, 564, 384, 116, "start",
         "返回 available=false + alternatives\n（可选日期与时段）\n智能体向用户播报备选，结束", 16)

    # 右侧：幂等回放 / 明确失败
    RX, RW = 1372, 452
    node(d, RX, 782, RW, 96, "ok", "幂等回放：返回首次结果\nreplayed=true（HTTP 200），号源不重复扣减", 17)
    node(d, RX, 972, RW, 150, "err",
         "返回明确失败原因（HTTP 400 / 409）：\nVALIDATION_ERROR、SLOT_DEPARTMENT_MISMATCH、\nDATE_OUT_OF_RANGE、SLOT_CLOSED、\nDUPLICATE_APPOINTMENT、ACTIVE_LIMIT_EXCEEDED", 16)
    node(d, RX, 1112, RW, 72, "err", "事务回滚：号源与预约单均不落库，结束", 17)
    node(d, RX, 1262, RW, 104, "err",
         "返回 409 SLOT_FULL（附 alternatives）\n并发下仅 1 人成功，其余按无号处理，结束", 17)

    # 箭头：主干
    arrow(d, [(MX, 162), (MX, 194)])
    arrow(d, [(MX, 280), (MX, 303)])
    arrow(d, [(MX, 455), (MX, 488)], label="是", lpos=(792, 470))
    arrow(d, [(MX, 574), (MX, 604)])
    arrow(d, [(MX, 690), (MX, 710)])
    arrow(d, [(MX, 850), (MX, 875)], label="否", lpos=(792, 862))
    arrow(d, [(MX, 1040), (MX, 1064)], label="是", lpos=(792, 1052))
    arrow(d, [(MX, 1158), (MX, 1180)])
    arrow(d, [(MX, 1322), (MX, 1346)], label="是", lpos=(792, 1334))
    # 箭头：无号分支
    arrow(d, [(MX - 260, 380), (LX + 192, 380)], label="否", lpos=(492, 362))
    arrow(d, [(LX, 438), (LX, 504)])
    # 箭头：幂等回放
    arrow(d, [(MX + 260, 782), (RX - RW / 2, 782)], label="是", lpos=(1052, 764))
    # 箭头：校验失败
    arrow(d, [(MX + 280, 952), (RX - RW / 2, 972)], label="否", lpos=(1060, 930))
    arrow(d, [(RX, 1047), (RX, 1076)])
    # 箭头：扣减失败
    arrow(d, [(MX + 240, 1252), (RX - RW / 2, 1262)], label="否（被抢 / 售罄）", lpos=(1052, 1236))

    # 底部：成功后变更操作
    d.line((40, 1482, W - 40, 1482), fill="#D5DEE8", width=2)
    d.text((40, 1496), "预约成功后的变更操作（均在同一事务内同步号源余量与预约状态）", font=F(21, True), fill=INK)
    node(d, 425, 1612, 730, 136, "note",
         "改期 reschedule(appointmentNo, newSlotId, reason?)\n校验同一医院同一科室、目标时段非原时段且有余量、无冲突重复预约\n→ 扣减新号源、释放原号源；状态保持 CONFIRMED\nreschedule_count+1，记 RESCHEDULE 事件", 16)
    node(d, 1235, 1612, 730, 136, "note",
         "取消 cancel(appointmentNo, reason?)\n校验预约有效（仅 CONFIRMED 可取消）\n→ 释放号源余量、状态置 CANCELLED、记录原因与时间\n记 CANCEL 事件；重复取消返回 409 APPOINTMENT_NOT_ACTIVE", 16)

    p = os.path.join(OUT_DIR, "fig-2-1-booking-flow.png")
    img.save(p)
    return p


# ---------------------------------------------------------------- 图 2-2
def fig_state_and_slot():
    W, H = 1660, 840
    img = Image.new("RGB", (W, H), "#FFFFFF")
    d = ImageDraw.Draw(img)
    title(d, "图 2-2  预约单状态机与号源余量流转", "银发暖诊 · 预约模块")

    # ---- (a) 状态机
    d.rounded_rectangle((36, 92, 800, 800), radius=16, fill="#FAFBFD", outline="#C7D3E0", width=2)
    d.text((64, 106), "（a）预约单状态机（appointment.status）", font=F(21, True), fill=INK)

    cxc, cyc = 400, 300
    node(d, cxc, cyc, 250, 86, "ok", "CONFIRMED\n已预约（初始状态）", 18, bold=True)
    node(d, 165, 640, 210, 84, "err", "CANCELLED\n已取消", 18, bold=True)
    node(d, 410, 640, 210, 84, "note", "COMPLETED\n已完成", 18, bold=True)
    node(d, 665, 640, 210, 84, "note", "NO_SHOW\n已爽约", 18, bold=True)

    # 改期自环
    arrow(d, [(345, cyc - 43), (345, 176), (455, 176), (455, cyc - 43)],
          label="改期 reschedule()：状态不变，reschedule_count+1", lpos=(400, 148), lsize=16)
    # 取消
    arrow(d, [(330, cyc + 43), (330, 470), (165, 470), (165, 596)],
          label="取消 cancel()", lpos=(235, 452), lsize=16)
    # 完成
    arrow(d, [(410, cyc + 43), (410, 596)], label="就诊完成", lpos=(455, 470), lsize=16)
    # 爽约
    arrow(d, [(470, cyc + 43), (470, 520), (665, 520), (665, 596)],
          label="未到诊（爽约登记）", lpos=(580, 502), lsize=16)

    note = ("终态 CANCELLED / COMPLETED / NO_SHOW 不可再改期或取消，\n"
            "再次操作返回 409 APPOINTMENT_NOT_ACTIVE；\n"
            "只有 CONFIRMED 可改期、可取消。")
    text_block(d, (60, 700, 776, 790), note, F(16), fill="#4A5A6A", align="left")

    # ---- (b) 号源余量
    d.rounded_rectangle((830, 92, 1624, 800), radius=16, fill="#FAFBFD", outline="#C7D3E0", width=2)
    d.text((854, 106), "（b）号源余量流转（slot.capacity / booked / remaining）", font=F(21, True), fill=INK)

    node(d, 957, 250, 210, 96, "proc", "号源时段\ncapacity=6  booked=3\nremaining=3", 16)
    node(d, 1227, 250, 210, 96, "ok", "预约成功\ncapacity=6  booked=4\nremaining=2", 16)
    node(d, 1497, 250, 210, 96, "note", "取消 / 改期释放\ncapacity=6  booked=3\nremaining=3", 16)
    arrow(d, [(1064, 250), (1120, 250)], label="预约 -1", lpos=(1092, 178), lsize=15)
    arrow(d, [(1334, 250), (1390, 250)], label="释放 +1", lpos=(1362, 178), lsize=15)

    node(d, 1227, 470, 740, 160, "err",
         "并发扣减：UPDATE slot SET booked = booked + 1, updated_at = ?\n"
         "WHERE id = ? AND status = 'OPEN' AND booked < capacity\n"
         "→ 行锁使同号源扣减串行化：20 线程同时抢 remaining=1 的号源\n"
         "仅 1 个事务影响行数为 1、预约成功；其余 19 个返回 409 SLOT_FULL（TC-47）", 15)
    arrow(d, [(1227, 298), (1227, 388)], label="条件更新（原子）", lpos=(1298, 340), lsize=15)

    node(d, 1227, 650, 740, 140, "note",
         "数据库与事务兜底：\n"
         "CHECK (booked >= 0 AND booked <= capacity) ／ uk_appointment_confirm(confirm_id) ／ uk_appointment_no\n"
         "扣减号源与写入预约单、事件在同一个 TransactionTemplate 事务内，任一步失败整体回滚", 15)
    arrow(d, [(1227, 552), (1227, 578)])

    p = os.path.join(OUT_DIR, "fig-2-2-state-and-slot.png")
    img.save(p)
    return p


# ---------------------------------------------------------------- 图 2-3
def fig_architecture():
    W, H = 1660, 900
    img = Image.new("RGB", (W, H), "#FFFFFF")
    d = ImageDraw.Draw(img)
    title(d, "图 2-3  预约模块分层架构（Spring Boot 3.5.16 / JDK 17）", "银发暖诊 · 预约模块")

    def row_label(y0, y1, text):
        d.rounded_rectangle((36, y0, 130, y1), radius=12, fill="#E8EDF3", outline="#C7D3E0", width=2)
        text_block(d, (36, y0, 130, y1), text, F(17, True), fill="#33475B", max_w=80)

    # 调用方
    row_label(130, 200, "调用方")
    for cx, t in [(470, "智能体 / 编排模块（成员三）\nPOST /api/v1/agent/invoke"),
                  (885, "前端 / 小程序（成员五）\nREST 接口 + 统一响应体"),
                  (1300, "测试脚本 / curl\n接口联调演示记录")]:
        node(d, cx, 165, 380, 70, "start", t, 16)

    # 接入层
    row_label(264, 360, "接入层\nController")
    ctrls = [("AgentController", "/api/v1/agent/tools\n/api/v1/agent/invoke"),
             ("AppointmentController", "/api/v1/appointments\n/{no} /reschedule /cancel"),
             ("SlotController", "/api/v1/slots\n/api/v1/slots/{slotId}"),
             ("HospitalController", "/api/v1/hospitals\n/{id}/departments"),
             ("AdminController", "/api/v1/health\n/api/v1/admin/reset")]
    for i, (name, sub) in enumerate(ctrls):
        node(d, 290 + i * 296, 312, 270, 92, "proc", name + "\n" + sub, 15)

    # 业务层
    row_label(430, 536, "业务层\nService")
    svcs = [("AgentToolService", "工具清单与 8 个工具分发\navailable / book / reschedule / cancel …"),
            ("AppointmentService", "预约、改期、取消\n事务、幂等去重、重复校验"),
            ("SlotQueryService", "医院科室解析、号源查询\n备选日期与时段、日期窗口"),
            ("MockDataService", "种子数据重置\ndayOffset 物化号源")]
    for i, (name, sub) in enumerate(svcs):
        node(d, 330 + i * 370, 483, 344, 104, "dec", name + "\n" + sub, 15)

    # 数据访问层
    row_label(600, 680, "数据层\nRepository")
    repos = ["HospitalRepository", "DepartmentRepository", "SlotRepository",
             "AppointmentRepository", "AppointmentEventRepository", "SequenceRepository"]
    for i, name in enumerate(repos):
        node(d, 266 + i * 246, 640, 224, 76, "proc", name, 15)

    # 存储
    row_label(740, 830, "存储")
    node(d, 890, 785, 1480, 86, "ok",
         "H2 内存数据库（MODE=MySQL）｜schema.sql：hospital / department / slot / appointment / appointment_event / biz_sequence\n"
         "seed/mock-data.json：3 家医院、7 个科室、51 条号源模板 → DataInitializer 启动时按 dayOffset 物化为可查询号源", 16)

    # 层间箭头
    for x in (470, 885, 1300):
        arrow(d, [(x, 200), (x, 262)], width=2, head=10)
    for x in (330, 700, 1070, 1440):
        if x != 1450:
            arrow(d, [(x, 362), (x, 428)], width=2, head=10)
    for x in (266, 512, 758, 1004, 1250, 1496):
        arrow(d, [(x, 538), (x, 598)], width=2, head=10)
    for x in (266, 758, 1250):
        arrow(d, [(x, 682), (x, 740)], width=2, head=10)

    # 横切说明
    node(d, 890, 868, 1480, 46, "note",
         "横切：ApiResponse{success, code, message, data} · ErrorCode 业务码 · GlobalExceptionHandler 统一异常映射 · Clock(Asia/Shanghai) 注入", 15, radius=10)

    p = os.path.join(OUT_DIR, "fig-2-3-architecture.png")
    img.save(p)
    return p


if __name__ == "__main__":
    for fp in (fig_booking_flow(), fig_state_and_slot(), fig_architecture()):
        print("saved", fp, os.path.getsize(fp))
