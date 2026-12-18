"""Publish validated Java files only. Run on a trusted machine after artifact review."""

import argparse
import json
import re
import subprocess
from pathlib import Path


def api(endpoint, body=None):
    cmd = ["gh", "api", endpoint]
    if body is not None:
        cmd += ["--method", "POST", "--input", "-"]
    return json.loads(
        subprocess.check_output(
            cmd, input=json.dumps(body) if body is not None else None, text=True
        )
    )


def collect(out, root, level):
    if not re.fullmatch(r"[\w-]+(?:/[\w-]+)*", root):
        raise ValueError("Unsafe test root")
    data = json.loads((out / "wit-check-report.json").read_text())
    levels = ["basic", "structural", "mutation"]
    files = {}
    for row in data["changes"]:
        if not row.get("validated") or levels.index(row["validated"]) < levels.index(
            level
        ):
            continue
        name = row["class_name"]
        if (
            not re.fullmatch("Wit[0-9a-f]{20}Test", name)
            or name != "Wit" + row["case"] + "Test"
        ):
            raise ValueError("Unexpected name")
        owner = row["after"]["owner"].replace("/", ".")
        if not re.fullmatch(r"[\w$]+(?:\.[\w$]+)*", owner):
            raise ValueError("Unexpected package")
        rel = "/".join([root, *owner.split(".")[:-1], name + ".java"])
        f = out / "validated" / rel
        if f.resolve() != f or not f.is_file() or f.stat().st_size > 128000:
            raise ValueError("Invalid artifact")
        files[rel] = f.read_text()
    return data["head"], files


def main():
    p = argparse.ArgumentParser()
    p.add_argument("out", type=Path)
    p.add_argument("--repo", required=True)
    p.add_argument("--pr", type=int, required=True)
    p.add_argument("--tests", default="src/test/java")
    p.add_argument(
        "--level", choices=["basic", "structural", "mutation"], default="structural"
    )
    p.add_argument("--publish", action="store_true")
    a = p.parse_args()
    if not re.fullmatch(r"[\w.-]+/[\w.-]+", a.repo):
        raise ValueError("Invalid repository")
    head, files = collect(a.out.resolve(), a.tests, a.level)
    if not files:
        raise SystemExit("No eligible tests")
    print(head, *files, sep="\n")
    if not a.publish:
        return
    url = f"repos/{a.repo}"
    pr = api(f"{url}/pulls/{a.pr}")
    if (
        pr["state"] != "open"
        or pr["head"]["repo"]["full_name"] != a.repo
        or pr["head"]["sha"] != head
    ):
        raise ValueError("Fork, closed PR or stale revision")
    base = api(f"{url}/git/commits/{head}")["tree"]["sha"]
    tree = api(f"{url}/git/trees/{base}?recursive=1")
    if tree["truncated"] or files.keys() & {f["path"] for f in tree["tree"]}:
        raise ValueError("Cannot guarantee new files only")
    changes = [
        dict(path=k, mode="100644", type="blob", content=v) for k, v in files.items()
    ]
    new = api(url + "/git/trees", dict(base_tree=base, tree=changes))
    title = f"WITCheck: exceptional tests for #{a.pr}"
    commit = api(
        url + "/git/commits", dict(message=title, tree=new["sha"], parents=[head])
    )
    branch = f"codex/witcheck-{a.pr}-{head[:12]}"
    api(url + "/git/refs", dict(ref="refs/heads/" + branch, sha=commit["sha"]))
    print(
        api(
            url + "/pulls",
            dict(
                title=title,
                body="Review generated test code and expected exception types before merging.",
                head=branch,
                base=pr["head"]["ref"],
                draft=True,
            ),
        )["html_url"]
    )


if __name__ == "__main__":
    main()
