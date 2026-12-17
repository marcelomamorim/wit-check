"""Fetch pinned research tools. Run from the WITCheck directory, outside analysis."""

import hashlib
from pathlib import Path
from urllib.request import urlopen
from zipfile import ZipFile

root = Path(".wit-tools")
root.mkdir(exist_ok=True)
maven = "https://repo.maven.apache.org/maven2/"
files = {
    "asm.jar": (
        "org/ow2/asm/asm/9.7/asm-9.7.jar",
        "adf46d5e34940bdf148ecdd26a9ee8eea94496a72034ff7141066b3eea5c4e9d",
    ),
    "tree.jar": (
        "org/ow2/asm/asm-tree/9.7/asm-tree-9.7.jar",
        "62f4b3bc436045c1acb5c3ba2d8ec556ec3369093d7f5d06c747eb04b56d52b1",
    ),
    "pit.jar": (
        "org/pitest/pitest/1.16.1/pitest-1.16.1.jar",
        "5b3337e9767280e5d7439a1475d9ee15c90f24efb3d7aa32271168a3a9695444",
    ),
    "junit.jar": (
        "org/junit/platform/junit-platform-console-standalone/1.11.4/junit-platform-console-standalone-1.11.4.jar",
        "b016ef6b1c3454d6d7c2c88ce081dabf289699686af6622d6e4e2e1b54b4a2fc",
    ),
    "wit.zip": (
        "https://ndownloader.figshare.com/files/41786325",
        "bfc629f66d80d0cf540c028cb45e9ad92c0967a73a2a2e7286e5b3a1b3e91222",
    ),
}
for name, (url, expected) in files.items():
    target = root / name
    if not target.exists():
        with urlopen(
            url if url.startswith("https:") else maven + url, timeout=180
        ) as response:
            data = response.read()
    else:
        data = target.read_bytes()
    if hashlib.sha256(data).hexdigest() != expected:
        raise SystemExit(f"SHA-256 mismatch: {name}")
    if not target.exists():
        target.write_bytes(data)
with ZipFile(root / "wit.zip") as bundle:
    for file in ("wit.jar", "z3_all_models.py", "README.md"):
        bundle.extract("implementation/" + file, root)
