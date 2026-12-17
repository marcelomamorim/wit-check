"""Trusted orchestration. Never pass a token, Git database or Docker socket to the test JVM."""

import json
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

TOOL = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(TOOL))
from wit_check.compare import snapshot
from wit_check.llm_client import generate_test_response


def inputs():
    with open(os.environ["GITHUB_EVENT_PATH"]) as f:
        event = json.load(f)
    pr = event.get("pull_request")
    base = os.environ.get("WC_BASE") or (
        pr["base"]["sha"] if pr else event.get("before")
    )
    head = pr["head"]["sha"] if pr else os.environ["GITHUB_SHA"]
    if not base or base == "0" * 40:
        base = head + "^"
    if pr:
        base = subprocess.check_output(
            ["git", "merge-base", "--", base, head], text=True
        ).strip()
    return base, head, pr


def main(tmp):
    base, head, pr = inputs()
    provider = os.getenv("WC_PROVIDER", "dry-run")
    if (
        provider != "dry-run"
        and pr
        and pr["head"]["repo"]["full_name"] != os.environ["GITHUB_REPOSITORY"]
    ):
        print("Fork PR: prompts only")
        provider = "dry-run"
        os.environ["WC_PIT"] = "0"
        os.environ["WC_FAIL_ON_SURVIVOR"] = "false"
    src = os.getenv("WC_SRC", "src/main/java")
    tests = os.getenv("WC_TESTS", "src/test/java")
    roots = [src, tests]
    if any(
        not re.fullmatch(r"[\w./-]+", s)
        or Path(s).is_absolute()
        or ".." in Path(s).parts
        for s in roots
    ):
        raise ValueError("Invalid source roots")
    snapshots = tmp / "snapshots"
    snapshots.mkdir()
    for label, ref in [("base", base), ("head", head)]:
        sha = snapshot(Path.cwd(), ref, snapshots / label, roots)
        (snapshots / (label + ".sha")).write_text(sha)
    intent = os.getenv("WC_INTENT") or (
        pr["title"]
        if pr
        else subprocess.check_output(
            ["git", "show", "-s", "--format=%s", head], text=True
        ).strip()
    )
    image = "witcheck:" + tmp.name.lower()
    subprocess.run(["docker", "build", "-t", image, str(TOOL)], check=True)
    cmd = [
        "docker",
        "run",
        "--rm",
        "--network",
        "none",
        "--read-only",
        "--cap-drop=ALL",
        "--security-opt=no-new-privileges",
        "--pids-limit=256",
        "--memory=4g",
        "--cpus=2",
        "--tmpfs",
        "/tmp:rw,exec,nosuid,size=2g",
        "--user",
        f"{os.getuid()}:{os.getgid()}",
        "-v",
        f"{snapshots}:/input:ro",
    ]
    opts = [
        "--snapshots",
        "/input",
        "--src",
        src,
        "--tests",
        tests,
        "--intent=" + intent[:1500],
        "--strategy",
        os.getenv("WC_STRATEGY", "hybrid"),
        "--max-methods",
        os.getenv("WC_LIMIT", "20"),
        "--timeout",
        os.getenv("WC_TIMEOUT", "120"),
        "--release",
        os.getenv("WC_RELEASE", "17"),
    ]
    out = Path("wit-check-out").absolute()
    if out.is_symlink() or out.exists():
        raise ValueError("Use a clean checkout without wit-check-out")
    out.mkdir()
    if provider != "dry-run":
        prep = tmp / "prepare"
        prep.mkdir()
        subprocess.run(cmd + ["-v", f"{prep}:/out", image] + opts, check=True)
        model = None
        responses = tmp / "responses"
        responses.mkdir()
        for i, prompt in enumerate(sorted(prep.glob("cases/*/prompt.txt"))):
            case = prompt.parent.name
            if (
                not re.fullmatch("[a-f0-9]{20}", case)
                or prompt.resolve() != prompt
                or not prompt.is_file()
                or prompt.stat().st_size > 128000
                or i >= int(os.getenv("WC_LIMIT", "20"))
            ):
                raise ValueError("Invalid prompt or request limit")
            answer, model = generate_test_response(
                prompt.read_text(), None, provider, os.getenv("WC_MODEL") or None
            )
            (responses / (case + ".txt")).write_text(answer)
            print(f"Generated {case} with {provider}/{model}")
        cmd += ["-v", f"{responses}:/responses:ro"]
        opts += ["--responses", "/responses", "--provider", provider]
        if model:
            opts += ["--model", model]
    opts += ["--pit", os.getenv("WC_PIT", "0")]
    for flag in ["strict", "fail-on-gap", "fail-on-survivor"]:
        if os.getenv("WC_" + flag.upper().replace("-", "_")) == "true":
            opts.append("--" + flag)
    status = subprocess.run(
        cmd + ["-v", f"{out}:/out", image] + opts, check=False
    ).returncode
    summary = out / "wit-check-pr-comment.md"
    if (
        summary.is_file()
        and not summary.is_symlink()
        and os.getenv("GITHUB_STEP_SUMMARY")
    ):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as f:
            f.write(summary.read_text()[:500000])
    return status


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as d:
        sys.exit(main(Path(d).resolve()))
