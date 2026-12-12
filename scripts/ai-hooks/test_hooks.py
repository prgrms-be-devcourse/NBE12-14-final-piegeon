#!/usr/bin/env python3
"""Unit tests for AI harness hook scripts (guard.py & common.py)."""

from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

import common
import guard


class GuardShellCommandTest(unittest.TestCase):
    def test_blocks_force_push(self) -> None:
        reason, decision = guard.check_shell_command("git push --force origin feat/x", "feat/x")
        self.assertEqual(decision, "deny")
        self.assertIsNotNone(reason)

    def test_blocks_direct_commit_on_protected_branch(self) -> None:
        reason, decision = guard.check_shell_command("git commit -m 'test'", "dev")
        self.assertEqual(decision, "deny")
        self.assertIn("dev", reason or "")

        reason_main, decision_main = guard.check_shell_command("git push origin main", "feat/x")
        self.assertEqual(decision_main, "deny")
        self.assertIsNotNone(reason_main)

    def test_blocks_system_gradle_but_allows_gradlew(self) -> None:
        _, deny_decision = guard.check_shell_command("gradle test", "feat/x")
        self.assertEqual(deny_decision, "deny")

        _, allow_decision = guard.check_shell_command("./gradlew test", "feat/x")
        self.assertEqual(allow_decision, "allow")

    def test_asks_confirmation_for_destructive_commands(self) -> None:
        for cmd in ["rm -rf build", "git reset --hard HEAD~1", "docker compose down -v"]:
            _, decision = guard.check_shell_command(cmd, "feat/x")
            self.assertEqual(decision, "ask", f"Expected ask for {cmd}")

    def test_allows_normal_feature_branch_commands(self) -> None:
        _, decision = guard.check_shell_command("git commit -m 'feat: ok'", "feat/new-feature")
        self.assertEqual(decision, "allow")


class GuardFileEditTest(unittest.TestCase):
    def test_blocks_env_file_edit(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            _, decision = guard.check_file_edit(".env", Path(tmp))
            self.assertEqual(decision, "deny")


class StaticJavaRulesTest(unittest.TestCase):
    def test_detects_prohibited_patterns(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            entity_path = root / "backend/src/main/java/world/chakchak/domain/sample/entity/Foo.java"
            entity_path.parent.mkdir(parents=True)
            entity_path.write_text(
                "import com.fasterxml.jackson.databind.ObjectMapper;\n"
                "@Setter\n"
                "class Foo { Object x = LocalDateTime.now(); }\n",
                encoding="utf-8",
            )
            violations = common.scan_java_file_rules(
                root, "backend/src/main/java/world/chakchak/domain/sample/entity/Foo.java"
            )
            self.assertEqual(len(violations), 3)

    def test_allows_clock_injected_now(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            svc_path = root / "backend/src/main/java/world/chakchak/domain/sample/service/Bar.java"
            svc_path.parent.mkdir(parents=True)
            svc_path.write_text(
                "class Bar { Object x = LocalDateTime.now(clock); }\n",
                encoding="utf-8",
            )
            violations = common.scan_java_file_rules(
                root, "backend/src/main/java/world/chakchak/domain/sample/service/Bar.java"
            )
            self.assertEqual(violations, [])


if __name__ == "__main__":
    unittest.main()
