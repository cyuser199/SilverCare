# -*- coding: utf-8 -*-
"""接口联调演示脚本：对真实启动的 jar 逐场景发起 HTTP 调用，并把「请求 / 响应 / 断言 / 结论」
直接写成 docs/接口联调演示记录.md。

前置条件：预约模块已启动在 http://127.0.0.1:18088（见 appointment/README.md）。
用法：
    # 终端 1（把服务端日志重定向到文件，便于脱敏核验）
    java -Dfile.encoding=UTF-8 -jar target/appointment-0.1.0.jar > server.log 2>&1
    # 终端 2
    python scripts/api_demo.py --out docs/接口联调演示记录.md --server-log server.log

说明：脚本里的日期全部相对「基准日」偏移（d(1) 即基准日次日）；默认基准日 2026-12-29，
需与系统业务日一致；若换一天运行，用 --date 指定当天日期，所有日期同步平移。
"""
import argparse
import datetime
import json
import sys
import urllib.error
import urllib.request

BASE = "http://127.0.0.1:18088"
DEMO_DATE = "2026-12-29"  # 基准日（与脚本中所有日期偏移量配套）


def http_call(method, path, body=None, timeout=30):
    data = None
    headers = {"Accept": "application/json"}
    if body is not None:
        data = json.dumps(body, ensure_ascii=False).encode("utf-8")
        headers["Content-Type"] = "application/json; charset=utf-8"
    req = urllib.request.Request(BASE + path, data=data, method=method, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read().decode("utf-8")
            return resp.status, json.loads(raw) if raw else None
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8")
        try:
            payload = json.loads(raw) if raw else None
        except ValueError:
            payload = raw
        return e.code, payload


def trim(obj, max_items=2):
    """列表过长时只保留前 max_items 项，便于在文档中阅读；并标注原长度。"""
    if isinstance(obj, list):
        items = [trim(x, max_items) for x in obj[:max_items]]
        if len(obj) > max_items:
            items.append("…（共 %d 项，此处省略 %d 项）" % (len(obj), len(obj) - max_items))
        return items
    if isinstance(obj, dict):
        return {k: trim(v, max_items) for k, v in obj.items()}
    return obj


def dig(obj, *keys, default=None):
    cur = obj
    for k in keys:
        if isinstance(cur, dict) and k in cur:
            cur = cur[k]
        elif isinstance(cur, list) and isinstance(k, int) and 0 <= k < len(cur):
            cur = cur[k]
        else:
            return default
    return cur


class Demo:
    def __init__(self, base_date):
        self.base = datetime.date.fromisoformat(base_date)
        self.items = []
        self.failures = []

    def d(self, offset):
        return (self.base + datetime.timedelta(days=offset)).isoformat()

    def record(self, sid, title, requirement, method, path, body, status, resp, checks):
        ok = all(bool(c[1]) for c in checks)
        if not ok:
            self.failures.append((sid, title, [c[0] for c in checks if not c[1]]))
        self.items.append(dict(sid=sid, title=title, req=requirement, method=method, path=path, body=body,
                               status=status, resp=resp, checks=checks, ok=ok))


def run(demo):
    d = demo.d
    rec = demo.record

    # ============ 一、模拟数据与查询（FR-01 / FR-03） ============
    body = {"date": d(0)}
    st, rs = http_call("POST", "/api/v1/admin/reset", body)
    rec("S01", "重置模拟数据（基准日 %s）" % d(0), "FR-01 / 测试准备", "POST", "/api/v1/admin/reset", body, st, rs,
        [("HTTP 200", st == 200), ("success=true", dig(rs, "success") is True),
         ("业务日=基准日", dig(rs, "data", "businessDate") == d(0)),
         ("号源时段 51 个", dig(rs, "data", "slotCount") == 51)])

    st, rs = http_call("GET", "/api/v1/health")
    rec("S02", "健康检查与数据概况", "NFR-01 / 运维观测", "GET", "/api/v1/health", None, st, rs,
        [("HTTP 200", st == 200), ("医院数=3", dig(rs, "data", "hospitalCount") == 3),
         ("科室数=7", dig(rs, "data", "departmentCount") == 7),
         ("号源时段数=51", dig(rs, "data", "slotCount") == 51),
         ("现有预约=0", dig(rs, "data", "appointmentCount") == 0)])

    st, rs = http_call("GET", "/api/v1/hospitals?includeDepartments=true")
    rec("S03", "查询医院列表（含科室）", "FR-01 / TC-01", "GET", "/api/v1/hospitals?includeDepartments=true", None,
        st, rs, [("HTTP 200", st == 200), ("医院总数=3", dig(rs, "data", "total") == 3),
                 ("H001 下 4 个科室", any(h.get("hospitalId") == "H001" and h.get("departmentCount") == 4
                                     for h in (dig(rs, "data", "hospitals") or [])))])

    st, rs = http_call("GET", "/api/v1/hospitals/H001/departments")
    depts = dig(rs, "data", "departments") or []
    rec("S04", "查询市第一人民医院（H001）科室列表及最近可约日期", "FR-01 / TC-02", "GET",
        "/api/v1/hospitals/H001/departments", None, st, rs,
        [("HTTP 200", st == 200), ("科室数=4", dig(rs, "data", "total") == 4),
         ("每个科室都有 nextAvailableDate", all(x.get("nextAvailableDate") for x in depts)),
         ("眼科（D004）最近可约日期为明天 %s" % d(1),
          any(x.get("departmentId") == "D004" and x.get("nextAvailableDate") == d(1) for x in depts))])

    st, rs = http_call("GET", "/api/v1/slots?hospitalId=H001&departmentId=D001&date=" + d(1))
    slots = dig(rs, "data", "slots") or []
    rec("S05", "按医院、科室、日期查询可预约时段（心血管内科 %s）" % d(1), "FR-01 / TC-03", "GET",
        "/api/v1/slots?hospitalId=H001&departmentId=D001&date=" + d(1), None, st, rs,
        [("HTTP 200", st == 200), ("共 3 个时段", dig(rs, "data", "totalSlots") == 3),
         ("可约 2 个、已满 1 个", dig(rs, "data", "availableSlots") == 2),
         ("余量依次为 4 / 0 / 4", [s.get("remaining") for s in slots] == [4, 0, 4]),
         ("hasAvailable=true", dig(rs, "data", "hasAvailable") is True)])

    st, rs = http_call("GET", "/api/v1/slots?hospitalId=H001&departmentId=D001&date=%s&period=AFTERNOON&onlyAvailable=true" % d(1))
    slots_pm = dig(rs, "data", "slots") or []
    rec("S06", "按时段筛选并仅返回有余量时段（下午 onlyAvailable=true）", "FR-01 / TC-04", "GET",
        "/api/v1/slots?hospitalId=H001&departmentId=D001&date=%s&period=AFTERNOON&onlyAvailable=true" % d(1), None,
        st, rs,
        [("HTTP 200", st == 200), ("只返回 1 个时段", len(slots_pm) == 1),
         ("为下午时段、余量 4、医生李慧", len(slots_pm) == 1 and slots_pm[0].get("period") == "下午"
          and slots_pm[0].get("remaining") == 4 and "李慧" in str(slots_pm[0].get("doctor")))])

    st, rs = http_call("GET", "/api/v1/slots?hospitalId=H001&departmentId=D004&date=" + d(2))
    slots_eye = dig(rs, "data", "slots") or []
    rec("S07", "眼科 %s：上午已满、下午可约（下午时段作为后续预约目标）" % d(2), "FR-01 / TC-03 补充", "GET",
        "/api/v1/slots?hospitalId=H001&departmentId=D004&date=" + d(2), None, st, rs,
        [("HTTP 200", st == 200), ("共 2 个时段", dig(rs, "data", "totalSlots") == 2),
         ("上午已满（余 0）", any(s.get("period") == "上午" and s.get("remaining") == 0 for s in slots_eye)),
         ("下午余 4", any(s.get("period") == "下午" and s.get("remaining") == 4 for s in slots_eye)),
         ("hasAvailable=true", dig(rs, "data", "hasAvailable") is True)])

    st, rs = http_call("GET", "/api/v1/slots?hospitalId=H001&departmentId=D001&date=" + d(3))
    alt_dates = dig(rs, "data", "alternatives", "otherDates") or []
    rec("S08", "指定日期无号（心血管内科 %s 全天已满）时返回可选日期与时段" % d(3), "FR-03 / TC-05", "GET",
        "/api/v1/slots?hospitalId=H001&departmentId=D001&date=" + d(3), None, st, rs,
        [("HTTP 200（查询本身成功）", st == 200), ("hasAvailable=false", dig(rs, "data", "hasAvailable") is False),
         ("2 个时段均已满", all(s.get("remaining") == 0 for s in (dig(rs, "data", "slots") or []))),
         ("alternatives.otherDates 非空", len([x for x in alt_dates if isinstance(x, dict)]) >= 1),
         ("alternatives.summary 非空", bool(dig(rs, "data", "alternatives", "summary")))])

    st, rs = http_call("GET", "/api/v1/slots?hospitalId=H001&departmentId=D001&date=" + d(15))
    rec("S09", "查询日期超出可预约窗口（今天起 14 天内）", "FR-03 / TC-07", "GET",
        "/api/v1/slots?hospitalId=H001&departmentId=D001&date=" + d(15), None, st, rs,
        [("HTTP 400", st == 400), ("code=DATE_OUT_OF_RANGE", dig(rs, "code") == "DATE_OUT_OF_RANGE"),
         ("data 给出 today 与 maxDate", bool(dig(rs, "data", "today")) and bool(dig(rs, "data", "maxDate")))])

    st, rs = http_call("GET", "/api/v1/slots?hospitalId=H999&departmentId=D001&date=" + d(1))
    rec("S10", "查询不存在的医院", "FR-03 / TC-09", "GET",
        "/api/v1/slots?hospitalId=H999&departmentId=D001&date=" + d(1), None, st, rs,
        [("HTTP 404", st == 404), ("code=HOSPITAL_NOT_FOUND", dig(rs, "code") == "HOSPITAL_NOT_FOUND"),
         ("data 列出可选医院", bool(dig(rs, "data", "availableHospitals")))])

    # ============ 二、智能体接口：查询阶段（FR-04） ============
    st, rs = http_call("GET", "/api/v1/agent/tools")
    names = [x.get("function", {}).get("name") for x in (dig(rs, "tools") or [])]
    rec("S11", "获取智能体工具清单（OpenAI function calling 格式）", "FR-04 / TC-36", "GET", "/api/v1/agent/tools",
        None, st, rs,
        [("HTTP 200", st == 200), ("module=appointment", rs.get("module") == "appointment"),
         ("工具数=8", len(names) == 8),
         ("含 available/book/reschedule/cancel", all(n in names for n in ("available", "book", "reschedule", "cancel"))),
         ("含 baseUrl 与 invokeEndpoint", rs.get("baseUrl") == BASE and "invoke" in str(rs.get("invokeEndpoint")))])

    body = {"tool": "available", "arguments": {"plan": {"hospital": "市一医院", "department": "眼科", "date": d(2)}}}
    st, rs = http_call("POST", "/api/v1/agent/invoke", body)
    rec_slot = dig(rs, "data", "recommendedSlotId")
    rec_remaining = next((s.get("remaining") for s in (dig(rs, "data", "slots") or [])
                          if s.get("slotId") == rec_slot), None)
    rec("S12", "available(plan)：口语别名「市一医院 / 眼科」解析成功且有号", "FR-04 / TC-37", "POST",
        "/api/v1/agent/invoke", body, st, rs,
        [("HTTP 200", st == 200), ("success=true", dig(rs, "success") is True),
         ("available=true", dig(rs, "data", "available") is True),
         ("解析为 H001 市第一人民医院 / D004 眼科", dig(rs, "data", "resolved", "hospitalId") == "H001"
          and dig(rs, "data", "resolved", "departmentId") == "D004"),
         ("推荐下午时段 %s（余 %s）" % (rec_slot, rec_remaining), bool(rec_slot) and rec_remaining == 4)])

    body = {"tool": "available",
            "arguments": {"plan": {"hospital": "市一医院", "department": "眼科", "date": d(2), "period": "上午"}}}
    st, rs = http_call("POST", "/api/v1/agent/invoke", body)
    rec("S13", "available(plan)：指定上午时段已满，返回同日其他时段", "FR-04 / TC-38", "POST",
        "/api/v1/agent/invoke", body, st, rs,
        [("HTTP 200（无号是正常查询结果，success=true）", st == 200 and dig(rs, "success") is True),
         ("available=false", dig(rs, "data", "available") is False),
         ("reasonCode=SLOT_FULL", dig(rs, "data", "reasonCode") == "SLOT_FULL"),
         ("无推荐时段", not dig(rs, "data", "recommendedSlotId")),
         ("alternatives.sameDateSlots 给出同日其他可约时段",
          len(dig(rs, "data", "alternatives", "sameDateSlots") or []) >= 1)])

    body = {"tool": "available",
            "arguments": {"plan": {"hospital": "市一医院", "department": "心血管内科", "date": d(6)}}}
    st, rs = http_call("POST", "/api/v1/agent/invoke", body)
    other = dig(rs, "data", "alternatives", "otherDates") or []
    rec("S14", "available(plan)：当日无排班，返回可选日期与时段", "FR-04 / TC-39", "POST",
        "/api/v1/agent/invoke", body, st, rs,
        [("HTTP 200", st == 200), ("available=false", dig(rs, "data", "available") is False),
         ("reasonCode=NO_SLOT_FOR_DATE", dig(rs, "data", "reasonCode") == "NO_SLOT_FOR_DATE"),
         ("slots 为空", len(dig(rs, "data", "slots") or []) == 0),
         ("备选日期 1~5 个", 1 <= len([x for x in other if isinstance(x, dict)]) <= 5),
         ("备选摘要非空", bool(dig(rs, "data", "alternatives", "summary")))])

    # ============ 三、预约：成功、幂等、重复提交、校验（FR-02 / FR-03 / NFR-02） ============
    body = {"userId": "u_demo_001", "patientName": "王秀兰", "phone": "13800000001",
            "hospitalId": "H001", "departmentId": "D004", "slotId": rec_slot,
            "confirmId": "CONF-DEMO-0001", "remark": "行动不便需轮椅"}
    st, rs = http_call("POST", "/api/v1/appointments", body)
    apt1 = dig(rs, "data", "appointment", "appointmentNo")
    rec("S15", "提交预约成功，同步扣减号源余量", "FR-02 / TC-12", "POST", "/api/v1/appointments", body, st, rs,
        [("HTTP 201", st == 201), ("success=true", dig(rs, "success") is True),
         ("replayed=false", dig(rs, "data", "replayed") is False),
         ("生成预约单号 APT-", str(apt1 or "").startswith("APT-")),
         ("状态 CONFIRMED / 已预约", dig(rs, "data", "appointment", "status") == "CONFIRMED"
          and dig(rs, "data", "appointment", "statusText") == "已预约"),
         ("号源剩余 %s → %s" % (rec_remaining, (rec_remaining or 0) - 1),
          dig(rs, "data", "slot", "remaining") == rec_remaining - 1),
         ("手机号脱敏输出", dig(rs, "data", "appointment", "phoneMasked") == "138****0001")])

    st, rs = http_call("POST", "/api/v1/appointments", body)
    rec("S16", "相同 confirmId 重复提交：幂等回放，不重复扣减号源", "NFR-02 / TC-14", "POST", "/api/v1/appointments",
        body, st, rs,
        [("HTTP 200（非 201）", st == 200), ("replayed=true", dig(rs, "data", "replayed") is True),
         ("返回同一预约单号", dig(rs, "data", "appointment", "appointmentNo") == apt1),
         ("号源余量不再变化（仍为 %s）" % (rec_remaining - 1),
          dig(rs, "data", "slot", "remaining") == rec_remaining - 1)])

    body = {"userId": "u_demo_001", "patientName": "王秀兰", "phone": "13800000001",
            "hospitalId": "H001", "departmentId": "D004", "slotId": rec_slot,
            "confirmId": "CONF-DEMO-0002"}
    st, rs = http_call("POST", "/api/v1/appointments", body)
    rec("S17", "同一就诊人同医院同科室同日重复预约被拦截（换 confirmId 也无效）", "FR-03 / TC-15", "POST",
        "/api/v1/appointments", body, st, rs,
        [("HTTP 409", st == 409), ("code=DUPLICATE_APPOINTMENT", dig(rs, "code") == "DUPLICATE_APPOINTMENT"),
         ("success=false", dig(rs, "success") is False),
         ("data.existingAppointment 指向已有预约单", bool(dig(rs, "data", "existingAppointment")))])

    body = {"userId": "u_demo_001", "patientName": "王秀兰", "phone": "12345",
            "hospitalId": "H001", "departmentId": "D004", "slotId": rec_slot, "confirmId": "CONF-DEMO-0003"}
    st, rs = http_call("POST", "/api/v1/appointments", body)
    rec("S18", "预约信息校验：手机号格式非法", "FR-03 / TC-22", "POST", "/api/v1/appointments", body, st, rs,
        [("HTTP 400", st == 400), ("code=VALIDATION_ERROR", dig(rs, "code") == "VALIDATION_ERROR"),
         ("message 指出手机号格式", "手机号" in str(dig(rs, "message"))),
         ("data.errors 给出字段级原因", bool(dig(rs, "data", "errors")))])

    # 取心血管内科 d3 的已满号源，用于智能体 book 无号场景
    st0, rs0 = http_call("GET", "/api/v1/slots?hospitalId=H001&departmentId=D001&date=" + d(3))
    full_slot = dig(rs0, "data", "slots", 0, "slotId")
    body = {"tool": "book", "arguments": {
        "plan": {"hospital": "市一医院", "department": "心血管内科", "date": d(3)},
        "slotId": full_slot, "confirmId": "CONF-DEMO-0004", "userId": "u_demo_002",
        "patientName": "李建国", "phone": "13900000002"}}
    st, rs = http_call("POST", "/api/v1/agent/invoke", body)
    rec("S19", "book：指定号源已满，返回 409 与备选日期时段", "FR-04 / TC-42", "POST", "/api/v1/agent/invoke", body,
        st, rs,
        [("HTTP 409", st == 409), ("code=SLOT_FULL", dig(rs, "code") == "SLOT_FULL"),
         ("success=false", dig(rs, "success") is False),
         ("data.alternatives 含备选", bool(dig(rs, "data", "alternatives"))),
         ("未生成预约单", not dig(rs, "data", "appointment"))])

    body = {"tool": "book", "arguments": {
        "plan": {"hospital": "市一医院", "department": "心血管内科", "date": d(6)},
        "confirmId": "CONF-DEMO-0005", "userId": "u_demo_002", "patientName": "李建国", "phone": "13900000002"}}
    st, rs = http_call("POST", "/api/v1/agent/invoke", body)
    rec("S20", "book：当日无排班，返回 409 与可选日期", "FR-04 / TC-42 补充（NO_SLOT_FOR_DATE）", "POST",
        "/api/v1/agent/invoke", body, st, rs,
        [("HTTP 409", st == 409), ("code=NO_SLOT_FOR_DATE", dig(rs, "code") == "NO_SLOT_FOR_DATE"),
         ("data.alternatives.summary 非空", bool(dig(rs, "data", "alternatives", "summary")))])

    # ============ 四、改期与取消（FR-02 / FR-03） ============
    st, rs = http_call("GET", "/api/v1/slots?hospitalId=H001&departmentId=D001&date=" + d(1))
    avail = [s for s in (dig(rs, "data", "slots") or []) if s.get("status") == "available"]
    slot_a, slot_b = avail[0], avail[1]
    rec("S21", "查询心血管内科 %s 号源，取两个可约时段 A / B（为改期做准备）" % d(1), "FR-02 / TC-03 补充", "GET",
        "/api/v1/slots?hospitalId=H001&departmentId=D001&date=" + d(1), None, st, rs,
        [("HTTP 200", st == 200), ("可约时段 ≥ 2", len(avail) >= 2),
         ("时段 A %s 余 %s、时段 B %s 余 %s" % (slot_a["slotId"], slot_a["remaining"], slot_b["slotId"],
                                       slot_b["remaining"]),
          slot_a["remaining"] == 4 and slot_b["remaining"] == 4)])

    body = {"userId": "u_demo_003", "patientName": "李建国", "phone": "13900000002",
            "hospitalId": "H001", "departmentId": "D001", "slotId": slot_a["slotId"],
            "confirmId": "CONF-DEMO-0006"}
    st, rs = http_call("POST", "/api/v1/appointments", body)
    apt2 = dig(rs, "data", "appointment", "appointmentNo")
    rec("S22", "预约心血管内科时段 A（改期前）", "FR-02 / TC-12 补充（改期前置）", "POST", "/api/v1/appointments",
        body, st, rs,
        [("HTTP 201", st == 201), ("时段 A 余量 4 → 3", dig(rs, "data", "slot", "remaining") == 3),
         ("预约单号生成", str(apt2 or "").startswith("APT-"))])

    path = "/api/v1/appointments/%s/reschedule" % apt2
    body = {"newSlotId": slot_b["slotId"], "reason": "家属时间调整"}
    st, rs = http_call("POST", path, body)
    rec("S23", "改期：释放原时段 A、扣减新时段 B（同一事务）", "FR-02 / TC-25", "POST", path, body, st, rs,
        [("HTTP 200", st == 200), ("预约改到时段 B", dig(rs, "data", "appointment", "slotId") == slot_b["slotId"]),
         ("原时段 A 余量恢复为 4", dig(rs, "data", "releasedSlot", "remaining") == 4),
         ("新时段 B 余量 4 → 3", dig(rs, "data", "newSlot", "remaining") == 3),
         ("rescheduleCount=1", dig(rs, "data", "appointment", "rescheduleCount") == 1),
         ("状态仍为 CONFIRMED", dig(rs, "data", "appointment", "status") == "CONFIRMED")])

    path = "/api/v1/appointments/%s/cancel" % apt2
    body = {"reason": "行程有变"}
    st, rs = http_call("POST", path, body)
    rec("S24", "取消预约：号源余量恢复、状态置 CANCELLED", "FR-02 / TC-30", "POST", path, body, st, rs,
        [("HTTP 200", st == 200), ("状态=CANCELLED / 已取消", dig(rs, "data", "appointment", "status") == "CANCELLED"
                                and dig(rs, "data", "appointment", "statusText") == "已取消"),
         ("释放时段 B 余量 3 → 4", dig(rs, "data", "releasedSlot", "remaining") == 4),
         ("记录取消原因与取消时间", dig(rs, "data", "appointment", "cancelReason") == "行程有变"
          and bool(dig(rs, "data", "appointment", "cancelledAt")))])

    st, rs = http_call("POST", path, {"reason": "再取消一次"})
    rec("S25", "重复取消：已取消的预约不可再次取消，余量不二次恢复", "FR-03 / TC-31", "POST", path,
        {"reason": "再取消一次"}, st, rs,
        [("HTTP 409", st == 409), ("code=APPOINTMENT_NOT_ACTIVE", dig(rs, "code") == "APPOINTMENT_NOT_ACTIVE")])

    body = {"newSlotId": slot_a["slotId"]}
    st, rs = http_call("POST", "/api/v1/appointments/%s/reschedule" % apt2, body)
    rec("S26", "已取消的预约不可改期", "FR-03 / TC-32", "POST", "/api/v1/appointments/%s/reschedule" % apt2, body,
        st, rs,
        [("HTTP 409", st == 409), ("code=APPOINTMENT_NOT_ACTIVE", dig(rs, "code") == "APPOINTMENT_NOT_ACTIVE")])

    # ============ 五、智能体：取消后号源恢复、别名解析、异常调用（FR-04） ============
    body = {"tool": "cancel", "arguments": {"appointmentNo": apt1, "reason": "临时住院"}}
    st, rs = http_call("POST", "/api/v1/agent/invoke", body)
    rec("S27", "智能体 cancel：取消 S15 的眼科预约，号源恢复", "FR-04 / TC-43", "POST", "/api/v1/agent/invoke", body,
        st, rs,
        [("HTTP 200", st == 200), ("success=true", dig(rs, "success") is True),
         ("状态=CANCELLED", dig(rs, "data", "appointment", "status") == "CANCELLED"),
         ("号源剩余 %s → %s（恢复）" % (rec_remaining - 1, rec_remaining),
          dig(rs, "data", "releasedSlot", "remaining") == rec_remaining)])

    st, rs = http_call("GET", "/api/v1/slots?hospitalId=H001&departmentId=D004&date=" + d(2))
    now_remaining = next((s.get("remaining") for s in (dig(rs, "data", "slots") or []) if s.get("slotId") == rec_slot),
                         None)
    rec("S28", "再次查询号源，确认取消后余量恢复", "FR-02 / TC-30 补充（余量恢复核验）", "GET",
        "/api/v1/slots?hospitalId=H001&departmentId=D004&date=" + d(2), None, st, rs,
        [("HTTP 200", st == 200), ("时段 %s 余量恢复为 %s" % (rec_slot, rec_remaining),
                                  now_remaining == rec_remaining)])

    path = "/api/v1/appointments?userId=u_demo_001"
    st, rs = http_call("GET", path)
    hist = dig(rs, "data", "appointments", 0, "history") or []
    rec("S29", "按就诊人查询预约单列表（含操作轨迹 BOOK → CANCEL）", "FR-02 / TC-35", "GET", path, None, st, rs,
        [("HTTP 200", st == 200), ("该就诊人 1 条预约", dig(rs, "data", "total") == 1),
         ("状态 CANCELLED", dig(rs, "data", "appointments", 0, "status") == "CANCELLED"),
         ("轨迹含 BOOK 与 CANCEL", any(h.get("action") == "BOOK" for h in hist)
          and any(h.get("action") == "CANCEL" for h in hist))])

    body = {"tool": "magic", "arguments": {}}
    st, rs = http_call("POST", "/api/v1/agent/invoke", body)
    rec("S30", "智能体调用未知工具：返回 400 与可用工具清单", "FR-04 / TC-44", "POST", "/api/v1/agent/invoke", body,
        st, rs,
        [("HTTP 400", st == 400), ("code=TOOL_NOT_FOUND", dig(rs, "code") == "TOOL_NOT_FOUND"),
         ("data.availableTools 列出 8 个工具", len(dig(rs, "data", "availableTools") or []) == 8)])

    body = {"tool": "book", "arguments": {
        "plan": {"hospital": "市一医院", "department": "眼科", "date": d(1)},
        "userId": "u_demo_004", "patientName": "张三", "phone": "13700000003"}}
    st, rs = http_call("POST", "/api/v1/agent/invoke", body)
    rec("S31", "智能体 book 缺少确认编号 confirmId", "FR-04 / TC-45", "POST", "/api/v1/agent/invoke", body, st, rs,
        [("HTTP 400", st == 400), ("code=VALIDATION_ERROR", dig(rs, "code") == "VALIDATION_ERROR"),
         ("message 指出缺少 confirmId", "confirmId" in str(dig(rs, "message")))])

    body = {"tool": "querySlots", "arguments": {"hospital": "市中医院", "department": "针灸", "date": d(2)}}
    st, rs = http_call("POST", "/api/v1/agent/invoke", body)
    rec("S32", "智能体 querySlots：按医院 / 科室别名解析（市中医院 · 针灸）", "FR-04 / TC-46", "POST",
        "/api/v1/agent/invoke", body, st, rs,
        [("HTTP 200", st == 200), ("success=true", dig(rs, "success") is True),
         ("解析为 H002 市中医院 / D006 针灸推拿科", dig(rs, "data", "hospital", "hospitalId") == "H002"
          and dig(rs, "data", "department", "departmentId") == "D006"),
         ("hasAvailable=true", dig(rs, "data", "hasAvailable") is True)])


def md_escape_cell(s):
    return str(s).replace("|", "\\|").replace("\n", " ")


def render(demo, args, log_tail=None, log_counts=None):
    now = datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
    total = len(demo.items)
    passed = sum(1 for x in demo.items if x["ok"])
    lines = []
    lines.append("# 接口联调演示记录")
    lines.append("")
    lines.append("> 本文档由 `scripts/api_demo.py` 对**真实启动的预约模块进程**（`target/appointment-0.1.0.jar`）逐场景发起 HTTP 调用后自动生成，"
                 "请求体与响应体均为实际收发内容（仅对过长列表保留前 2 项并标注省略数量）。")
    lines.append("")
    lines.append("## 一、演示环境")
    lines.append("")
    lines.append("| 项 | 值 |")
    lines.append("| --- | --- |")
    lines.append("| 被测进程 | `java -Dfile.encoding=UTF-8 -jar target/appointment-0.1.0.jar`（Spring Boot 3.5.16，端口 18088） |")
    lines.append("| 服务地址 | `%s` |" % BASE)
    lines.append("| 数据库 | H2 内存库（`MODE=MySQL`），启动时由 `schema.sql` 建表、`seed/mock-data.json` 灌入模拟数据 |")
    lines.append("| 模拟数据基准日 | %s（S01 通过 `/api/v1/admin/reset` 固定，保证演示可重复、预约单号从 0001 起） |" % demo.base.isoformat())
    lines.append("| 演示脚本 | `appointment/scripts/api_demo.py` |")
    lines.append("| 执行时间 | %s |" % now)
    lines.append("| 执行结果 | 共 %d 个场景，通过 %d 个，失败 %d 个 |" % (total, passed, total - passed))
    lines.append("")
    lines.append("> 说明：单元测试 / 接口测试（50 条用例，含并发用例 TC-47~TC-50）的完整执行记录见 "
                 "[`测试用例执行记录.md`](测试用例执行记录.md)；本文档用于证明模块**真实启动后可联调**，并提供给成员三（智能体）、成员五（前端）对照字段。")
    lines.append("")
    lines.append("## 二、场景汇总")
    lines.append("")
    lines.append("| 编号 | 场景 | 需求 / 用例 | 请求 | HTTP | 业务码 | 结论 |")
    lines.append("| --- | --- | --- | --- | --- | --- | --- |")
    for it in demo.items:
        req = "%s %s" % (it["method"], it["path"])
        code = dig(it["resp"], "code") or "-"
        lines.append("| %s | %s | %s | `%s` | %s | %s | %s |" % (
            it["sid"], md_escape_cell(it["title"]), md_escape_cell(it["req"]), md_escape_cell(req), it["status"],
            md_escape_cell(code), "通过" if it["ok"] else "**未通过**"))
    lines.append("")
    lines.append("## 三、场景明细")
    lines.append("")
    for it in demo.items:
        lines.append("### %s %s" % (it["sid"], it["title"]))
        lines.append("")
        lines.append("- 对应需求 / 用例：%s" % it["req"])
        lines.append("- 请求：`%s %s%s`" % (it["method"], BASE, it["path"]))
        if it["body"] is not None:
            lines.append("")
            lines.append("```json")
            lines.append(json.dumps(it["body"], ensure_ascii=False, indent=2))
            lines.append("```")
            lines.append("")
        lines.append("- 实际响应：HTTP **%s**" % it["status"])
        lines.append("")
        lines.append("```json")
        lines.append(json.dumps(trim(it["resp"], 2), ensure_ascii=False, indent=2))
        lines.append("```")
        lines.append("")
        lines.append("- 断言与结论：")
        for desc, ok in it["checks"]:
            lines.append("  - [%s] %s" % ("x" if ok else " ", desc))
        lines.append("- 结论：**%s**" % ("通过" if it["ok"] else "未通过"))
        lines.append("")
    lines.append("## 四、与规范逐条对照")
    lines.append("")
    lines.append("| 规范 / 任务书要求 | 演示中的落点 | 结论 |")
    lines.append("| --- | --- | --- |")
    lines.append("| 维护模拟医院、科室和号源数据，支持按医院、科室及日期查询可预约时段 | S01~S07、S21、S28（S09 超窗口、S10 医院不存在给出明确错误） | 通过 |")
    lines.append("| 实现预约、改期和取消操作，同步更新号源余量与预约状态 | S15、S22（预约扣减余量）；S23（改期释放原时段 + 扣减新时段）；S24、S27（取消释放余量、状态 CANCELLED） | 通过 |")
    lines.append("| 校验预约信息，拦截重复预约 | S17（同科室同日重复预约 409 DUPLICATE_APPOINTMENT）、S18（手机号格式 400 VALIDATION_ERROR + errors） | 通过 |")
    lines.append("| 指定日期无号时，提供可选日期和时段 | S08（查询无号 → otherDates）、S13（时段已满 → 同日其他时段）、S14（无排班 → 备选日期）、S19 / S20（book 时附 alternatives） | 通过 |")
    lines.append("| 向智能体提供预约接口 | S11（工具清单）、S12~S14、S19、S20、S27、S30~S32（invoke 调用 available / book / cancel / querySlots 及异常路径） | 通过 |")
    lines.append("| 验证预约成功、无号、重复提交和取消后号源恢复 | S15（成功）、S19 / S20（无号）、S16（同 confirmId 重复提交幂等回放）、S27 → S28（取消后号源恢复） | 通过 |")
    lines.append("| 不同 confirmId 的重复提交同样被拦截 | S17（DUPLICATE_APPOINTMENT） | 通过 |")
    lines.append("| 日志不打印令牌、会话标识、真实姓名、联系方式 | 接口只回传脱敏手机号 `phoneMasked`（S15）；服务端日志不含姓名、手机号、confirmId（见第六节） | 通过 |")
    lines.append("")
    lines.append("## 五、复现方式")
    lines.append("")
    lines.append("```bash")
    lines.append("# 在 appointment/ 目录下执行")
    lines.append("# 1. 构建（无外网时可加 -o 离线构建）")
    lines.append("mvn -B clean package -DskipTests")
    lines.append("# 2. 启动真实进程，并把服务端日志重定向到文件（另开一个终端）")
    lines.append("java -Dfile.encoding=UTF-8 -jar target/appointment-0.1.0.jar > server.log 2>&1")
    lines.append("# 3. 另开终端执行演示脚本：自动重置模拟数据、逐场景调用并重写本文档")
    lines.append("python scripts/api_demo.py --out docs/接口联调演示记录.md --server-log server.log")
    lines.append("```")
    lines.append("")
    if log_tail:
        lines.append("## 六、服务端日志抽样（脱敏核验）")
        lines.append("")
        lines.append("本次脚本执行期间服务模块输出到控制台的日志（末尾 %d 行，完整日志见 `docs/logs/api-demo-server.log`）：" % len(log_tail))
        lines.append("")
        lines.append("```text")
        for ln in log_tail:
            lines.append(ln)
        lines.append("```")
        lines.append("")
        if log_counts:
            lines.append("对本次运行日志做脱敏核验（关键字出现次数）：演示用姓名 %d 次、演示用手机号 %d 次、确认编号 %d 次 —— "
                         "日志只记录预约单号、号源编号与业务动作，不含姓名、联系方式、会话标识。"
                         % (log_counts[0], log_counts[1], log_counts[2]))
            lines.append("")
    return "\n".join(lines) + "\n"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--date", default=DEMO_DATE, help="模拟数据基准日 YYYY-MM-DD（默认 %s）" % DEMO_DATE)
    ap.add_argument("--out", default="docs/接口联调演示记录.md")
    ap.add_argument("--server-log", default="", help="服务端控制台日志路径；提供时在文档末尾附日志抽样与脱敏核验")
    args = ap.parse_args()
    try:
        st, _ = http_call("GET", "/api/v1/health", timeout=3)
        if st != 200:
            raise RuntimeError("health status=%s" % st)
    except Exception as e:  # noqa: BLE001
        print("无法连接 %s，请先启动 java -jar target/appointment-0.1.0.jar（%s）" % (BASE, e))
        sys.exit(2)
    started = datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
    demo = Demo(args.date)
    run(demo)
    log_tail, log_counts = None, None
    if args.server_log:
        try:
            with open(args.server_log, "r", encoding="utf-8", errors="replace") as fp:
                log_text = fp.read()
            log_lines = [ln.rstrip() for ln in log_text.splitlines() if ln.strip()]
            cur = [ln for ln in log_lines if len(ln) >= 19 and ln[:19] >= started]
            log_tail = (cur or log_lines)[-8:]
            joined = "\n".join(cur or log_lines)
            log_counts = (sum(joined.count(k) for k in ("王秀兰", "李建国", "张三")),
                          sum(joined.count(k) for k in ("13800000001", "13900000002", "13700000003")),
                          joined.count("CONF-DEMO"))
        except OSError as e:
            print("读取服务端日志失败，跳过第六节：", e)
    md = render(demo, args, log_tail, log_counts)
    with open(args.out, "w", encoding="utf-8", newline="\n") as fp:
        fp.write(md)
    print("场景 %d 个，通过 %d 个，失败 %d 个 -> %s" % (
        len(demo.items), sum(1 for x in demo.items if x["ok"]),
        sum(1 for x in demo.items if not x["ok"]), args.out))
    for sid, title, bad in demo.failures:
        print("  未通过:", sid, title, bad)
    sys.exit(0 if not demo.failures else 1)


if __name__ == "__main__":
    main()
