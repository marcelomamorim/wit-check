"""Run a single measurement against immutable Git objects without provider keys."""

import json
import os
import sys
import subprocess
import tempfile
import re
import shutil
from pathlib import Path

home = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(home))
from wit_check.compare import snapshot


def main(runtime, repo, base, head, out, responses, *args):
    roots = [args[1], args[3]]
    resource_roots = [
        a.split("=", 1)[1] for a in args if a.startswith("--test-resources=")
    ]
    jars = [
        Path(a.split("=", 1)[1]).resolve(strict=True)
        for a in args
        if a.startswith("--dependency-jar=")
    ]
    if any(not path.is_file() or path.suffix != ".jar" for path in jars):
        raise ValueError("Dependencies must be JAR files")
    args = [a for a in args if not a.startswith("--dependency-jar=")]
    for s in [*roots, *resource_roots]:
        if (
            not re.fullmatch(r"[\w./-]+", s)
            or Path(s).is_absolute()
            or ".." in Path(s).parts
        ):
            raise ValueError("Invalid roots")
    args = list(args)
    with tempfile.TemporaryDirectory() as d:
        tmp = Path(d).resolve()
        for name, ref in [("base", base), ("head", head)]:
            sha = snapshot(Path(repo), ref, tmp / name, roots, resource_roots)
            (tmp / (name + ".sha")).write_text(sha)
        if "--intent=" in args:
            msg = subprocess.check_output(
                ["git", "-C", repo, "show", "-s", "--format=%s", sha], text=True
            ).strip()
            args[args.index("--intent=")] = "--intent=" + msg[:1500]
        if jars:
            dependency_dir = tmp / "dependency-jars"
            dependency_dir.mkdir()
            copied = []
            for index, path in enumerate(jars):
                name = f"{index}.jar"
                shutil.copyfile(path, dependency_dir / name)
                copied.append(
                    (
                        Path("/input/dependency-jars")
                        if runtime == "docker"
                        else dependency_dir
                    )
                    / name
                )
            args.extend(["--classpath", os.pathsep.join(map(str, copied))])
        if runtime == "docker":
            image = (
                subprocess.check_output(["docker", "build", "-q", str(home)], text=True)
                .strip()
                .splitlines()[-1]
            )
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
                f"{tmp}:/input:ro",
                "-v",
                f"{out}:/out",
            ]
            if responses:
                cmd.extend(["-v", f"{responses}:/answers:ro"])
            cmd.extend([image, "--snapshots", "/input"])
            if responses:
                cmd.extend(["--responses", "/answers"])
        else:
            cmd = [
                sys.executable,
                "-m",
                "wit_check",
                "compare",
                "--snapshots",
                str(tmp),
                "--output-dir",
                out,
            ]
            if responses:
                cmd.extend(["--responses", responses])
        status = subprocess.run(cmd + args, cwd=home).returncode
        report = Path(out) / "wit-check-report.json"
        if not report.is_file():
            raise SystemExit(status or 1)
        data = json.loads(report.read_text())
        data["verification_exit"] = status
        report.write_text(json.dumps(data, indent=2) + "\n")


if __name__ == "__main__":
    main(*sys.argv[1:])
