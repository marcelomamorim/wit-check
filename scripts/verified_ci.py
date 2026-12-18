"""Run only the trusted action checkout. Read policy from the PR base, never its head."""

import os
import subprocess
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from ci import inputs, TOOL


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
    if from_fork or os.getenv("WC_ENABLE") != "true":
        args.append("--dry-run")
    with tempfile.TemporaryDirectory() as d:
        if not from_fork:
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
        subprocess.run(["java", "-jar", jar, *args], cwd=TOOL, check=True)


if __name__ == "__main__":
    main()
