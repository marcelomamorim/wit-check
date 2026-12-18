"""Command-line interface for WITCheck (local CLI and CI/CD pipelines)."""

from __future__ import annotations

import argparse
from dataclasses import asdict
from pathlib import Path
import sys

from wit_check import __version__
from wit_check.diff_parser import extract_methods_from_java, get_changed_java_lines
from wit_check.llm_client import generate_test_response
from wit_check.models import ChangedMethod, MethodReport, ValidationResult
from wit_check.prompts import STRATEGIES, build_prompt
from wit_check.reporter import write_reports
from wit_check.validator import extract_java_code, validate_standalone_java
from wit_check.wit_analyzer import analyze_method_exceptions, load_wit_json


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="wit-check",
        description="Just-in-Time Exception Regression Test Generation for Pull Requests.",
    )
    parser.add_argument("--version", action="version", version=f"wit-check {__version__}")
    parser.add_argument("--repo", type=Path, default=Path("."), help="Repository root directory.")
    parser.add_argument("--base", default=None, help="Base git ref for PR diff (e.g. origin/main).")
    parser.add_argument("--head", default="HEAD", help="Head git ref (default: HEAD).")
    parser.add_argument(
        "--files",
        nargs="*",
        default=None,
        help="Explicit Java files to analyze instead of git diff.",
    )
    parser.add_argument(
        "--wit-json",
        type=Path,
        default=None,
        help="Optional external WIT static analysis JSON file.",
    )
    parser.add_argument(
        "--strategy",
        choices=STRATEGIES,
        default="hybrid",
        help="Prompt strategy: wit, baseline, or hybrid (default: hybrid).",
    )
    parser.add_argument(
        "--framework",
        choices=("standalone", "junit5"),
        default="standalone",
        help="Generated test style (default: standalone).",
    )
    parser.add_argument(
        "--provider",
        choices=("dry-run", "openai", "anthropic", "gemini"),
        default="dry-run",
        help="LLM provider (default: dry-run).",
    )
    parser.add_argument("--model", default=None, help="Override LLM model name.")
    parser.add_argument("--api-key", default=None, help="Explicit API key (prefer env vars).")
    parser.add_argument(
        "--only-exceptional",
        action="store_true",
        help="Only generate tests for changed methods with detected exception paths.",
    )
    parser.add_argument(
        "--validate",
        action="store_true",
        help="Compile and run standalone generated tests with javac/java.",
    )
    parser.add_argument(
        "--output-dir",
        type=Path,
        default=Path("wit-check-out"),
        help="Output directory for JSON and Markdown reports.",
    )
    parser.add_argument(
        "--github-summary",
        action="store_true",
        help="Append Markdown report to GITHUB_STEP_SUMMARY when available.",
    )
    parser.add_argument(
        "--fail-on-invalid",
        action="store_true",
        help="Exit with non-zero status if any validated test fails to compile or run.",
    )
    return parser


def main(argv: list[str] | None = None) -> int:
    argv = sys.argv[1:] if argv is None else argv
    if argv[:1] == ["compare"]:
        from .compare import main as compare
        return compare(argv[1:])
    args = build_parser().parse_args(argv)
    if args.provider != "dry-run":
        raise ValueError("Use the Java CLI with explicit generation limits")
    repo_root = args.repo.resolve()
    wit_entries = load_wit_json(args.wit_json) if args.wit_json else None

    changed_methods: list[ChangedMethod] = []
    if args.files:
        for raw_file in args.files:
            path = (repo_root / raw_file).resolve() if not Path(raw_file).is_absolute() else Path(raw_file)
            rel = str(path.relative_to(repo_root)) if path.is_relative_to(repo_root) else str(path)
            changed_methods.extend(extract_methods_from_java(path, changed_lines=None, display_path=rel))
    else:
        changed_map = get_changed_java_lines(repo_root, base=args.base, head=args.head)
        for rel_path, lines in sorted(changed_map.items()):
            full_path = repo_root / rel_path
            if full_path.is_file():
                changed_methods.extend(
                    extract_methods_from_java(full_path, changed_lines=lines, display_path=rel_path)
                )

    reports: list[MethodReport] = []
    for method in changed_methods:
        ctx = analyze_method_exceptions(method, wit_entries=wit_entries)
        if args.only_exceptional and not ctx.has_exceptional_behavior:
            continue

        prompt = build_prompt(ctx, strategy=args.strategy, framework=args.framework)
        raw_response, resolved_model = generate_test_response(
            prompt=prompt,
            ctx=ctx,
            provider=args.provider,
            model=args.model,
            api_key=args.api_key,
        )
        test_name, test_code = extract_java_code(raw_response)

        if args.validate and args.framework == "standalone":
            val = validate_standalone_java(test_name, test_code, method, repo_root)
        else:
            val = ValidationResult(status="SKIPPED")

        reports.append(
            MethodReport(
                qualified_name=method.qualified_name,
                file_path=method.file_path,
                strategy=args.strategy,
                provider=args.provider,
                model=resolved_model,
                guards=[asdict(g) for g in ctx.guards],
                wit_preconditions=ctx.wit_preconditions,
                prompt=prompt,
                generated_test_name=test_name,
                generated_code=test_code,
                validation=asdict(val),
            )
        )

    json_path, md_path = write_reports(
        reports=reports,
        output_dir=args.output_dir,
        strategy=args.strategy,
        provider=args.provider,
        write_github_summary=args.github_summary,
    )
    print(f"WITCheck analyzed {len(reports)} method(s).")
    print(f"JSON report: {json_path}")
    print(f"PR Markdown: {md_path}")

    if args.fail_on_invalid and any(
        r.validation.get("status") in ("COMPILE_ERROR", "TEST_FAIL", "TIMEOUT") for r in reports
    ):
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
