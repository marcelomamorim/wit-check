"""Generate JSON and PR-ready Markdown reports for CI/CD pipelines."""

from __future__ import annotations

import json
import os
from pathlib import Path

from wit_check import __version__
from wit_check.models import MethodReport


def write_reports(
    reports: list[MethodReport],
    output_dir: Path,
    strategy: str,
    provider: str,
    write_github_summary: bool = False,
) -> tuple[Path, Path]:
    """Write JSON report + Markdown PR comment and optionally append to GITHUB_STEP_SUMMARY."""
    output_dir.mkdir(parents=True, exist_ok=True)
    json_path = output_dir / "wit-check-report.json"
    md_path = output_dir / "wit-check-pr-comment.md"

    counts = {
        "total_methods": len(reports),
        "pass": sum(1 for r in reports if r.validation.get("status") == "PASS"),
        "compile_error": sum(1 for r in reports if r.validation.get("status") == "COMPILE_ERROR"),
        "test_fail": sum(1 for r in reports if r.validation.get("status") == "TEST_FAIL"),
        "timeout": sum(1 for r in reports if r.validation.get("status") == "TIMEOUT"),
        "skipped": sum(1 for r in reports if r.validation.get("status") == "SKIPPED"),
    }

    payload = {
        "tool": "wit-check",
        "version": __version__,
        "strategy": strategy,
        "provider": provider,
        "summary": counts,
        "methods": [r.to_dict() for r in reports],
    }
    json_path.write_text(json.dumps(payload, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")

    markdown = render_markdown(reports, counts, strategy, provider)
    md_path.write_text(markdown, encoding="utf-8")

    summary_file = os.environ.get("GITHUB_STEP_SUMMARY")
    if write_github_summary and summary_file:
        with Path(summary_file).open("a", encoding="utf-8") as fh:
            fh.write(markdown + "\n")

    return json_path, md_path


def render_markdown(
    reports: list[MethodReport],
    counts: dict[str, int],
    strategy: str,
    provider: str,
) -> str:
    lines = [
        "## WITCheck — Just-in-Time Exception Regression Report",
        "",
        f"- **Strategy:** `{strategy}` | **Provider:** `{provider}`",
        f"- **Changed methods analyzed:** `{counts['total_methods']}` "
        f"(PASS: `{counts['pass']}`, FAIL: `{counts['test_fail']}`, "
        f"COMPILE_ERROR: `{counts['compile_error']}`, SKIPPED: `{counts['skipped']}`)",
        "",
    ]

    if not reports:
        lines.append("_No changed Java methods with exceptional behavior were detected in this diff._")
        return "\n".join(lines) + "\n"

    lines += [
        "| Method | Exception Guards | Test Class | Validation |",
        "|---|---:|---|---|",
    ]
    for r in reports:
        status = r.validation.get("status", "SKIPPED")
        badge = {
            "PASS": "✅ PASS",
            "TEST_FAIL": "❌ TEST_FAIL",
            "COMPILE_ERROR": "⚠️ COMPILE_ERROR",
            "TIMEOUT": "⏱️ TIMEOUT",
            "SKIPPED": "⏭️ SKIPPED",
        }.get(status, status)
        lines.append(
            f"| `{r.qualified_name}` | {len(r.guards)} | `{r.generated_test_name}` | {badge} |"
        )

    lines.append("")
    for r in reports:
        lines.append(f"<details><summary><b>{r.qualified_name}</b> — WIT Context & Suggested Test</summary>")
        lines.append("")
        if r.wit_preconditions:
            lines.append("**Detected Exception Preconditions:**")
            for p in r.wit_preconditions:
                lines.append(f"- {p}")
            lines.append("")
        lines.append("**Suggested Regression Test:**")
        lines.append("```java")
        lines.append(r.generated_code)
        lines.append("```")
        if r.validation.get("compile_output") and r.validation.get("status") == "COMPILE_ERROR":
            lines.append("**Compiler Output:**")
            lines.append("```text")
            lines.append(r.validation["compile_output"][:800])
            lines.append("```")
        lines.append("</details>")
        lines.append("")

    return "\n".join(lines) + "\n"
