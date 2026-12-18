"""Run only the trusted action checkout. Read policy from the PR base, never its head."""

import json
import os
import subprocess
import sys
import tempfile
from pathlib import Path

TOOL = Path(__file__).resolve().parents[1]


def inputs():
    with open(os.environ["GITHUB_EVENT_PATH"]) as f:
        event = json.load(f)
    pr = event.get("pull_request")
    base = os.environ.get("WC_BASE") or (
        pr["base"]["sha"] if pr else event.get("before")
    )
    head = os.environ.get("WC_HEAD") or (
        pr["head"]["sha"] if pr else os.environ["GITHUB_SHA"]
    )
    if not base or base == "0" * 40:
        base = head + "^"
    if pr:
        base = subprocess.check_output(
            ["git", "merge-base", "--", base, head], text=True
        ).strip()
    return base, head, pr


def legacy_policy():
    if os.environ["WC_PROVIDER"] != "dry-run":
        raise ValueError("Use the Java action and an explicit generation policy")
    count = int(os.environ["WC_PIT"])
    policy = {
        "source": os.environ["WC_SRC"],
        "tests": os.environ["WC_TESTS"],
        "release": os.environ["WC_RELEASE"],
        "strategy": os.environ["WC_STRATEGY"],
        "intent": os.environ["WC_INTENT"],
        "framework": "standalone",
        "max_methods": int(os.environ["WC_LIMIT"]),
        "timeout": int(os.environ["WC_TIMEOUT"]),
        "mutation": {"enabled": count > 0, "max_mutants": max(1, count)},
    }
    for key in ("strict", "fail_on_gap", "fail_on_survivor"):
        policy[key] = os.environ["WC_" + key.upper()] == "true"
    return policy


def main():
    base, head, pr = inputs()
    repo = Path.cwd().resolve()
    args = [
        "--repo",
        str(repo),
        "--home",
        str(TOOL),
        "--base",
        base,
        "--head",
        head,
        "--out",
        str(repo / "wit-check-out"),
    ]
    from_fork = (
        pr
        and (pr["head"].get("repo") or {}).get("full_name")
        != os.environ["GITHUB_REPOSITORY"]
    )
    if pr:
        args.extend(["--pr", os.environ["GITHUB_REPOSITORY"] + "/" + str(pr["number"])])
    legacy = os.getenv("WC_LEGACY") == "true"
    if legacy or from_fork or os.getenv("WC_ENABLE") != "true":
        args.append("--dry-run")
    with tempfile.TemporaryDirectory() as d:
        if legacy:
            path = Path(d) / "legacy.json"
            path.write_text(json.dumps(legacy_policy()), encoding="utf8")
            args.extend(["--config", str(path)])
        elif not from_fork:
            ref = pr["base"]["sha"] if pr else base
            result = subprocess.run(
                ["git", "show", ref + ":.witcheck.yml"],
                capture_output=True,
                check=False,
            )
            policy = os.getenv("WC_CONFIG")
            if policy:
                args.extend(["--config", str(Path(policy).resolve(strict=True))])
            elif result.returncode == 0:
                path = Path(d) / "policy.yml"
                path.write_bytes(result.stdout)
                args.extend(["--config", str(path)])
        jar = next((TOOL / "core/target").glob("*-cli.jar"))
        rc = subprocess.run(["java", "-jar", jar, *args], cwd=TOOL).returncode
        summary = repo / "wit-check-out" / "wit-check-pr-comment.md"
        if (
            summary.is_file()
            and not summary.is_symlink()
            and os.getenv("GITHUB_STEP_SUMMARY")
        ):
            with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf8") as out:
                out.write(summary.read_text(encoding="utf8")[:500000])
        return rc


if __name__ == "__main__":
    sys.exit(main())
