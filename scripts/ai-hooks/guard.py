#!/usr/bin/env python3
"""PreToolUse hook: blocks forbidden git/gradle/migration actions defined in backend/AGENTS.md."""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path

from common import (
    EDIT_TOOL_NAMES,
    SHELL_TOOL_NAMES,
    append_audit,
    detect_harness,
    extract_command,
    extract_path,
    extract_session_id,
    extract_tool_info,
    get_current_branch,
    get_repo_root,
    is_git_tracked,
    read_stdin_json,
    to_repo_relative,
)

PROTECTED_BRANCHES = {"main", "dev"}
FLYWAY_FILE_RE = re.compile(r"^backend/src/main/resources/db/migration/V\d+__.*\.sql$")


def check_shell_command(cmd: str, branch: str) -> tuple[str | None, str]:
    """Return (reason, decision) where decision is 'deny' or 'ask'."""
    if not cmd:
        return None, "allow"

    if re.search(r"\bgit\s+push\b.*(\s--force(\s|$)|\s-f(\s|$)|\s--force-with-lease(\s|$))", cmd):
        return "force push는 금지되어 있습니다.", "deny"

    if branch in PROTECTED_BRANCHES and re.search(r"\bgit\s+(commit|push)\b", cmd):
        return f"보호 브랜치({branch})에 직접 commit/push 할 수 없습니다 (backend/AGENTS.md).", "deny"

    if re.search(r"\bgit\s+push\s+\S+\s+(main|dev)(\s|$|:)", cmd):
        return "main/dev 브랜치로 직접 push 할 수 없습니다 (backend/AGENTS.md).", "deny"

    # Match standalone `gradle` command invocations while allowing `./gradlew`
    if re.search(r"(^|[;&|\n]\s*)gradle(\s|$)", cmd):
        return "시스템 gradle 대신 ./gradlew 를 사용하세요 (backend/AGENTS.md).", "deny"

    if re.search(r"\brm\s+-rf\b|\bgit\s+reset\s+--hard\b|\bdocker\s+compose\s+down\s+-v\b", cmd):
        return "파괴적 명령 실행 전 사용자 확인이 필요합니다.", "ask"

    return None, "allow"


def check_file_edit(rel_path: str, repo_root: Path) -> tuple[str | None, str]:
    if not rel_path:
        return None, "allow"

    if FLYWAY_FILE_RE.match(rel_path) and is_git_tracked(repo_root, rel_path):
        return (
            f"이미 커밋된 Flyway 마이그레이션 파일({rel_path})은 수정할 수 없습니다. "
            "새 버전(V<번호>__<설명>.sql) 파일을 추가하세요 (backend/.claude/rules/db.md).",
            "deny",
        )

    if Path(rel_path).name == ".env":
        return ".env 파일은 AI가 직접 수정할 수 없습니다 (비밀값 보호: backend/AGENTS.md).", "deny"

    return None, "allow"


def emit_decision(harness: str, decision: str, reason: str | None) -> None:
    if harness == "agy":
        payload: dict[str, str] = {"decision": decision}
        if reason:
            payload["reason"] = reason
        print(json.dumps(payload, ensure_ascii=False))
        return

    # Claude Code & Codex CLI contract
    if decision == "deny" and reason:
        print(reason, file=sys.stderr)
        sys.exit(2)
    if decision == "ask" and reason:
        if harness == "codex":
            print(f"[확인 필요] {reason} 사용자에게 먼저 확인받은 뒤 실행하세요.", file=sys.stderr)
            sys.exit(2)
        print(
            json.dumps(
                {
                    "hookSpecificOutput": {
                        "hookEventName": "PreToolUse",
                        "permissionDecision": "ask",
                        "permissionDecisionReason": reason,
                    }
                },
                ensure_ascii=False,
            )
        )
        return
    print("{}")


def main() -> None:
    data = read_stdin_json()
    harness = detect_harness(data)
    repo_root = get_repo_root(data)
    branch = get_current_branch(repo_root)
    tool_name, args = extract_tool_info(data, harness)

    reason: str | None = None
    decision = "allow"
    target = ""

    if tool_name in SHELL_TOOL_NAMES:
        cmd = extract_command(args)
        target = cmd
        reason, decision = check_shell_command(cmd, branch)
    elif tool_name in EDIT_TOOL_NAMES:
        raw_path = extract_path(args)
        rel_path = to_repo_relative(raw_path, repo_root)
        target = rel_path
        reason, decision = check_file_edit(rel_path, repo_root)

    if decision != "allow":
        append_audit(
            repo_root,
            {
                "event": "PreToolUseGuard",
                "harness": harness,
                "sessionId": extract_session_id(data, harness),
                "branch": branch,
                "tool": tool_name,
                "target": target,
                "decision": decision,
                "reason": reason,
            },
        )

    emit_decision(harness, decision, reason)


if __name__ == "__main__":
    main()
