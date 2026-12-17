"""Extract WIT-style exception preconditions from external WIT JSON or Java source."""

from __future__ import annotations

import json
from pathlib import Path
import re
from typing import Any

from wit_check.models import ChangedMethod, ExceptionGuard, WITContext

THROW_NEW_RE = re.compile(r"\bthrow\s+new\s+([A-Za-z_][\w.]*)\s*\(")
IF_COND_RE = re.compile(r"\bif\s*\((.+)\)")
HELPER_GUARD_RE = re.compile(
    r"\b(?:Objects\.requireNonNull\w*|Preconditions\.check\w+|Validate\.\w+|check[A-Z]\w*)\s*\(([^;]*)\)"
)
CATCH_RE = re.compile(r"\bcatch\s*\(\s*([A-Za-z_][\w.| ]+?)\s+[A-Za-z_]\w*\s*\)")
THROWS_DECL_RE = re.compile(r"\)\s*throws\s+([\w.,\s]+)\s*\{")


def load_wit_json(path: Path) -> list[dict[str, Any]]:
    """Load an external WIT analysis JSON file (list or dict with entries)."""
    raw = json.loads(path.read_text(encoding="utf-8"))
    if isinstance(raw, list):
        return raw
    if isinstance(raw, dict):
        for key in ("methods", "entries", "items", "data"):
            if isinstance(raw.get(key), list):
                return raw[key]
        return [raw]
    return []


def _match_wit_entries(method: ChangedMethod, wit_entries: list[dict[str, Any]]) -> list[str]:
    preconditions: list[str] = []
    target_class = (
        f"{method.package_name}.{method.class_name}" if method.package_name else method.class_name
    )
    target_names = {method.method_name, "<init>"} if method.is_constructor else {method.method_name}

    for entry in wit_entries:
        cls = str(entry.get("class") or entry.get("className") or entry.get("owner") or "")
        mname = str(entry.get("method") or entry.get("methodName") or entry.get("name") or "")
        if not cls or not mname:
            continue
        cls_norm = cls.replace("/", ".").removeprefix("L").removesuffix(";")
        if (cls_norm == target_class or cls_norm.endswith("." + method.class_name)) and (
            mname in target_names or mname.startswith(method.method_name + "(")
        ):
            for field in ("precondition", "preconditions", "exception_preconditions", "wit"):
                val = entry.get(field)
                if isinstance(val, str) and val.strip():
                    preconditions.append(val.strip())
                elif isinstance(val, list):
                    for item in val:
                        if isinstance(item, str) and item.strip():
                            preconditions.append(item.strip())
                        elif isinstance(item, dict):
                            exc = item.get("exception") or item.get("type") or "Exception"
                            cond = item.get("condition") or item.get("guard") or str(item)
                            preconditions.append(f"{exc} when {cond}")
    return list(dict.fromkeys(preconditions))


def analyze_method_exceptions(
    method: ChangedMethod, wit_entries: list[dict[str, Any]] | None = None
) -> WITContext:
    """Analyze a changed Java method for exception guards, throw/catch paths, and WIT context."""
    guards: list[ExceptionGuard] = []
    wit_preconditions = _match_wit_entries(method, wit_entries or [])
    for prec in wit_preconditions:
        guards.append(
            ExceptionGuard(
                exception_type=prec.split(" ", 1)[0],
                category="guarda_athrow",
                condition=prec,
                line=method.start_line,
                source="wit-json",
            )
        )

    lines = method.source_code.splitlines()
    last_if_cond = ""
    last_if_line = method.start_line

    # Check throws declaration in signature
    header = " ".join(lines[:3])
    throws_match = THROWS_DECL_RE.search(header)
    if throws_match:
        for exc in throws_match.group(1).split(","):
            exc_name = exc.strip()
            if exc_name:
                guards.append(
                    ExceptionGuard(
                        exception_type=exc_name,
                        category="throws_decl",
                        condition=f"Method declares throws {exc_name}",
                        line=method.start_line,
                        source="static-source",
                    )
                )

    for offset, raw_line in enumerate(lines):
        lineno = method.start_line + offset
        stripped = raw_line.strip()
        if stripped.startswith("//") or stripped.startswith("*"):
            continue

        if_match = IF_COND_RE.search(stripped)
        if if_match:
            last_if_cond = if_match.group(1).strip()
            last_if_line = lineno

        throw_match = THROW_NEW_RE.search(stripped)
        if throw_match:
            exc_type = throw_match.group(1)
            cond = (
                f"if ({last_if_cond})"
                if last_if_cond and (lineno - last_if_line) <= 4
                else "direct throw path"
            )
            guards.append(
                ExceptionGuard(
                    exception_type=exc_type,
                    category="guarda_athrow",
                    condition=cond,
                    line=lineno,
                    source="static-source",
                )
            )
            wit_preconditions.append(f"Throws {exc_type} when {cond} (line {lineno})")

        helper_match = HELPER_GUARD_RE.search(stripped)
        if helper_match:
            call_text = helper_match.group(0)
            inferred_exc = (
                "NullPointerException"
                if "requireNonNull" in call_text
                else "IllegalArgumentException"
            )
            guards.append(
                ExceptionGuard(
                    exception_type=inferred_exc,
                    category="guarda_helper",
                    condition=call_text,
                    line=lineno,
                    source="static-source",
                )
            )
            wit_preconditions.append(f"Guard helper {call_text} may throw {inferred_exc} (line {lineno})")

        catch_match = CATCH_RE.search(stripped)
        if catch_match:
            caught = catch_match.group(1).strip()
            guards.append(
                ExceptionGuard(
                    exception_type=caught,
                    category="tratador_catch",
                    condition=f"catch ({caught})",
                    line=lineno,
                    source="static-source",
                )
            )
            wit_preconditions.append(f"Handles {caught} in catch block (line {lineno})")

    unique_precs = list(dict.fromkeys(wit_preconditions))
    return WITContext(
        method=method,
        guards=guards,
        wit_preconditions=unique_precs,
        has_exceptional_behavior=bool(guards or unique_precs),
    )
