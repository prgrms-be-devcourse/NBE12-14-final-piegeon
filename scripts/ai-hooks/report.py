#!/usr/bin/env python3
"""Summarize AI rule compliance and monitoring metrics from .ai-audit.jsonl."""

from __future__ import annotations

import json
import sys
from collections import Counter, defaultdict
from pathlib import Path

from common import AUDIT_LOG_NAME


def main() -> None:
    repo_root = Path(__file__).resolve().parents[2]
    log_path = repo_root / AUDIT_LOG_NAME
    if not log_path.is_file():
        print(f"아직 수집된 로그가 없습니다: {log_path}")
        return

    events = []
    for line in log_path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line:
            continue
        try:
            events.append(json.loads(line))
        except json.JSONDecodeError:
            continue

    if not events:
        print("로그 파일이 비어 있습니다.")
        return

    harness_counts = Counter(e.get("harness", "unknown") for e in events if e.get("event") == "PostToolUse")
    guard_blocks = [e for e in events if e.get("event") == "PreToolUseGuard"]
    stop_checks = [e for e in events if e.get("event") == "StopVerify"]

    sessions: dict[str, dict] = defaultdict(lambda: {"rules_read": set(), "violations": 0, "builds": 0})
    for e in events:
        sid = e.get("sessionId", "unknown")
        if e.get("ruleDocRead"):
            sessions[sid]["rules_read"].add(e["ruleDocRead"])
        if e.get("ruleViolations"):
            sessions[sid]["violations"] += len(e["ruleViolations"])
        if e.get("gradleAction") == "build" and e.get("ok"):
            sessions[sid]["builds"] += 1

    print("=== AI Harness 모니터링 리포트 (NBE12-14-final-piegeon) ===")
    print(
        f"총 도구 실행 기록: {sum(harness_counts.values())}건 "
        f"(AGY: {harness_counts['agy']}, Claude Code: {harness_counts['claude']}, Codex: {harness_counts['codex']})"
    )
    print(f"관측된 세션 수: {len(sessions)}개")
    print(f"PreToolUse 차단/확인 요청: {len(guard_blocks)}건")
    for g in guard_blocks[-5:]:
        print(f"  - [{g.get('time')}] ({g.get('harness')}) {g.get('decision')}: {g.get('reason')}")

    if stop_checks:
        blocked_cnt = sum(1 for s in stop_checks if s.get("blocked"))
        build_ok_cnt = sum(1 for s in stop_checks if s.get("gradleBuildRan"))
        print(f"Stop 검증(backend 변경 턴): 총 {len(stop_checks)}회 | 위반 차단: {blocked_cnt}회 | ./gradlew build 실행: {build_ok_cnt}/{len(stop_checks)}회")

    rules_read_sessions = sum(1 for s in sessions.values() if s["rules_read"])
    print(f"규칙 문서(AGENTS.md / rules/*.md) 읽은 세션 비율: {rules_read_sessions}/{len(sessions)}")

    total_violations = sum(s["violations"] for s in sessions.values())
    print(f"누적 코드 규칙 위반 감지: {total_violations}건")


if __name__ == "__main__":
    main()
