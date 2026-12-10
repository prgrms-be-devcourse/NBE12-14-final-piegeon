#!/usr/bin/env python3
"""PostToolUse hook: records all AI tool executions and rule-compliance signals."""

from __future__ import annotations

import json
import re
import sys

from common import (
    EDIT_TOOL_NAMES,
    READ_TOOL_NAMES,
    RULE_DOC_MARKERS,
    SHELL_TOOL_NAMES,
    append_audit,
    detect_harness,
    extract_command,
    extract_path,
    extract_session_id,
    extract_tool_info,
    get_current_branch,
    get_repo_root,
    read_stdin_json,
    scan_java_file_rules,
    to_repo_relative,
)


def main() -> None:
    data = read_stdin_json()
    harness = detect_harness(data)
    repo_root = get_repo_root(data)
    tool_name, args = extract_tool_info(data, harness)
    raw_path = extract_path(args)
    rel_path = to_repo_relative(raw_path, repo_root) if raw_path else ""
    cmd = extract_command(args)
    error = data.get("error")

    record: dict = {
        "event": "PostToolUse",
        "harness": harness,
        "sessionId": extract_session_id(data, harness),
        "branch": get_current_branch(repo_root),
        "tool": tool_name,
        "target": rel_path or cmd,
        "ok": not bool(error),
    }
    if error:
        record["error"] = str(error)[:300]

    if tool_name in READ_TOOL_NAMES and rel_path:
        for marker in RULE_DOC_MARKERS:
            if rel_path.endswith(marker):
                record["ruleDocRead"] = marker
                break

    if tool_name in SHELL_TOOL_NAMES and cmd:
        if re.search(r"\./gradlew\b.*\bbuild\b", cmd):
            record["gradleAction"] = "build"
        elif re.search(r"\./gradlew\b.*\btest\b", cmd):
            record["gradleAction"] = "test"
        elif re.search(r"\./gradlew\b.*\bspotless(Apply|Check)\b", cmd):
            record["gradleAction"] = "spotless"

    if tool_name in EDIT_TOOL_NAMES and rel_path:
        violations = scan_java_file_rules(repo_root, rel_path)
        if violations:
            record["ruleViolations"] = violations

    append_audit(repo_root, record)
    print("{}")


if __name__ == "__main__":
    main()
