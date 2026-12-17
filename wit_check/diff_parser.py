"""Extract changed Java files and enclosing methods from git diff or explicit files."""

from __future__ import annotations

from pathlib import Path
import re
import subprocess

from wit_check.models import ChangedMethod

PACKAGE_RE = re.compile(r"^\s*package\s+([\w.]+)\s*;", re.M)
CLASS_RE = re.compile(r"\b(?:class|record|enum)\s+([A-Za-z_]\w*)\b")
METHOD_RE = re.compile(
    r"^\s*(?:@[\w.]+(?:\([^)]*\))?\s*)*"
    r"(?:public|protected|private)?\s*"
    r"(?:static\s+|final\s+|synchronized\s+|abstract\s+|native\s+|default\s+)*"
    r"(?:<[^>]+>\s+)?"
    r"(?:(?P<ret>[\w.<>\[\],\s?]+?)\s+)?"
    r"(?P<name>[A-Za-z_]\w*)\s*\((?P<params>[^)]*)\)\s*"
    r"(?:throws\s+[\w.,\s]+)?\s*\{"
)
CONTROL_KEYWORDS = {"if", "for", "while", "switch", "catch", "try", "synchronized", "else", "do"}


def get_changed_java_lines(
    repo_root: Path, base: str | None = None, head: str = "HEAD"
) -> dict[str, list[int]]:
    """Return mapping of repo-relative .java paths to added/modified 1-based line numbers."""
    cmd = ["git", "-C", str(repo_root), "diff", "--unified=0"]
    if base:
        cmd.append(f"{base}...{head}")
    else:
        cmd.append(head)
    cmd += ["--", "*.java"]
    proc = subprocess.run(cmd, capture_output=True, text=True, check=False)
    if proc.returncode != 0:
        raise RuntimeError(f"git diff failed: {proc.stderr.strip()}")
    return parse_unified_diff(proc.stdout)


def parse_unified_diff(diff_text: str) -> dict[str, list[int]]:
    """Parse unified=0 git diff output into {file_path: [changed_line_numbers]}."""
    changed: dict[str, list[int]] = {}
    current_file: str | None = None
    hunk_re = re.compile(r"^@@ -\d+(?:,\d+)? \+(\d+)(?:,(\d+))? @@")

    for line in diff_text.splitlines():
        if line.startswith("+++ b/"):
            candidate = line[6:].strip()
            current_file = candidate if candidate.endswith(".java") else None
            if current_file and current_file not in changed:
                changed[current_file] = []
        elif current_file and line.startswith("@@ "):
            match = hunk_re.match(line)
            if match:
                start = int(match.group(1))
                count = int(match.group(2)) if match.group(2) is not None else 1
                if count > 0:
                    changed[current_file].extend(range(start, start + count))
    return {k: sorted(set(v)) for k, v in changed.items() if v}


def _find_block_end(lines: list[str], start_idx: int) -> int:
    depth = 0
    started = False
    in_block_comment = False
    for idx in range(start_idx, len(lines)):
        line = lines[idx]
        i = 0
        while i < len(line):
            ch = line[i]
            nxt = line[i + 1] if i + 1 < len(line) else ""
            if in_block_comment:
                if ch == "*" and nxt == "/":
                    in_block_comment = False
                    i += 2
                    continue
                i += 1
                continue
            if ch == "/" and nxt == "/":
                break
            if ch == "/" and nxt == "*":
                in_block_comment = True
                i += 2
                continue
            if ch == '"':
                i += 1
                while i < len(line):
                    if line[i] == "\\":
                        i += 2
                        continue
                    if line[i] == '"':
                        break
                    i += 1
            elif ch == "{":
                depth += 1
                started = True
            elif ch == "}":
                depth -= 1
                if started and depth == 0:
                    return idx
            i += 1
    return len(lines) - 1


def extract_methods_from_java(
    file_path: Path,
    changed_lines: list[int] | None = None,
    display_path: str | None = None,
) -> list[ChangedMethod]:
    """Extract Java methods/constructors from a file, optionally filtering by changed lines."""
    content = file_path.read_text(encoding="utf-8", errors="replace")
    lines = content.splitlines()
    pkg_match = PACKAGE_RE.search(content)
    package_name = pkg_match.group(1) if pkg_match else ""
    cls_match = CLASS_RE.search(content)
    class_name = cls_match.group(1) if cls_match else file_path.stem

    methods: list[ChangedMethod] = []
    changed_set = set(changed_lines) if changed_lines is not None else None
    idx = 0

    while idx < len(lines):
        # Join up to 3 lines for multi-line signatures
        window = "\n".join(lines[idx : min(idx + 3, len(lines))])
        first_brace_line = idx
        candidate = lines[idx]
        if "{" not in candidate and "(" in candidate and idx + 1 < len(lines):
            for look in range(idx + 1, min(idx + 4, len(lines))):
                candidate += " " + lines[look].strip()
                first_brace_line = look
                if "{" in lines[look] or ";" in lines[look]:
                    break
        match = METHOD_RE.match(candidate)
        if match:
            name = match.group("name")
            ret = (match.group("ret") or "").strip()
            if name not in CONTROL_KEYWORDS and not (ret == "" and name != class_name):
                end_idx = _find_block_end(lines, first_brace_line)
                start_line = idx + 1
                end_line = end_idx + 1
                overlap = (
                    sorted(changed_set & set(range(start_line, end_line + 1)))
                    if changed_set is not None
                    else list(range(start_line, end_line + 1))
                )
                if overlap:
                    params = " ".join(match.group("params").split())
                    sig = f"{(ret + ' ') if ret else ''}{name}({params})"
                    methods.append(
                        ChangedMethod(
                            file_path=display_path or str(file_path),
                            package_name=package_name,
                            class_name=class_name,
                            method_name=name,
                            signature=sig,
                            start_line=start_line,
                            end_line=end_line,
                            changed_lines=overlap,
                            source_code="\n".join(lines[idx : end_idx + 1]),
                            is_constructor=(name == class_name and ret == ""),
                        )
                    )
                idx = end_idx + 1
                continue
        idx += 1
        _ = window
    return methods
