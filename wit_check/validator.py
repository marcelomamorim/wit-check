"""Extract, compile, and execute generated Java tests in an isolated sandbox."""

from __future__ import annotations

from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import time

from wit_check.models import ChangedMethod, ValidationResult

JAVA_BLOCK_RE = re.compile(r"```(?:java)?\s*\n(.*?)```", re.S | re.I)
PUBLIC_CLASS_RE = re.compile(r"\bpublic\s+class\s+([A-Za-z_]\w*)\b")
ANY_CLASS_RE = re.compile(r"\bclass\s+([A-Za-z_]\w*)\b")


def extract_java_code(raw_response: str) -> tuple[str, str]:
    """Return (class_name, java_source_code) extracted from an LLM response."""
    match = JAVA_BLOCK_RE.search(raw_response)
    code = match.group(1).strip() if match else raw_response.strip()
    cls = PUBLIC_CLASS_RE.search(code) or ANY_CLASS_RE.search(code)
    class_name = cls.group(1) if cls else "GeneratedWITTest"
    return class_name, code


def validate_standalone_java(
    test_class_name: str,
    test_code: str,
    target_method: ChangedMethod,
    repo_root: Path,
    timeout_s: int = 30,
) -> ValidationResult:
    """Compile and run a standalone Java test together with the target source file."""
    if not shutil.which("javac") or not shutil.which("java"):
        return ValidationResult(
            status="SKIPPED",
            compile_output="javac/java not found in PATH.",
        )

    start = time.monotonic()
    with tempfile.TemporaryDirectory(prefix="wit-check-") as tmp:
        tmp_path = Path(tmp)
        src_dir = tmp_path / "src"
        out_dir = tmp_path / "out"
        src_dir.mkdir()
        out_dir.mkdir()

        pkg_sub = Path(*target_method.package_name.split(".")) if target_method.package_name else Path(".")
        target_src = repo_root / target_method.file_path
        sources: list[str] = []

        if target_src.is_file():
            dest_target = src_dir / pkg_sub / target_src.name
            dest_target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(target_src, dest_target)
            sources.append(str(dest_target))

        test_pkg_match = re.search(r"^\s*package\s+([\w.]+)\s*;", test_code, re.M)
        test_pkg = test_pkg_match.group(1) if test_pkg_match else ""
        test_sub = Path(*test_pkg.split(".")) if test_pkg else Path(".")
        test_file = src_dir / test_sub / f"{test_class_name}.java"
        test_file.parent.mkdir(parents=True, exist_ok=True)
        test_file.write_text(test_code + "\n", encoding="utf-8")
        sources.append(str(test_file))

        compile_cmd = ["javac", "-encoding", "UTF-8", "-d", str(out_dir), *sources]
        try:
            comp = subprocess.run(
                compile_cmd, capture_output=True, text=True, timeout=timeout_s, check=False
            )
        except subprocess.TimeoutExpired:
            return ValidationResult(
                status="TIMEOUT",
                compile_output="javac timed out",
                duration_ms=int((time.monotonic() - start) * 1000),
                command=" ".join(compile_cmd),
            )

        if comp.returncode != 0:
            return ValidationResult(
                status="COMPILE_ERROR",
                compile_output=(comp.stdout + "\n" + comp.stderr).strip(),
                duration_ms=int((time.monotonic() - start) * 1000),
                command=" ".join(compile_cmd),
            )

        fqcn = f"{test_pkg}.{test_class_name}" if test_pkg else test_class_name
        run_cmd = ["java", "-ea", "-cp", str(out_dir), fqcn]
        try:
            run = subprocess.run(
                run_cmd, capture_output=True, text=True, timeout=timeout_s, check=False
            )
        except subprocess.TimeoutExpired:
            return ValidationResult(
                status="TIMEOUT",
                run_output="java execution timed out",
                duration_ms=int((time.monotonic() - start) * 1000),
                command=" ".join(run_cmd),
            )

        elapsed = int((time.monotonic() - start) * 1000)
        status = "PASS" if run.returncode == 0 else "TEST_FAIL"
        return ValidationResult(
            status=status,
            compile_output=(comp.stdout + "\n" + comp.stderr).strip(),
            run_output=(run.stdout + "\n" + run.stderr).strip(),
            duration_ms=elapsed,
            command=" ".join(run_cmd),
        )
