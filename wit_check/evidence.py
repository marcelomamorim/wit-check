"""Join method-level WIT predicates to distinct bytecode sites and test observations."""

import re
import html
from collections import Counter


def condition(w):
    match = re.search(r"\bnew\s+([\w.$]+)", w.get("exception", ""))
    typ = match[1] if match else w.get("exception", "")
    guard = w.get("simplifiedPathConjunction") or w.get("pathCojunction", "")
    return typ, guard.strip()


def assess(candidates, test, expected):
    kinds = set()
    for cls, name, kind in candidates:
        if (
            not test
            or cls in test
            and re.search(r"(?<!\w)" + re.escape(name) + r"(?!\w)", test)
        ):
            kinds.add(kind)
    if len(kinds) != 1 or not expected:
        return "INCONCLUSIVE"
    k = kinds.pop()
    if k == expected or ("." not in expected and k.split(".")[-1] == expected):
        return "MATCH"
    if k in (
        "java.lang.Exception",
        "java.lang.Throwable",
        "java.lang.RuntimeException",
    ):
        return "BROAD"
    return "INCONCLUSIVE"


def observe(r, old, new, oracles, diff):
    prior = {condition(w) for w in (old or {}).get("wit", [])}
    new_conditions = []
    for w in new["wit"]:
        typ, guard = condition(w)
        if not typ or not guard or w.get("maybe") is not False:
            continue
        if (typ, guard) not in prior and diff:
            new_conditions.append([typ, guard])
    evidence = r["evidence"] = {"added": new_conditions, "points": []}
    for n in new["cfg"]:
        if "ATHROW" not in n["tags"]:
            continue
        line = n["line"]
        preds = [
            w
            for w in new["wit"]
            if w.get("throwingLine") == line and w.get("maybe") is False
        ]
        same = [v for v in new["cfg"] if v["line"] == line and "ATHROW" in v["tags"]]
        typ, guard = condition(preds[0]) if len(preds) == len(same) == 1 else ("", "")
        checks = {
            t: assess(oracles, t, typ)
            for t, h in new.get("tests", {}).items()
            if n["id"] in h
        }
        evidence["points"].append(
            dict(
                node=n["id"],
                line=line,
                existing=n.get("existing"),
                exception=typ,
                guard=guard,
                checks=checks,
            )
        )
    evidence["survivors"] = [
        x["description"] + " @" + str(x["line"])
        for x in r.get("mutants", [])
        if x["existing"] == "SURVIVED"
    ]


def finalize(r):
    summary = Counter()
    for x in r.get("mutants", []):
        a, g = x["existing"], x["generated"]
        killed = a.startswith("KILLED_")
        valid = a in ("SURVIVED", "NO_COVERAGE") or killed
        x["combined"] = (
            a
            if killed or not valid or g == "NOT_EVALUATED"
            else (a if g == "NO_COVERAGE" else g)
        )
        summary["total"] += 1
        if not valid:
            summary["inconclusive"] += 1
            continue
        if killed:
            summary["initial_kills"] += 1
        if not killed and g.startswith("KILLED_"):
            summary["added_" + a] += 1
        if x["combined"].startswith("KILLED_"):
            summary["combined_kills"] += 1
        summary[x["combined"]] += 1
    r["mutation_summary"] = dict(summary)
    m = r.get("after") or {}
    for p in r.get("evidence", {}).get("points", []):
        n = m["cfg"][p["node"]]
        p["generated"] = n.get("generated")
        p["oracle"] = "NOT_EVALUATED"
        if not p["generated"]:
            continue
        candidates = r.get("oracle_candidates", [])
        if r.get("framework") == "standalone":
            p["oracle"] = assess(candidates, None, p["exception"])
            continue
        trace = m.get("traced_test", {}).get("hits_by_test", {})
        checks = {
            test: assess(candidates, test, p["exception"])
            for test, offsets in trace.items()
            if p["node"] in offsets
        }
        p["generated_checks"] = checks
        p["oracle"] = (
            "MATCH" if "MATCH" in checks.values()
            else "BROAD" if checks and all(value == "BROAD" for value in checks.values())
            else "INCONCLUSIVE"
        )



def summary_rows(data):
    rows = []
    for r in data["changes"]:
        counts = r["mutation_summary"]
        if not counts:
            continue
        rows.append(
            "| `"
            + r["case"]
            + "` | "
            + " | ".join(
                str(counts.get(k, 0))
                for k in (
                    "total",
                    "initial_kills",
                    "combined_kills",
                    "added_SURVIVED",
                    "added_NO_COVERAGE",
                    "inconclusive",
                )
            )
            + " |"
        )
    return (
        [
            "",
            "## Mutation · incremental evidence",
            "",
            "| Case | Panel | Existing kills | Union | From survivors | From uncovered | Baseline unknown |",
            "|---|---|---|---|---|---|---|",
            *rows,
        ]
        if rows
        else []
    )


def render(data, path):
    esc = lambda x: html.escape(str(x))
    rows = []
    for r in data["changes"]:
        points = r.get("evidence", {}).get("points", [])
        body = "".join(
            f'<tr><td>{p["line"]}</td><td>{esc(p["guard"] or "—")}</td><td>{esc(p["existing"])}</td><td>{esc(p["generated"])}</td><td>{esc(p["oracle"])}</td></tr>'
            for p in points
        )
        mutations = "".join(
            f'<tr><td>{x["line"]}</td><td>{esc(x["description"])}</td><td>{esc(x["existing"])}</td><td>{esc(x["generated"])}</td><td>{esc(x["combined"])}</td></tr>'
            for x in r.get("mutants", [])
        )
        rows.append(
            f'<section><h2>{esc(r["key"])}</h2><b>{esc(r["result"])}</b><h3>ATHROW</h3><table><tr><th>Linha<th>Condição WIT<th>Suíte<th>Novo teste<th>Oráculo novo</tr>{body}</table><h3>Mutantes</h3><table><tr><th>Linha<th>Alteração<th>Suíte<th>Novo teste<th>União</tr>{mutations}</table></section>'
        )
    path.write_text(
        """<!doctype html><html lang="pt-BR"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>WITCheck</title>
<style>body{margin:4% auto;padding:0 4%;max-width:1060px;background:#191919;color:#eee;font:16px/1.6 system-ui}section{overflow:auto;border-top:1px solid #666;padding:24px 0}h1,b{color:#ffbc61}h2{font:16px monospace;overflow-wrap:anywhere}table{width:100%;text-align:left;border-collapse:collapse}td,th{padding:8px;border-bottom:1px solid #444}th{color:#95e3b8}</style>
<h1>WITCheck</h1><p>True = atingido · False = sem alcance · None = sem medição. MATCH indica uma verificação de tipo reconhecida, sem provar o contrato completo.</p>"""
        + "".join(rows)
        + "</html>",
        encoding="utf8",
    )
