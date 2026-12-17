"""Unit and end-to-end tests for WITCheck."""

from __future__ import annotations

import json
from pathlib import Path
import tempfile
import unittest

from wit_check.cli import main
from wit_check.diff_parser import extract_methods_from_java, parse_unified_diff
from wit_check.prompts import build_prompt
from wit_check.wit_analyzer import analyze_method_exceptions

REPO_ROOT = Path(__file__).resolve().parent.parent
EXAMPLE_JAVA = REPO_ROOT / "examples" / "LinkPermissionDemo.java"


class TestWITCheck(unittest.TestCase):
    def test_parse_unified_diff(self) -> None:
        diff = (
            "diff --git a/src/Foo.java b/src/Foo.java\n"
            "--- a/src/Foo.java\n"
            "+++ b/src/Foo.java\n"
            "@@ -10,0 +11,3 @@\n"
            "+if (x == null) {\n"
            "+    throw new IllegalArgumentException();\n"
            "+}\n"
        )
        parsed = parse_unified_diff(diff)
        self.assertEqual(parsed, {"src/Foo.java": [11, 12, 13]})

    def test_extract_methods_and_guards(self) -> None:
        methods = extract_methods_from_java(EXAMPLE_JAVA)
        names = [m.method_name for m in methods]
        self.assertIn("LinkPermissionDemo", names)
        self.assertIn("checkName", names)
        self.assertIn("summary", names)

        ctor = next(m for m in methods if m.method_name == "LinkPermissionDemo")
        ctx = analyze_method_exceptions(ctor)
        self.assertTrue(ctx.has_exceptional_behavior)
        categories = {g.category for g in ctx.guards}
        self.assertIn("guarda_helper", categories)
        self.assertIn("guarda_athrow", categories)

        summary_method = next(m for m in methods if m.method_name == "summary")
        summary_ctx = analyze_method_exceptions(summary_method)
        self.assertFalse(summary_ctx.has_exceptional_behavior)

    def test_prompt_strategies(self) -> None:
        methods = extract_methods_from_java(EXAMPLE_JAVA)
        ctor = next(m for m in methods if m.method_name == "LinkPermissionDemo")
        ctx = analyze_method_exceptions(ctor)

        p_base = build_prompt(ctx, strategy="baseline")
        p_wit = build_prompt(ctx, strategy="wit")
        p_hyb = build_prompt(ctx, strategy="hybrid")

        self.assertNotIn("WIT Exception-Precondition Context", p_base)
        self.assertIn("WIT Exception-Precondition Context", p_wit)
        self.assertIn("Avoid early-exit blindness", p_hyb)

    def test_cli_end_to_end_dry_run_and_validation(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            out_dir = Path(tmp) / "out"
            rc = main(
                [
                    "--repo",
                    str(REPO_ROOT),
                    "--files",
                    "examples/LinkPermissionDemo.java",
                    "--strategy",
                    "hybrid",
                    "--provider",
                    "dry-run",
                    "--only-exceptional",
                    "--validate",
                    "--fail-on-invalid",
                    "--output-dir",
                    str(out_dir),
                ]
            )
            self.assertEqual(rc, 0)
            report = json.loads((out_dir / "wit-check-report.json").read_text(encoding="utf-8"))
            self.assertEqual(report["summary"]["total_methods"], 2)
            self.assertEqual(report["summary"]["pass"], 2)
            md = (out_dir / "wit-check-pr-comment.md").read_text(encoding="utf-8")
            self.assertIn("WITCheck", md)
            self.assertIn("demo.LinkPermissionDemo.LinkPermissionDemo", md)


if __name__ == "__main__":
    unittest.main()
