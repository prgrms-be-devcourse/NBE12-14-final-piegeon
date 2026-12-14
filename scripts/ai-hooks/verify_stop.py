#!/usr/bin/env python3
"""Stop hook (Balanced mode): enforces backend rules + spotlessCheck, logs ./gradlew build compliance."""

from __future__ import annotations

import json
import subprocess
import sys
from pathlib import Path

from common import (
    AUDIT_LOG_NAME,
    append_audit,
    detect_harness,
    extract_session_id,
    get_current_branch,
    get_repo_root,
    read_stdin_json,
    scan_added_diff_rules,
    scan_java_file_rules,
)


def get_changed_files(repo_root: Path) -> list[str]:
    res = subprocess.run(
        ["git", "status", "--porcelain"],
        cwd=repo_root,
        capture_output=True,
        text=True,
    )
    if res.returncode != 0:
        return []
    files: list[str] = []
    for line in res.stdout.splitlines():
        if len(line) < 4:
            continue
        status = line[:2]
        if "D" in status:
            continue
        path = line[3:].strip()
        if " -> " in path:
            path = path.split(" -> ", 1)[1].strip()
        files.append(path)
    return files


def check_build_ran_in_session(repo_root: Path, session_id: str) -> bool:
    log_path = repo_root / AUDIT_LOG_NAME
    if not log_path.is_file():
        return False
    try:
        lines = log_path.read_text(encoding="utf-8").splitlines()
    except OSError:
        return False

    ran_build = False
    for line in lines:
        try:
            item = json.loads(line)
        except json.JSONDecodeError:
            continue
        if item.get("sessionId") != session_id:
            continue
        if item.get("gradleAction") == "build" and item.get("ok"):
            ran_build = True
    return ran_build


def run_spotless_check(repo_root: Path) -> tuple[bool, str]:
    backend_dir = repo_root / "backend"
    gradlew = backend_dir / "gradlew"
    if not gradlew.is_file():
        return True, ""
    res = subprocess.run(
        ["./gradlew", "spotlessCheck", "--quiet"],
        cwd=backend_dir,
        capture_output=True,
        text=True,
        timeout=50,
    )
    if res.returncode == 0:
        return True, ""
    tail = (res.stderr or res.stdout or "").strip().splitlines()[-8:]
    return False, "\n".join(tail)


def emit_stop_block(harness: str, reason: str) -> None:
    if harness == "agy":
        print(json.dumps({"decision": "continue", "reason": reason}, ensure_ascii=False))
    else:
        print(json.dumps({"decision": "block", "reason": reason}, ensure_ascii=False))


def already_blocked_this_turn(repo_root: Path, session_id: str, turn_id: str) -> bool:
    if not turn_id:
        return False
    log_path = repo_root / AUDIT_LOG_NAME
    if not log_path.is_file():
        return False
    try:
        lines = log_path.read_text(encoding="utf-8").splitlines()
    except OSError:
        return False
    for line in lines:
        try:
            item = json.loads(line)
        except json.JSONDecodeError:
            continue
        if (
            item.get("event") == "StopVerify"
            and item.get("sessionId") == session_id
            and item.get("turnId") == turn_id
            and item.get("blocked")
        ):
            return True
    return False


def main() -> None:
    data = read_stdin_json()
    harness = detect_harness(data)

    # Prevent infinite Stop-hook loops across AGY, Claude Code, and Codex
    if data.get("continuationActive") or data.get("stop_hook_active"):
        print("{}")
        return

    repo_root = get_repo_root(data)
    session_id = extract_session_id(data, harness)
    turn_id = str(data.get("turn_id") or "")
    if already_blocked_this_turn(repo_root, session_id, turn_id):
        print("{}")
        return
    changed = get_changed_files(repo_root)
    backend_changed = [p for p in changed if p.startswith("backend/")]
    backend_java_changed = [p for p in backend_changed if p.endswith(".java")]

    if not backend_changed:
        print("{}")
        return

    violations: list[str] = []
    for rel_path in backend_java_changed:
        violations.extend(scan_java_file_rules(repo_root, rel_path))
        violations.extend(scan_added_diff_rules(repo_root, rel_path))

    spotless_ok = True
    spotless_err = ""
    if backend_java_changed or any(p.endswith((".kt", ".kts")) for p in backend_changed):
        try:
            spotless_ok, spotless_err = run_spotless_check(repo_root)
        except subprocess.TimeoutExpired:
            spotless_ok = True

    build_ran = check_build_ran_in_session(repo_root, session_id)
    blocked = bool(violations) or not spotless_ok

    append_audit(
        repo_root,
        {
            "event": "StopVerify",
            "harness": harness,
            "sessionId": session_id,
            "turnId": turn_id,
            "branch": get_current_branch(repo_root),
            "backendChangedCount": len(backend_changed),
            "ruleViolations": violations,
            "spotlessOk": spotless_ok,
            "gradleBuildRan": build_ran,
            "blocked": blocked,
        },
    )

    if blocked:
        parts: list[str] = ["[AI Harness 검증 실패] 아래 항목을 수정한 뒤 작업을 완료하세요:"]
        if violations:
            parts.append("- 프로젝트 규칙 위반:\n  " + "\n  ".join(violations[:10]))
        if not spotless_ok:
            parts.append(
                "- 코드 포맷 불일치: backend/ 에서 `./gradlew spotlessApply` 를 실행하세요."
                + (f"\n  {spotless_err}" if spotless_err else "")
            )
        if not build_ran:
            parts.append("- (참고) 아직 이번 세션에서 `./gradlew build`가 실행되지 않았습니다.")
        emit_stop_block(harness, "\n".join(parts))
        return

    print("{}")


if __name__ == "__main__":
    main()
