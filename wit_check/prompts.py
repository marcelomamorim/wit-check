"""Research-backed prompt strategies for WITCheck (wit, baseline, hybrid)."""

from __future__ import annotations

from wit_check.models import WITContext

STRATEGIES = ("wit", "baseline", "hybrid")


def build_prompt(ctx: WITContext, strategy: str = "hybrid", framework: str = "standalone") -> str:
    """Build a structured test-generation prompt according to the chosen strategy."""
    if strategy not in STRATEGIES:
        raise ValueError(f"Unknown strategy '{strategy}'. Choose from: {', '.join(STRATEGIES)}")

    m = ctx.method
    test_class_name = f"{m.class_name}_{m.method_name.replace('<', '').replace('>', '')}WITTest"
    if framework == "junit5":
        harness_note = (
            f"Write a self-contained JUnit 5 test class named `{test_class_name}` "
            "using `org.junit.jupiter.api.Test` and `Assertions.assertThrows`."
        )
    else:
        harness_note = (
            f"Write a standalone runnable Java test class named `{test_class_name}` with a "
            "`public static void main(String[] args)` method (no external test framework required). "
            "Throw an `AssertionError` if any expected exception is NOT thrown or if an assertion fails."
        )

    pkg_line = f"Package: `{m.package_name}`\n" if m.package_name else ""
    changed_str = ", ".join(str(x) for x in m.changed_lines[:20])

    base_header = (
        "You are a senior Java test engineer generating just-in-time regression tests for a Pull Request.\n"
        f"{pkg_line}"
        f"Target class: `{m.class_name}`\n"
        f"Target method: `{m.signature}` (changed lines: {changed_str})\n\n"
        "Changed method source code:\n"
        f"```java\n{m.source_code}\n```\n\n"
        f"{harness_note}\n"
        "Return ONLY one complete Java source file inside a ```java ... ``` code block.\n"
    )

    if strategy == "baseline":
        return (
            base_header
            + "\nGoal: Generate thorough unit tests covering normal behavior, edge cases, "
            "and error handling for the changed method.\n"
        )

    preconditions_block = "\n".join(f"- {p}" for p in ctx.wit_preconditions) or "- None detected."
    if strategy == "wit":
        return (
            base_header
            + "\nWIT Exception-Precondition Context:\n"
            f"{preconditions_block}\n\n"
            "Goal: Focus specifically on triggering and asserting each exceptional precondition "
            "identified above, verifying both the exception type and boundary inputs.\n"
        )

    # hybrid: addresses the empirical early-exit trade-off!
    return (
        base_header
        + "\nWIT Exception-Precondition Context:\n"
        f"{preconditions_block}\n\n"
        "Goal (Hybrid WIT Strategy):\n"
        "1. Generate dedicated test cases for every entry guard and helper precondition listed above "
        "(e.g., null checks, invalid arguments, boundary conditions).\n"
        "2. IMPORTANT — Avoid early-exit blindness: include additional test cases that PASS the "
        "initial entry guards with valid inputs so execution reaches deeper conditional throws, "
        "internal exception branches, catch blocks, and valid return paths.\n"
    )
