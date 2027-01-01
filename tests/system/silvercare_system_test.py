#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""银发暖诊 · 系统级自动化测试脚本

配套《第三章 测试说明》。覆盖任务书要求的四类验证对象：
  1) 接口正确性：正常用例 + 异常用例（每个核心功能至少各一条）
  2) 响应时间：对智能体、预约号源查询做多次采样，断言 P95 与最大值
  3) 访问权限：未登录、跨户越权、家属未授权、缺少防护头
  4) 关键操作确认机制：未确认不写入、令牌一次性、修改后失效、重复提交幂等、会话隔离

运行前提（四个服务均已启动，仅监听回环地址）：
  java -jar target/agent-0.1.0.jar                          # 18087 智能体
  java -jar appointment/target/appointment-0.1.0.jar        # 18088 预约
  java -jar database-user/target/database-user-0.1.0.jar    # 18089 用户与家属
  java -jar coordination/target/coordination-0.1.0.jar      # 18090 协同

用法：
  python3 tests/system/silvercare_system_test.py            # 全量执行
  python3 tests/system/silvercare_system_test.py --skip-perf # 跳过性能采样

输出（全部只写本地文件，不改动任何服务数据文件）：
  tests/system/results/results.csv    逐条用例的执行记录
  tests/system/results/results.md     可直接贴入第三章的汇总表
  tests/system/results/run.log        请求 / 响应原文日志，作为证据

仅使用虚构账号与模拟数据，不发送真实预约与通知。
"""

import csv
import datetime
import json
import os
import random
import statistics
import sys
import time
import urllib.error
import urllib.request
import uuid
from http.cookiejar import Cookie, CookieJar

BASE = {
    "agent": os.environ.get("SC_AGENT_URL", "http://127.0.0.1:18087"),
    "appointment": os.environ.get("SC_APPOINTMENT_URL", "http://127.0.0.1:18088"),
    "user": os.environ.get("SC_USER_URL", "http://127.0.0.1:18089"),
    "coord": os.environ.get("SC_COORDINATION_URL", "http://127.0.0.1:18090"),
}

HERE = os.path.dirname(os.path.abspath(__file__))
OUT_DIR = os.path.join(HERE, "results")
LOG_PATH = os.path.join(OUT_DIR, "run.log")

# 用户模块对写操作要求的自定义防护头（防跨站简单请求）
GUARD = {"X-SilverCare": "1"}

TOMORROW = (datetime.date.today() + datetime.timedelta(days=1)).isoformat()
DAY_AFTER = (datetime.date.today() + datetime.timedelta(days=2)).isoformat()
TOMORROW_COMPACT = TOMORROW.replace("-", "")
EXECUTOR = "杜心语（2405110111）"


def next_weekday(target):
    """返回下一个指定星期几的日期（0=周一 … 6=周日）。DemoTools 约定：周日无号、周三有日程冲突。"""
    today = datetime.date.today()
    delta = (target - today.weekday()) % 7 or 7
    return (today + datetime.timedelta(days=delta)).isoformat()


NEXT_SUNDAY = next_weekday(6)
NEXT_WEDNESDAY = next_weekday(2)


def next_bookable():
    """取一个「有号且无冲突」的日期作为办理基准日（周日无号、周三冲突）。"""
    day = datetime.date.today() + datetime.timedelta(days=1)
    while day.weekday() in (6, 2):
        day += datetime.timedelta(days=1)
    return day.isoformat()


BOOKING_DATE = next_bookable()
FAR_DATE = (datetime.date.today() + datetime.timedelta(days=30)).isoformat()

RESULTS = []
LOG_FILE = None
LOG_LINES = 0


def log(line):
    """写入证据日志，返回写入后的真实行号（按写出行数计数，不用字节偏移）。"""
    global LOG_FILE, LOG_LINES
    LOG_FILE.write(line.rstrip() + "\n")
    LOG_FILE.flush()
    LOG_LINES += 1
    return LOG_LINES


class Client:
    """带独立 Cookie 会话的 HTTP 客户端，用于模拟不同老年用户 / 不同浏览器会话。"""

    def __init__(self, name):
        self.name = name
        self.jar = CookieJar()
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.jar))

    def call(self, method, url, body=None, headers=None, timeout=10):
        payload = None if body is None else json.dumps(body, ensure_ascii=False).encode("utf-8")
        request = urllib.request.Request(url, data=payload, method=method)
        request.add_header("Content-Type", "application/json")
        for key, value in (headers or {}).items():
            request.add_header(key, value)
        started = time.perf_counter()
        try:
            with self.opener.open(request, timeout=timeout) as response:
                status, raw = response.status, response.read().decode("utf-8", "replace")
        except urllib.error.HTTPError as error:
            status, raw = error.code, error.read().decode("utf-8", "replace")
        except Exception as error:  # 连接失败也记录，作为用例失败证据
            status, raw = -1, f"{type(error).__name__}: {error}"
        elapsed = (time.perf_counter() - started) * 1000
        log(f"[{self.name}] {method} {url} body={json.dumps(body, ensure_ascii=False) if body else '-'}")
        log(f"    -> {status} {elapsed:.1f}ms {raw[:400]}")
        try:
            parsed = json.loads(raw) if raw else None
        except json.JSONDecodeError:
            parsed = raw
        return status, parsed, elapsed

    def cookie(self, attribute="name"):
        for item in self.jar:
            return getattr(item, attribute)
        return None

    def cookie_value(self, name):
        for item in self.jar:
            if item.name == name:
                return item.value
        return None

    def set_cookie(self, name, value, domain="127.0.0.1"):
        """把用户模块的会话凭据放进独立 Cookie 会话，避免与手动 Cookie 头互相覆盖。"""
        self.jar.set_cookie(
            Cookie(
                version=0, name=name, value=value, port=None, port_specified=False,
                domain=domain, domain_specified=False, domain_initial_dot=False,
                path="/", path_specified=True, secure=False, expires=None, discard=True,
                comment=None, comment_url=None, rest={"HttpOnly": None}, rfc2109=False,
            )
        )


def record(case_id, requirement, kind, name, steps, expected, actual, passed, elapsed_ms, evidence=""):
    RESULTS.append(
        {
            "用例编号": case_id,
            "需求/评分项": requirement,
            "类型": kind,
            "用例名称": name,
            "输入与步骤": steps,
            "预期结果": expected,
            "实际结果": actual,
            "执行人": EXECUTOR,
            "结论": "通过" if passed else "失败",
            "耗时(ms)": f"{elapsed_ms:.1f}",
            "证据定位": evidence or f"results/run.log#L{LOG_LINES}",
        }
    )
    flag = "PASS" if passed else "FAIL"
    log(f"    == {case_id} {flag} {name}")
    return passed


def unique_patient():
    """每次执行生成不同的就诊人，避免重复执行时彼此干扰。"""
    suffix = "".join(random.choices("0123456789", k=8))
    return f"T{uuid.uuid4().hex[:6]}", f"139{suffix}"


# ----------------------------------------------------------------------------
# 一、智能体对话链路（18087）：正常流程、确认机制、异常分支、会话隔离、响应时间
# ----------------------------------------------------------------------------
def complete_review(client):
    """用一条口语消息走完信息收集，返回 REVIEW 响应，供确认机制用例复用。"""
    text = f"{BOOKING_DATE} 去市一医院眼科复诊，接受其他日期，需要陪同，需要提醒，通知女儿"
    status, body, elapsed = client.call("POST", f"{BASE['agent']}/api/agent", {"text": text})
    return status, body, elapsed


def test_agent():
    client = Client("agent-A")

    # TC-101 正常：一句话完成信息收集 → REVIEW
    status, body, elapsed = complete_review(client)
    plan = (body or {}).get("plan") or {}
    passed = (
        status == 200
        and body.get("state") == "REVIEW"
        and body.get("token")
        and plan.get("hospital") == "市一医院"
        and plan.get("department") == "眼科"
        and plan.get("date") == BOOKING_DATE
        and plan.get("accompany") is True
        and plan.get("remind") is True
        and plan.get("recipient") == "女儿"
    )
    record("TC-101", "FR-01 对话办理（正常）", "正常", "一句话完成信息收集并生成待确认计划",
           "POST /api/agent {text:去市一医院眼科复诊，给全医院/科室/日期/陪同/提醒/通知对象}",
           "200；state=REVIEW，plan 含医院/科室/日期/陪同/提醒/通知对象，token 非空",
           f"200；state={body.get('state')}，plan={json.dumps(plan, ensure_ascii=False)}，token={'有' if body.get('token') else '无'}",
           passed, elapsed)
    token = body.get("token")

    # TC-102 关键操作确认：REVIEW 阶段不得写入日程
    status, schedule, elapsed = client.call("GET", f"{BASE['agent']}/api/agent/schedule")
    passed = status == 200 and schedule == []
    record("TC-102", "NFR 关键操作确认机制", "确认机制", "未确认时不得产生任何办理结果",
           "REVIEW 后立即 GET /api/agent/schedule",
           "200；返回空数组（未确认不写入）",
           f"200；{json.dumps(schedule, ensure_ascii=False)}", passed, elapsed)

    # TC-103 异常：伪造确认令牌
    status, body, elapsed = client.call("POST", f"{BASE['agent']}/api/agent",
                                        {"confirm": str(uuid.uuid4())})
    passed = status == 200 and body.get("state") == "INVALID"
    record("TC-103", "NFR 关键操作确认机制（异常）", "异常", "伪造确认令牌被拒绝",
           "POST /api/agent {confirm:随机 UUID}",
           "200；state=INVALID，不产生办理结果",
           f"200；state={body.get('state')}，message={body.get('message')}", passed, elapsed)

    # TC-104 确认机制：修改计划后旧令牌立即失效
    status, body, elapsed = client.call("POST", f"{BASE['agent']}/api/agent", {"text": "修改计划"})
    edit_state = body.get("state")
    status2, body2, elapsed2 = client.call("POST", f"{BASE['agent']}/api/agent", {"confirm": token})
    passed = edit_state == "EDIT" and body2.get("state") == "INVALID"
    record("TC-104", "NFR 关键操作确认机制", "确认机制", "修改计划后原确认令牌失效",
           "REVIEW → {text:修改计划} → 用旧 token 确认",
           "先返回 EDIT；随后返回 INVALID，旧令牌不可复用",
           f"修改后 state={edit_state}；旧 token 确认 state={body2.get('state')}",
           passed, elapsed + elapsed2)

    # TC-105 正常：确认办理成功并写入日程
    status, review, _ = complete_review(client)
    token = review.get("token")
    status, body, elapsed = client.call("POST", f"{BASE['agent']}/api/agent", {"confirm": token})
    card = (body or {}).get("card") or {}
    status2, schedule, _ = client.call("GET", f"{BASE['agent']}/api/agent/schedule")
    passed = (
        status == 200
        and body.get("state") == "DONE"
        and card.get("plan", {}).get("department") == "眼科"
        and isinstance(schedule, list)
        and len(schedule) == 1
    )
    record("TC-105", "FR-03 确认办理（正常）", "正常", "确认后办理完成并写入当前会话日程",
           "REVIEW → POST {confirm:token} → GET /api/agent/schedule",
           "200；state=DONE 且返回复诊事项卡；日程新增 1 条",
           f"200；state={body.get('state')}，card.plan={json.dumps(card.get('plan'), ensure_ascii=False)}，日程 {len(schedule) if isinstance(schedule, list) else '?'} 条",
           passed, elapsed)

    # TC-106 幂等：同一令牌确认两次只办理一次（规范第 6 页示例场景）
    status, body, elapsed = client.call("POST", f"{BASE['agent']}/api/agent",
                                        {"confirm": token})
    status2, schedule, _ = client.call("GET", f"{BASE['agent']}/api/agent/schedule")
    passed = (
        status == 200
        and body.get("state") == "DONE"
        and isinstance(schedule, list)
        and len(schedule) == 1
    )
    record("TC-106", "NFR 重复提交幂等（正常）", "确认机制", "同一令牌确认两次只产生一次办理结果",
           "DONE 后用同一 token 再提交一次 POST /api/agent {confirm:token}",
           "200；仍返回 DONE 与同一张事项卡；日程条数不变（1 条）",
           f"{status}；state={body.get('state')}，日程 {len(schedule) if isinstance(schedule, list) else '?'} 条",
           passed, elapsed)

    # TC-107 异常：紧急词拦截
    emergency = Client("agent-emergency")
    status, body, elapsed = emergency.call("POST", f"{BASE['agent']}/api/agent", {"text": "我胸痛"})
    passed = status == 200 and body.get("state") == "STOP" and "急救" in (body.get("message") or "")
    record("TC-107", "FR-08 紧急求助（异常）", "异常", "出现紧急症状时暂停普通预约并提示求助",
           "POST /api/agent {text:我胸痛}",
           "200；state=STOP，提示立即联系急救，不返回计划与令牌",
           f"200；state={body.get('state')}，message={body.get('message')}", passed, elapsed)

    # TC-108 异常：超出服务边界
    boundary = Client("agent-boundary")
    status, body, elapsed = boundary.call("POST", f"{BASE['agent']}/api/agent", {"text": "吃什么药"})
    passed = status == 200 and body.get("state") == "BOUNDARY" and "医生" in (body.get("message") or "")
    record("TC-108", "FR-09 服务边界（异常）", "异常", "诊断用药类问题不进入预约流程",
           "POST /api/agent {text:吃什么药}",
           "200；state=BOUNDARY，引导咨询医生",
           f"200；state={body.get('state')}，message={body.get('message')}", passed, elapsed)

    # TC-109 异常：过去日期被要求重选
    past = Client("agent-past")
    status, body, elapsed = past.call(
        "POST", f"{BASE['agent']}/api/agent",
        {"text": "2020-01-01 去市一医院眼科，接受其他日期，不需要陪同，不需要提醒，不通知"},
    )
    passed = status == 200 and body.get("state") == "ASK" and "明天或之后" in (body.get("message") or "")
    record("TC-109", "FR-02 日期校验（异常）", "异常", "过去日期不予受理并要求重新选择",
           "POST /api/agent {text:2020-01-01 …}",
           "200；state=ASK，提示请选择明天或之后的日期",
           f"{status}；state={body.get('state')}，message={body.get('message')}", passed, elapsed)

    # TC-132 异常：当天无号源（模拟工具约定周日无号）
    no_slot = Client("agent-no-slot")
    status, body, elapsed = no_slot.call(
        "POST", f"{BASE['agent']}/api/agent",
        {"text": f"{NEXT_SUNDAY} 去市一医院眼科复诊，接受其他日期，需要陪同，需要提醒，通知女儿"},
    )
    message = body.get("message") or ""
    passed = status == 200 and body.get("state") == "ASK" and "没有号源" in message and "可改选" in message
    record("TC-132", "FR-03 无号源处理（异常）", "异常", "当天无号源时说明原因并推荐可改选日期",
           f"POST /api/agent {{text:{NEXT_SUNDAY}（周日）…接受其他日期}}",
           "200；state=ASK，提示「当天没有号源」并给出可改选日期，不生成令牌",
           f"{status}；state={body.get('state')}，message={message}", passed, elapsed)

    # TC-133 异常：与已有日程冲突（模拟工具约定周三冲突）
    conflict_agent = Client("agent-conflict")
    status, body, elapsed = conflict_agent.call(
        "POST", f"{BASE['agent']}/api/agent",
        {"text": f"{NEXT_WEDNESDAY} 去市一医院眼科复诊，接受其他日期，需要陪同，需要提醒，通知女儿"},
    )
    message = body.get("message") or ""
    passed = status == 200 and body.get("state") == "ASK" and "日程冲突" in message
    record("TC-133", "FR-11 日程冲突处理（异常）", "异常", "当天已有日程时提示冲突并推荐可改选日期",
           f"POST /api/agent {{text:{NEXT_WEDNESDAY}（周三）…}}",
           "200；state=ASK，提示「当天已有日程冲突」并给出可改选日期，不生成令牌",
           f"{status}；state={body.get('state')}，message={message}", passed, elapsed)

    # TC-110 访问权限：跨会话令牌不可用，且日程互不可见
    other = Client("agent-B")
    status, body, elapsed = other.call("POST", f"{BASE['agent']}/api/agent",
                                       {"confirm": review.get("token")})
    status2, other_schedule, _ = other.call("GET", f"{BASE['agent']}/api/agent/schedule")
    passed = (
        status == 200
        and body.get("state") == "INVALID"
        and isinstance(other_schedule, list)
        and other_schedule == []
    )
    record("TC-110", "NFR 访问权限-会话隔离", "权限", "他人会话无法使用本会话的确认令牌",
           "会话A 取得 token → 会话B 用该 token 确认，并查询自己的日程",
           "B 的确认返回 INVALID；B 的日程为空，看不到 A 的办理结果",
           f"B 确认 state={body.get('state')}；B 日程 {json.dumps(other_schedule, ensure_ascii=False)}",
           passed, elapsed)

    # TC-111 响应时间：对话接口
    samples = []
    timing = Client("agent-perf")
    for index in range(12):
        _, _, ms = timing.call("POST", f"{BASE['agent']}/api/agent", {"text": f"明天去市一医院眼科复诊"})
        samples.append(ms)
    samples.sort()
    p95 = samples[int(len(samples) * 0.95) - 1]
    average = statistics.mean(samples)
    passed = p95 < 800 and max(samples) < 1500
    record("TC-111", "NFR 响应时间", "性能", "对话接口 12 次采样响应时间达标",
           "连续 12 次 POST /api/agent，统计平均、P95、最大耗时",
           "P95 < 800ms 且最大 < 1500ms",
           f"平均 {average:.1f}ms，P95 {p95:.1f}ms，最大 {max(samples):.1f}ms",
           passed, sum(samples))


# ----------------------------------------------------------------------------
# 二、预约接口（18088）：查询、预约、重复预约、日期窗口、字段校验、取消恢复、响应时间
# ----------------------------------------------------------------------------
def slot_remaining(client, slot_id):
    status, body, _ = client.call("GET", f"{BASE['appointment']}/api/v1/slots/{slot_id}")
    data = (body or {}).get("data") or {}
    return status, data.get("remaining")


def test_appointment():
    client = Client("appointment")

    # TC-112 正常：医院、科室、号源查询
    status, body, elapsed = client.call(
        "GET", f"{BASE['appointment']}/api/v1/hospitals?includeDepartments=true")
    hospitals = ((body or {}).get("data") or {}).get("hospitals") or []
    status2, slots_body, elapsed2 = client.call(
        "GET", f"{BASE['appointment']}/api/v1/slots?hospitalId=H001&departmentId=D004&date={BOOKING_DATE}")
    slots = ((slots_body or {}).get("data") or {}).get("slots") or []
    passed = (
        status == 200 and body.get("success") is True and len(hospitals) >= 3
        and status2 == 200 and len(slots) >= 1
    )
    record("TC-112", "FR-01 号源查询（正常）", "正常", "按医院、科室、日期查询可预约时段",
           f"GET /api/v1/hospitals?includeDepartments=true；GET /api/v1/slots?hospitalId=H001&departmentId=D004&date={BOOKING_DATE}",
           "200；返回 3 家医院；眼科当日至少 1 个可约时段",
           f"200；医院 {len(hospitals)} 家；眼科时段 {len(slots)} 个",
           passed, elapsed + elapsed2)
    slot_id = slots[0]["slotId"]
    _, remaining_before = slot_remaining(client, slot_id)

    # TC-113 正常：预约成功并扣减余量
    patient, phone = unique_patient()
    booking = {
        "userId": patient, "patientName": "测试老人", "phone": phone,
        "hospitalId": "H001", "departmentId": "D004",
        "slotId": slot_id, "confirmId": f"CONF-{uuid.uuid4().hex[:12]}",
    }
    status, body, elapsed = client.call("POST", f"{BASE['appointment']}/api/v1/appointments", booking)
    appointment_no = (((body or {}).get("data") or {}).get("appointment") or {}).get("appointmentNo")
    _, remaining_after = slot_remaining(client, slot_id)
    passed = (
        status == 201 and body.get("success") is True and appointment_no
        and remaining_before is not None and remaining_after == remaining_before - 1
    )
    record("TC-113", "FR-02 预约办理（正常）", "正常", "预约成功并同步扣减号源余量",
           f"POST /api/v1/appointments {{slotId:{slot_id}, 新就诊人}}",
           "201；返回预约单号，号源余量减 1",
           f"{status}；预约单 {appointment_no}，余量 {remaining_before}→{remaining_after}",
           passed, elapsed)

    # TC-114 异常：同人同科室同日重复预约被拦截
    second_slot = slots[1]["slotId"] if len(slots) > 1 else slot_id
    duplicate = dict(booking)
    duplicate.update({"slotId": second_slot, "confirmId": f"CONF-{uuid.uuid4().hex[:12]}"})
    status, body, elapsed = client.call("POST", f"{BASE['appointment']}/api/v1/appointments", duplicate)
    passed = status == 409 and (body or {}).get("code") == "DUPLICATE_APPOINTMENT"
    record("TC-114", "FR-03 重复预约拦截（异常）", "异常", "同一就诊人同日同科室重复预约被拒绝",
           f"对已预约的就诊人再约同科室 {second_slot}（新确认编号）",
           "409；code=DUPLICATE_APPOINTMENT，返回已有预约单",
           f"{status}；code={(body or {}).get('code')}，message={(body or {}).get('message')}",
           passed, elapsed)

    # TC-115 异常：日期超出可预约窗口
    status, body, elapsed = client.call(
        "GET", f"{BASE['appointment']}/api/v1/slots?hospitalId=H001&departmentId=D004&date={FAR_DATE}")
    passed = status == 400 and (body or {}).get("code") == "DATE_OUT_OF_RANGE"
    record("TC-115", "FR-03 日期窗口校验（异常）", "异常", "超出 14 天窗口的日期被拒绝",
           f"GET /api/v1/slots?...&date={FAR_DATE}",
           "400；code=DATE_OUT_OF_RANGE，并给出可预约范围",
           f"{status}；code={(body or {}).get('code')}，message={(body or {}).get('message')}",
           passed, elapsed)

    # TC-116 异常：手机号格式非法
    patient2, _ = unique_patient()
    invalid = {
        "userId": patient2, "patientName": "测试老人", "phone": "12345",
        "hospitalId": "H001", "departmentId": "D004",
        "slotId": slot_id, "confirmId": f"CONF-{uuid.uuid4().hex[:12]}",
    }
    status, body, elapsed = client.call("POST", f"{BASE['appointment']}/api/v1/appointments", invalid)
    passed = status == 400 and (body or {}).get("code") == "VALIDATION_ERROR"
    record("TC-116", "FR-03 字段校验（异常）", "异常", "手机号格式非法时拒绝并提示字段",
           "POST /api/v1/appointments {phone:12345}",
           "400；code=VALIDATION_ERROR，指出 phone 字段",
           f"{status}；code={(body or {}).get('code')}，data={json.dumps((body or {}).get('data'), ensure_ascii=False)[:160]}",
           passed, elapsed)

    # TC-117 正常：取消后号源恢复
    _, remaining_after_book = slot_remaining(client, slot_id)
    status, body, elapsed = client.call(
        "POST", f"{BASE['appointment']}/api/v1/appointments/{appointment_no}/cancel",
        {"reason": "系统测试复测"})
    _, remaining_after_cancel = slot_remaining(client, slot_id)
    passed = (
        status == 200 and (body or {}).get("success") is True
        and remaining_after_cancel == remaining_after_book + 1
    )
    record("TC-117", "FR-02 取消与号源恢复（正常）", "正常", "取消预约后号源余量恢复并可再次预约",
           f"POST /api/v1/appointments/{appointment_no}/cancel {{reason:系统测试复测}}",
           "200；状态 CANCELLED，号源余量加 1",
           f"{status}；余量 {remaining_after_book}→{remaining_after_cancel}",
           passed, elapsed)

    # TC-118 响应时间：号源查询
    samples = []
    for _ in range(15):
        _, _, ms = client.call(
            "GET", f"{BASE['appointment']}/api/v1/slots?hospitalId=H001&departmentId=D004&date={BOOKING_DATE}")
        samples.append(ms)
    samples.sort()
    p95 = samples[int(len(samples) * 0.95) - 1]
    average = statistics.mean(samples)
    passed = p95 < 500 and max(samples) < 1000
    record("TC-118", "NFR 响应时间", "性能", "号源查询接口 15 次采样响应时间达标",
           "连续 15 次 GET /api/v1/slots，统计平均、P95、最大耗时",
           "P95 < 500ms 且最大 < 1000ms",
           f"平均 {average:.1f}ms，P95 {p95:.1f}ms，最大 {max(samples):.1f}ms",
           passed, sum(samples))


# ----------------------------------------------------------------------------
# 三、用户与家属权限（18089）：登录、错误口令、越权、未登录、停用账号、防护头
# ----------------------------------------------------------------------------
def test_user_permissions():
    owner = Client("user-001")

    # TC-119 正常：登录并读取本人资料
    status, body, elapsed = owner.call("POST", f"{BASE['user']}/api/v1/session",
                                       {"account": "u_demo_001", "password": "Demo-001!"}, GUARD)
    status2, profile, elapsed2 = owner.call("GET", f"{BASE['user']}/api/v1/family", headers=GUARD)
    families = profile if isinstance(profile, list) else []
    passed = (
        status == 200 and (body or {}).get("name") == "王秀兰"
        and status2 == 200 and len(families) == 2
        and all("*" in (item.get("phone") or "") for item in families)
    )
    record("TC-119", "FR-08 账号登录（正常）", "正常", "登录成功并读取本户家属（手机号脱敏）",
           "POST /api/v1/session {u_demo_001}；GET /api/v1/family",
           "200；姓名=王秀兰；家属 2 位，联系方式均脱敏",
           f"200；姓名={(body or {}).get('name')}，家属 {len(families)} 位，phone={[i.get('phone') for i in families]}",
           passed, elapsed + elapsed2)

    # TC-120 异常：错误口令
    attacker = Client("user-wrong-password")
    status, body, elapsed = attacker.call("POST", f"{BASE['user']}/api/v1/session",
                                          {"account": "u_demo_001", "password": "Wrong-000!"}, GUARD)
    passed = status == 401
    record("TC-120", "FR-08 登录鉴权（异常）", "异常", "错误口令登录失败且不下发会话",
           "POST /api/v1/session {u_demo_001, 错误口令}",
           "401；不返回用户资料、不下发可用会话",
           f"{status}；body={json.dumps(body, ensure_ascii=False)[:160]}，会话 cookie={attacker.cookie_value('SCUSERSESSION')}",
           passed, elapsed)

    # TC-121 异常：防护头缺失（防跨站写操作）
    no_guard = Client("user-no-guard")
    status, body, elapsed = no_guard.call("POST", f"{BASE['user']}/api/v1/session",
                                          {"account": "u_demo_001", "password": "Demo-001!"})
    passed = status == 403
    record("TC-121", "NFR 访问权限-写操作防护", "权限", "缺少防护头的写请求被拒绝",
           "POST /api/v1/session 不带 X-SilverCare 头",
           "403；拒绝执行并提示来源不受信任",
           f"{status}；body={json.dumps(body, ensure_ascii=False)[:160]}", passed, elapsed)

    # TC-122 访问权限：跨户越权读取他人家庭成员
    other = Client("user-002")
    other.call("POST", f"{BASE['user']}/api/v1/session",
               {"account": "u_demo_002", "password": "Demo-002!"}, GUARD)
    status, body, elapsed = other.call("GET", f"{BASE['user']}/api/v1/family/1", headers=GUARD)
    passed = status == 404 and "王晓晴" not in json.dumps(body, ensure_ascii=False)
    record("TC-122", "FR-08 访问权限-越权防护", "权限", "B 户无法读取 A 户的家属资料",
           "以 u_demo_002 登录后 GET /api/v1/family/1（属 u_demo_001）",
           "404；响应不包含 A 户家属姓名与联系方式",
           f"{status}；body={json.dumps(body, ensure_ascii=False)[:160]}", passed, elapsed)

    # TC-123 访问权限：未登录访问受保护资源
    anonymous = Client("user-anonymous")
    status, body, elapsed = anonymous.call("GET", f"{BASE['user']}/api/v1/family", headers=GUARD)
    passed = status == 401
    record("TC-123", "NFR 访问权限-未登录", "权限", "未登录不得读取家属列表",
           "GET /api/v1/family（无会话 cookie）",
           "401；提示请先登录",
           f"{status}；body={json.dumps(body, ensure_ascii=False)[:160]}", passed, elapsed)

    # TC-124 异常：停用账号无法登录
    disabled = Client("user-disabled")
    status, body, elapsed = disabled.call("POST", f"{BASE['user']}/api/v1/session",
                                          {"account": "u_demo_004", "password": "Demo-004!"}, GUARD)
    passed = status in (401, 403)
    record("TC-124", "FR-08 账号状态（异常）", "异常", "停用账号登录被拒绝",
           "POST /api/v1/session {u_demo_004, Demo-004!}",
           "401/403；提示账号不可用",
           f"{status}；body={json.dumps(body, ensure_ascii=False)[:160]}", passed, elapsed)

    return owner


# ----------------------------------------------------------------------------
# 四、复诊协同与家属通知（18090）：预览、冲突、未授权家属、确认令牌
# ----------------------------------------------------------------------------
def test_coordination(owner):
    user_session = owner.cookie_value("SCUSERSESSION")

    def coord_client(name, with_session=True):
        """每个协同用例使用独立浏览器会话；默认携带用户模块登录凭据以模拟同一位老人。"""
        instance = Client(name)
        if with_session and user_session:
            instance.set_cookie("SCUSERSESSION", user_session)
        return instance

    def coord_events(headers_client, day):
        """查询协同服务当日日程条数，用于核对「确认后新增」「重放不重复写入」。"""
        code, listed, _ = headers_client.call(
            "GET", f"{BASE['coord']}/api/coordination/schedule?day={day}")
        return len(listed) if code == 200 and isinstance(listed, list) else -1

    client = coord_client("coord-owner")

    plan = {
        "hospital": "市第一人民医院", "department": "眼科",
        "appointment": f"{TOMORROW}T14:30:00", "origin": "NORTH", "transport": "BUS",
        "remind": True, "accompany": True, "recipient": "女儿", "familyId": 1,
    }

    # TC-125 正常：已授权家属可预览
    status, body, elapsed = client.call("POST", f"{BASE['coord']}/api/coordination/preview", plan)
    travel = (body or {}).get("travel") or {}
    recipient = (body or {}).get("recipient") or {}
    passed = (
        status == 200 and body.get("state") == "REVIEW" and body.get("token")
        and travel.get("departure") and recipient.get("displayName") == "王晓晴"
        and "*" in (recipient.get("maskedContact") or "")
    )
    record("TC-125", "FR-11 协同预览（正常）", "正常", "已授权家属可生成出发时间、材料与通知预览",
           "POST /api/coordination/preview（带用户会话 cookie，familyId=1）",
           "200；state=REVIEW，返回出发时间、材料清单、脱敏家属信息与一次性令牌",
           f"200；state={body.get('state')}，出发={travel.get('departure')}，家属={recipient.get('displayName')}/{recipient.get('maskedContact')}",
           passed, elapsed)
    token = body.get("token")

    # TC-126 正常：有效令牌确认后写入日程、创建提醒并模拟通知家属
    # 注意：协同服务每次 preview 都会清除上一份待确认记录，因此确认用例紧跟预览执行。
    events_before = coord_events(client, BOOKING_DATE)
    status, body, elapsed = client.call("POST", f"{BASE['coord']}/api/coordination/confirm",
                                        {"token": token})
    card = (body or {}).get("card") or {}
    reminders = card.get("reminders") or []
    titles = [item.get("title") for item in reminders]
    events_after = coord_events(client, BOOKING_DATE)
    passed = (
        status == 200 and body.get("state") == "DONE"
        and card.get("reminder") == "CREATED"
        and card.get("notification") == "SENT"
        and len(reminders) == 2 and "出发提醒" in titles and "复诊提醒" in titles
        and events_after == events_before + 1
    )
    record("TC-126", "FR-11 确认办理（正常）", "正常", "确认后写入 1 条日程、创建 2 条提醒并通知已授权家属",
           "POST /api/coordination/confirm {有效 token}；再 GET /api/coordination/schedule?day=" + BOOKING_DATE,
           "200；state=DONE，提醒=CREATED 且为「出发提醒」「复诊提醒」2 条，通知=SENT，当日日程数 +1",
           f"{status}；state={body.get('state')}，提醒={card.get('reminder')}/{len(reminders)} 条 {titles}，"
           f"通知={card.get('notification')}，日程 {events_before}→{events_after}",
           passed, elapsed)

    # TC-127 幂等：同一令牌重复确认不重复写入
    status, body, elapsed = client.call("POST", f"{BASE['coord']}/api/coordination/confirm",
                                        {"token": token})
    card_again = (body or {}).get("card") or {}
    events_replay = coord_events(client, BOOKING_DATE)
    same_card = card_again == card
    passed = (
        status == 200 and body.get("state") == "DONE"
        and same_card
        and len(card_again.get("reminders") or []) == 2
        and events_replay == events_after
    )
    record("TC-127", "NFR 重复确认幂等", "确认机制", "同一令牌重复确认返回原卡片，日程与提醒不重复写入",
           "再次 POST /api/coordination/confirm {同一 token}；再 GET /api/coordination/schedule?day=" + BOOKING_DATE,
           "200；state=DONE，返回与原确认完全相同的 card（含 2 条提醒），当日日程数不变",
           f"{status}；state={body.get('state')}，卡片一致={same_card}，提醒 {len(card_again.get('reminders') or [])} 条，"
           f"日程 {events_after}→{events_replay}",
           passed, elapsed)

    # TC-128 异常：与既有日程冲突（独立会话，避免影响上面的确认流程）
    conflict_plan = dict(plan)
    conflict_plan["appointment"] = f"{TOMORROW}T09:30:00"
    conflict_plan["familyId"] = None
    conflict_plan["recipient"] = "无"
    conflict_client = coord_client("coord-conflict")
    status, body, elapsed = conflict_client.call(
        "POST", f"{BASE['coord']}/api/coordination/preview", conflict_plan)
    conflicts = (body or {}).get("conflicts") or []
    passed = status == 200 and body.get("state") == "CONFLICT" and conflicts and not body.get("token")
    record("TC-128", "FR-11 冲突检测（异常）", "异常", "与既有日程冲突时不生成确认令牌",
           f"POST preview {{appointment:{TOMORROW}T09:30}}（与 09:00-10:00 模拟日程冲突）",
           "200；state=CONFLICT，返回冲突事件与备选时间，token 为空",
           f"{status}；state={body.get('state')}，冲突 {len(conflicts)} 条，token={'有' if body.get('token') else '无'}",
           passed, elapsed)

    # TC-129 访问权限：未授权家属不可作为通知对象
    # 换到后天下午，避开上面已写入日程的明天时段，确保命中的是授权校验而非冲突校验
    unauthed = dict(plan)
    unauthed.update({"familyId": 2, "recipient": "儿子", "appointment": f"{DAY_AFTER}T14:30:00"})
    unauthed_client = coord_client("coord-unauthed")
    status, body, elapsed = unauthed_client.call(
        "POST", f"{BASE['coord']}/api/coordination/preview", unauthed)
    passed = status == 200 and body.get("state") == "ERROR" and not body.get("token")
    record("TC-129", "FR-08 家属通知授权（异常）", "权限", "未授权家属不能作为通知对象",
           "POST preview {familyId:2（未授权儿子）, recipient:儿子}",
           "200；state=ERROR，提示无法核实通知授权，不生成令牌",
           f"{status}；state={body.get('state')}，message={body.get('message')}", passed, elapsed)

    # TC-130 访问权限：缺少用户会话时无法核实授权
    anonymous_client = coord_client("coord-anonymous", with_session=False)
    anonymous_plan = dict(plan)
    anonymous_plan["appointment"] = f"{DAY_AFTER}T14:30:00"
    status, body, elapsed = anonymous_client.call(
        "POST", f"{BASE['coord']}/api/coordination/preview", anonymous_plan)
    passed = status == 200 and body.get("state") == "ERROR" and not body.get("token")
    record("TC-130", "NFR 访问权限-会话校验", "权限", "无用户会话时无法核实授权",
           "POST preview（不带 SCUSERSESSION cookie）",
           "200；state=ERROR，不生成确认令牌",
           f"{status}；state={body.get('state')}，message={body.get('message')}", passed, elapsed)

    # TC-131 关键操作确认：伪造令牌不能确认办理
    fake_client = coord_client("coord-fake-token")
    status, body, elapsed = fake_client.call("POST", f"{BASE['coord']}/api/coordination/confirm",
                                             {"token": str(uuid.uuid4())})
    passed = status == 200 and body.get("state") == "INVALID"
    record("TC-131", "NFR 关键操作确认机制", "确认机制", "协同办理必须携带有效令牌",
           "POST /api/coordination/confirm {随机 UUID}",
           "200；state=INVALID，不写入日程、不发送通知",
           f"{status}；state={body.get('state')}，message={body.get('message')}", passed, elapsed)


def write_reports():
    os.makedirs(OUT_DIR, exist_ok=True)
    csv_path = os.path.join(OUT_DIR, "results.csv")
    fields = ["用例编号", "需求/评分项", "类型", "用例名称", "输入与步骤", "预期结果",
              "实际结果", "结论", "执行人", "耗时(ms)", "证据定位"]
    with open(csv_path, "w", newline="", encoding="utf-8-sig") as handle:
        writer = csv.DictWriter(handle, fieldnames=fields)
        writer.writeheader()
        writer.writerows(RESULTS)

    total = len(RESULTS)
    passed = sum(1 for row in RESULTS if row["结论"] == "通过")
    failed = [row for row in RESULTS if row["结论"] != "通过"]
    kinds = {}
    for row in RESULTS:
        bucket = kinds.setdefault(row["类型"], [0, 0])
        bucket[0] += 1
        if row["结论"] == "通过":
            bucket[1] += 1

    md_path = os.path.join(OUT_DIR, "results.md")
    with open(md_path, "w", encoding="utf-8") as handle:
        handle.write("# 系统级自动化测试执行记录（脚本生成）\n\n")
        handle.write(f"- 执行时间：{datetime.datetime.now().strftime('%Y-%m-%d %H:%M:%S')}\n")
        handle.write(f"- 执行脚本：`tests/system/silvercare_system_test.py`\n")
        handle.write(f"- 用例总数 {total}，通过 {passed}，失败 {total - passed}，"
                     f"通过率 {passed / total * 100:.1f}%\n\n")
        handle.write("| 类型 | 用例数 | 通过 |\n| --- | --- | --- |\n")
        for kind, (count, ok) in sorted(kinds.items()):
            handle.write(f"| {kind} | {count} | {ok} |\n")
        handle.write("\n## 逐条结果\n\n")
        handle.write("| 用例编号 | 需求/评分项 | 类型 | 用例名称 | 预期结果 | 实际结果 | 结论 | 证据定位 |\n")
        handle.write("| --- | --- | --- | --- | --- | --- | --- | --- |\n")
        for row in RESULTS:
            handle.write(
                "| {用例编号} | {需求/评分项} | {类型} | {用例名称} | {预期结果} | {实际结果} | {结论} | {证据定位} |\n".format(**row))
        if failed:
            handle.write("\n## 失败用例\n\n")
            for row in failed:
                handle.write(f"- {row['用例编号']} {row['用例名称']}：{row['实际结果']}\n")

    print(f"\n用例 {total} 条，通过 {passed}，失败 {total - passed}")
    print(f"结果：{csv_path}\n      {md_path}\n日志：{LOG_PATH}")
    return total - passed


def main():
    os.makedirs(OUT_DIR, exist_ok=True)
    global LOG_FILE
    LOG_FILE = open(LOG_PATH, "w", encoding="utf-8")
    LOG_FILE.write(f"# 系统级测试原始日志 {datetime.datetime.now().isoformat()}\n")
    LOG_FILE.write(f"# 目标服务：{json.dumps(BASE, ensure_ascii=False)}\n")

    skip_perf = "--skip-perf" in sys.argv
    print("检查服务可用性 …")
    for name, url in BASE.items():
        try:
            urllib.request.urlopen(url, timeout=5)
            print(f"  {name:<12} {url}  可访问")
        except urllib.error.HTTPError:
            print(f"  {name:<12} {url}  可访问（返回非 2xx，属正常）")
        except Exception as error:
            print(f"  {name:<12} {url}  不可访问：{error}")
            print("请先启动四个服务后再执行本脚本。")
            return 2

    print("执行智能体链路用例 …")
    test_agent()
    print("执行预约接口用例 …")
    test_appointment()
    print("执行用户与权限用例 …")
    owner = test_user_permissions()
    print("执行协同与通知用例 …")
    test_coordination(owner)

    if skip_perf:
        for row in RESULTS:
            if row["类型"] == "性能":
                row["结论"] = "未执行"
                row["实际结果"] = "本次使用 --skip-perf 跳过性能采样"

    failed = write_reports()
    LOG_FILE.close()
    return 0 if failed == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
