#!/usr/bin/env python3
"""Shared utilities for AGY (Antigravity), Claude Code, and Codex CLI harness hooks."""

from __future__ import annotations

import json
import os
import re
import subprocess
import sys
from datetime import datetime
from pathlib import Path
from typing import Any

AUDIT_LOG_NAME = ".ai-audit.jsonl"

RULE_DOC_MARKERS = (
    "backend/AGENTS.md",
    "backend/CLAUDE.md",
    "backend/.claude/rules/code.md",
    "backend/.claude/rules/api.md",
    "backend/.claude/rules/db.md",
    "backend/.claude/rules/test.md",
)

EDIT_TOOL_NAMES = {
    "edit_file",
    "write_file",
    "replace_file_content",
    "multi_replace_file_content",
    "write_to_file",
    "Edit",
    "Write",
    "MultiEdit",
    "NotebookEdit",
    "apply_patch",
}

READ_TOOL_NAMES = {
    "read_file",
    "view_file",
    "Read",
}

SHELL_TOOL_NAMES = {
    "run_command",
    "Bash",
    "shell",
}


def read_stdin_json() -> dict[str, Any]:
    raw = sys.stdin.read().strip()
    if not raw:
        return {}
    try:
        parsed = json.loads(raw)
        return parsed if isinstance(parsed, dict) else {}
    except json.JSONDecodeError:
        return {}


def detect_harness(data: dict[str, Any]) -> str:
    if "--harness" in sys.argv:
        idx = sys.argv.index("--harness")
        if idx + 1 < len(sys.argv):
            return sys.argv[idx + 1]
    if "hookEventName" in data or "toolCall" in data or "conversationId" in data:
        return "agy"
    if "turn_id" in data:
        return "codex"
    return "claude"


def get_repo_root(data: dict[str, Any]) -> Path:
    cwd = data.get("cwd")
    if cwd and os.path.isdir(cwd):
        res = subprocess.run(
            ["git", "rev-parse", "--show-toplevel"],
            cwd=cwd,
            capture_output=True,
            text=True,
        )
        if res.returncode == 0 and res.stdout.strip():
            return Path(res.stdout.strip())
    return Path(__file__).resolve().parents[2]


def get_current_branch(repo_root: Path) -> str:
    res = subprocess.run(
        ["git", "rev-parse", "--abbrev-ref", "HEAD"],
        cwd=repo_root,
        capture_output=True,
        text=True,
    )
    return res.stdout.strip() if res.returncode == 0 else ""


def extract_tool_info(data: dict[str, Any], harness: str) -> tuple[str, dict[str, Any]]:
    if harness == "agy":
        tool_call = data.get("toolCall") or {}
        name = str(tool_call.get("name") or "")
        args = tool_call.get("args") or {}
        return name, args if isinstance(args, dict) else {}
    name = str(data.get("tool_name") or "")
    args = data.get("tool_input") or {}
    return name, args if isinstance(args, dict) else {}


def extract_path(args: dict[str, Any]) -> str:
    for key in ("Path", "TargetFile", "file_path", "path", "notebook_path"):
        val = args.get(key)
        if val:
            return str(val)
    return ""


def extract_command(args: dict[str, Any]) -> str:
    for key in ("CommandLine", "command"):
        val = args.get(key)
        if val:
            return str(val)
    return ""


def extract_session_id(data: dict[str, Any], harness: str) -> str:
    if harness == "agy":
        return str(data.get("conversationId") or "unknown")
    return str(data.get("session_id") or "unknown")


def to_repo_relative(path_str: str, repo_root: Path) -> str:
    if not path_str:
        return ""
    try:
        resolved = Path(path_str).resolve()
        return resolved.relative_to(repo_root.resolve()).as_posix()
    except ValueError:
        return path_str.replace("\\", "/")


def append_audit(repo_root: Path, record: dict[str, Any]) -> None:
    record.setdefault("time", datetime.now().isoformat(timespec="seconds"))
    log_path = repo_root / AUDIT_LOG_NAME
    try:
        with open(log_path, "a", encoding="utf-8") as f:
            f.write(json.dumps(record, ensure_ascii=False) + "\n")
    except OSError:
        pass


def is_git_tracked(repo_root: Path, rel_path: str) -> bool:
    if not rel_path:
        return False
    res = subprocess.run(
        ["git", "ls-files", "--error-unmatch", rel_path],
        cwd=repo_root,
        capture_output=True,
        text=True,
    )
    return res.returncode == 0


def scan_java_file_rules(repo_root: Path, rel_path: str) -> list[str]:
    """Check deterministic backend/.claude/rules/{code,api}.md rules on a Java file."""
    if not rel_path.startswith("backend/src/main/java/") or not rel_path.endswith(".java"):
        return []

    full_path = repo_root / rel_path
    if not full_path.is_file():
        return []

    try:
        lines = full_path.read_text(encoding="utf-8").splitlines()
    except OSError:
        return []

    violations: list[str] = []
    is_entity = "/entity/" in rel_path
    is_service = "/service/" in rel_path
    is_controller = "/controller/" in rel_path
    is_global = "/global/" in rel_path

    for idx, line in enumerate(lines, start=1):
        stripped = line.strip()
        if stripped.startswith("//") or stripped.startswith("*"):
            continue

        if re.search(r"\bLocalDateTime\.now\(\s*\)", line):
            violations.append(f"{rel_path}:{idx} — LocalDateTime.now() 금지 (Clock 주입 사용: code.md)")

        if "import com.fasterxml.jackson.databind" in line:
            violations.append(f"{rel_path}:{idx} — Jackson 2 databind import 금지 (tools.jackson.* 사용: code.md)")

        if is_entity and re.search(r"@(Setter|Data)\b", line):
            violations.append(f"{rel_path}:{idx} — 엔티티에 @Setter/@Data 사용 금지 (code.md)")

        if is_service and re.search(r"\b(HttpServletRequest|HttpSession|SecurityContextHolder)\b", line):
            violations.append(f"{rel_path}:{idx} — service에서 Servlet/SecurityContext 직접 사용 금지 (code.md)")

        if is_controller and re.search(r"@ResponseStatus\b", line):
            violations.append(f"{rel_path}:{idx} — controller에 @ResponseStatus 금지 (ResponseEntity 사용: api.md)")

        if is_global and "import world.chakchak.domain." in line:
            violations.append(f"{rel_path}:{idx} — global 패키지에서 domain import 금지 (code.md)")

    return violations


def scan_added_diff_rules(repo_root: Path, rel_path: str) -> list[str]:
    """Check rules that should only flag newly added lines (e.g., spec-ID comments)."""
    if not rel_path.startswith("backend/src/main/java/") or not rel_path.endswith(".java"):
        return []

    res = subprocess.run(
        ["git", "diff", "-U0", "--", rel_path],
        cwd=repo_root,
        capture_output=True,
        text=True,
    )
    if res.returncode != 0:
        return []

    violations: list[str] = []
    spec_comment_re = re.compile(r"//.*\b[A-Z]{1,3}-\d{2,3}\b")
    for line in res.stdout.splitlines():
        if line.startswith("+++") or not line.startswith("+"):
            continue
        added = line[1:]
        if spec_comment_re.search(added):
            violations.append(f"{rel_path} — 주석에 명세 번호(예: P-01, B-02) 기재 금지 (code.md): {added.strip()}")
            break
    return violations
