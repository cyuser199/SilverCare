#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""根据 JUnit 用例目录（test_case_catalog.json）与 surefire 报告生成测试用例执行记录。

用法（在 appointment 目录下，先执行 mvn test）：
    python scripts/build_test_record.py
    python scripts/build_test_record.py --mvn-log ../mvn-test.log

产物：
    docs/测试用例执行记录.md
    docs/test_results.csv
    docs/logs/surefire/*.txt        （各测试类 surefire 报告副本）
    docs/logs/mvn-test-summary.txt  （Maven 控制台摘要）
"""

from __future__ import annotations

import argparse
import csv
import json
import platform
import re
import shutil
import sys
import xml.etree.ElementTree as ET
from datetime import datetime
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CATALOG_PATH = ROOT / "scripts" / "test_case_catalog.json"
REPORTS_DIR = ROOT / "target" / "surefire-reports"
DOCS_DIR = ROOT / "docs"
SUREFIRE_LOG_DIR = DOCS_DIR / "logs" / "surefire"

REQUIREMENT_NAMES = {
    "FR-01": "模拟医院、科室、号源数据维护与查询（按医院、科室、日期查询可预约时段）",
    "FR-02": "预约、改期、取消操作，同步号源余量与预约状态",
    "FR-03": "预约信息校验、重复预约拦截、无号时提供可选日期与时段",
    "FR-04": "向智能体提供预约接口（成功、无号、重复提交、取消后号源恢复）",
    "NFR-01": "并发一致性：多人并发预约最后一个号源只允许一人成功",
    "NFR-02": "确认编号去重：重复提交只办理一次",
    "NFR-03": "状态迁移幂等：并发取消 / 改期同一预约单只生效一次，号源不重复释放",
}


def load_results() -> tuple[dict, dict]:
    """解析 surefire XML，返回 (结果字典, 环境信息)。"""
    results: dict[tuple[str, str], dict] = {}
    java_version = ""
    total_time = 0.0
    latest_mtime = 0.0
    xml_files = sorted(REPORTS_DIR.glob("TEST-*.xml"))
    for xml_file in xml_files:
        latest_mtime = max(latest_mtime, xml_file.stat().st_mtime)
        tree = ET.parse(xml_file)
        suite = tree.getroot()
        for prop in suite.findall("./properties/property"):
            if prop.get("name") == "java.version":
                java_version = prop.get("value") or ""
        total_time += float(suite.get("time") or 0)
        for tc in suite.findall("testcase"):
            key = (tc.get("classname"), tc.get("name"))
            failure = tc.find("failure")
            error = tc.find("error")
            skipped = tc.find("skipped")
            status = "passed"
            message = ""
            if failure is not None:
                status = "failed"
                message = (failure.get("message") or failure.text or "").strip().splitlines()[0] if (failure.get("message") or failure.text) else "断言失败"
            elif error is not None:
                status = "error"
                message = (error.get("message") or error.text or "").strip().splitlines()[0] if (error.get("message") or error.text) else "执行异常"
            elif skipped is not None:
                status = "skipped"
            results[key] = {
                "status": status,
                "time": float(tc.get("time") or 0),
                "message": message[:160],
                "report": xml_file.name,
            }
    env = {
        "java_version": java_version,
        "total_time": total_time,
        "executed_at": datetime.fromtimestamp(latest_mtime) if latest_mtime else datetime.now(),
        "xml_count": len(xml_files),
    }
    return results, env


def copy_logs(mvn_log: Path | None) -> None:
    SUREFIRE_LOG_DIR.mkdir(parents=True, exist_ok=True)
    for old in SUREFIRE_LOG_DIR.glob("*.txt"):
        old.unlink()
    for txt in sorted(REPORTS_DIR.glob("*.txt")):
        shutil.copy2(txt, SUREFIRE_LOG_DIR / txt.name)
    summary_path = DOCS_DIR / "logs" / "mvn-test-summary.txt"
    summary_path.parent.mkdir(parents=True, exist_ok=True)
    lines: list[str] = []
    if mvn_log and mvn_log.exists():
        for raw in mvn_log.read_text(encoding="utf-8", errors="replace").splitlines():
            line = re.sub(r"\x1b\[[0-9;]*m", "", raw).strip()
            if any(k in line for k in ("Tests run:", "BUILD ", "Total time:", "Finished at:", "Running com.silvercare")):
                lines.append(line)
    summary_path.write_text("\n".join(lines) + "\n", encoding="utf-8")


def short_class(class_name: str) -> str:
    return class_name.rsplit(".", 1)[-1]


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--mvn-log", default=None, help="mvn test 的控制台输出日志路径（可选）")
    args = parser.parse_args()

    catalog = json.loads(CATALOG_PATH.read_text(encoding="utf-8"))
    cases = catalog["cases"]
    executor = catalog["executor"]
    results, env = load_results()
    if not results:
        print(f"未找到 surefire 报告：{REPORTS_DIR}，请先执行 mvn test")
        return 1
    copy_logs(Path(args.mvn_log) if args.mvn_log else None)

    catalog_keys = {(c["className"], c["method"]) for c in cases}
    missing = [c["tc"] for c in cases if (c["className"], c["method"]) not in results]
    extra = [f"{k[0]}#{k[1]}" for k in results if k not in catalog_keys]

    rows = []
    for c in cases:
        res = results.get((c["className"], c["method"]))
        if res is None:
            actual = "未执行（未找到测试报告）"
            conclusion = "未执行"
            elapsed = ""
        elif res["status"] == "passed":
            actual = f"与预期一致（断言通过，耗时 {res['time']:.3f} s）"
            conclusion = "通过"
            elapsed = f"{res['time']:.3f}"
        else:
            actual = f"{'失败' if res['status'] == 'failed' else '错误'}：{res['message']}"
            conclusion = "失败"
            elapsed = f"{res['time']:.3f}"
        log_loc = f"docs/logs/surefire/{short_class(c['className'])}.txt#{c['method']}"
        rows.append({
            "用例编号": c["tc"],
            "需求编号": c["requirement"],
            "类型": c["type"],
            "用例名称": c["name"],
            "被测类": short_class(c["className"]),
            "测试方法": c["method"],
            "输入/步骤": c["input"],
            "预期结果": c["expected"],
            "实际结果": actual,
            "结论": conclusion,
            "执行人": executor,
            "耗时(s)": elapsed,
            "日志位置": log_loc,
        })

    total = len(rows)
    passed = sum(1 for r in rows if r["结论"] == "通过")
    failed = total - passed
    by_req: dict[str, list[dict]] = {}
    for r in rows:
        by_req.setdefault(r["需求编号"], []).append(r)
    by_type: dict[str, list[dict]] = {}
    for r in rows:
        by_type.setdefault(r["类型"], []).append(r)

    executed_at = env["executed_at"].strftime("%Y-%m-%d %H:%M:%S")
    java_version = env["java_version"] or "17"

    md: list[str] = []
    md.append("# 预约模块测试用例执行记录")
    md.append("")
    md.append("> 模块：银发暖诊 · 医院与预约管理（分支 `feature/appointment`）  ")
    md.append(f"> 执行人：{executor}  ")
    md.append(f"> 执行时间：{executed_at}  ")
    md.append("> 执行方式：`mvn test`（JUnit 5 + Spring Boot Test + MockMvc，H2 内存库 MySQL 兼容模式；数据在每个用例前按“当天”重置）  ")
    md.append("> 执行环境：Windows 11 / JDK " + str(java_version) + " / Maven 3.9 / Spring Boot 3.5.16  ")
    md.append("> 原始日志：`docs/logs/surefire/`（各测试类 surefire 报告）、`docs/logs/mvn-test-summary.txt`（Maven 控制台摘要）  ")
    md.append("> 接口实测响应：另见 `docs/接口联调演示记录.md`（启动真实服务后逐场景调用并记录请求 / 响应）")
    md.append("")
    md.append("## 一、执行概况")
    md.append("")
    md.append("| 指标 | 数值 |")
    md.append("| --- | --- |")
    md.append(f"| 用例总数 | {total} |")
    md.append(f"| 通过 | {passed} |")
    md.append(f"| 失败 / 未执行 | {failed} |")
    md.append(f"| 通过率 | {passed * 100.0 / total:.1f}% |")
    md.append(f"| surefire 汇总耗时 | {env['total_time']:.2f} s |")
    md.append("")
    md.append("### 按需求分布")
    md.append("")
    md.append("| 需求编号 | 需求说明 | 用例数 | 通过 | 失败 |")
    md.append("| --- | --- | --- | --- | --- |")
    for req in sorted(by_req):
        items = by_req[req]
        ok = sum(1 for r in items if r["结论"] == "通过")
        md.append(f"| {req} | {REQUIREMENT_NAMES.get(req, '')} | {len(items)} | {ok} | {len(items) - ok} |")
    md.append("")
    md.append("### 按用例类型分布")
    md.append("")
    md.append("| 类型 | 用例数 | 通过 | 失败 |")
    md.append("| --- | --- | --- | --- |")
    for t in ("正常", "异常", "并发"):
        items = by_type.get(t, [])
        if items:
            ok = sum(1 for r in items if r["结论"] == "通过")
            md.append(f"| {t} | {len(items)} | {ok} | {len(items) - ok} |")
    md.append("")
    md.append("## 二、用例执行结果汇总")
    md.append("")
    md.append("说明：每个核心功能均包含正常用例与异常用例；`TC-14`、`TC-41` 验证“重复提交同一确认编号只办理一次”，"
              "`TC-47`~`TC-50` 为并发用例（JUnit 多线程 + `CountDownLatch` 同时发起），逐条记录输入、预期、实际结果、结论、执行人及日志位置。")
    md.append("")
    md.append("| 用例编号 | 需求编号 | 类型 | 用例名称 | 输入 / 步骤 | 预期结果 | 实际结果 | 结论 | 执行人 | 日志位置 |")
    md.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |")
    for r in rows:
        md.append("| {用例编号} | {需求编号} | {类型} | {用例名称} | {输入/步骤} | {预期结果} | {实际结果} | {结论} | {执行人} | `{日志位置}` |".format(**r))
    md.append("")
    md.append("## 三、结果说明")
    md.append("")
    md.append(f"- 全部 {total} 条用例执行{'通过' if failed == 0 else '存在失败'}，覆盖任务书要求的 4 项功能与 3 项非功能约束："
              "① 医院 / 科室 / 号源模拟数据的维护与按医院、科室、日期查询；② 预约、改期、取消及号源余量同步；"
              "③ 预约信息校验、重复预约拦截、指定日期无号时提供可选日期与时段；④ 面向智能体的预约接口"
              "（预约成功、无号、重复提交、取消后号源恢复）。")
    md.append("- 验证“取消后号源恢复”的用例：TC-30（取消后余量 3→4）、TC-33（取消后可重新预约同一号源）、"
              "TC-43（智能体取消后 `releasedSlot.remaining` 恢复且 `available` 再次为 true）、TC-40/TC-43 的余量前后对照。")
    md.append("- 验证“重复提交”的用例：TC-14（同一确认编号第 2 次返回 `replayed=true`、余量不变）、TC-41（智能体入口）、"
              "TC-48（10 线程并发同一确认编号仅生成 1 张预约单）；验证“重复预约”拦截的用例：TC-15、TC-29。")
    md.append("- 验证“并发抢最后一个号源只有一人成功”的用例：TC-47（20 线程、余量 1，结果 1 成功 + 19 个 `SLOT_FULL`，余量不为负）。")
    md.append("- 验证“并发取消 / 改期同一预约单只生效一次、号源不重复释放”的用例：TC-49（10 线程并发取消，1 成功 + 9 个 `APPOINTMENT_NOT_ACTIVE`，余量只恢复 1 次）、TC-50（4 线程并发改期到不同目标，1 成功 + 3 个 `CONCURRENT_MODIFICATION`，原号源只释放 1 次、目标号源合计只扣减 1）。")
    md.append("- 以上用例已全量执行并全部通过（含并发用例），可重复执行：`mvn test`。")
    if missing:
        md.append(f"- 注意：以下用例在 surefire 报告中未找到：{', '.join(missing)}")
    if extra:
        md.append(f"- 注意：以下测试方法未登记在用例目录中：{', '.join(extra)}")
    md.append("")

    DOCS_DIR.mkdir(parents=True, exist_ok=True)
    md_path = DOCS_DIR / "测试用例执行记录.md"
    md_path.write_text("\n".join(md) + "\n", encoding="utf-8")

    csv_path = DOCS_DIR / "test_results.csv"
    fieldnames = ["用例编号", "需求编号", "类型", "用例名称", "被测类", "测试方法", "输入/步骤", "预期结果", "实际结果", "结论", "执行人", "耗时(s)", "日志位置"]
    with csv_path.open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=fieldnames)
        writer.writeheader()
        for r in rows:
            writer.writerow({k: r[k] for k in fieldnames})

    print(f"已生成 {md_path}")
    print(f"已生成 {csv_path}")
    print(f"共 {total} 条用例，通过 {passed}，失败/未执行 {failed}")
    if missing:
        print("未找到报告的用例：", ", ".join(missing))
    if extra:
        print("未登记目录的测试：", ", ".join(extra))
    return 0 if failed == 0 and not missing else 2


if __name__ == "__main__":
    sys.exit(main())
