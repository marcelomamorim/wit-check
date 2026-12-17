"""Verify both overloads in a WITCheck replay of Apache Commons Lang PR 121."""
import json
import sys
from pathlib import Path

report = json.loads(Path(sys.argv[1]).read_text())
expected = {
    "e6753e7e99417af95613": 839,
    "b61d11012070e034b7fc": 923,
}
if report["suites"] != ["PASS", "PASS"] or len(report["changes"]) != 2:
    sys.exit("Expected two passing suites and two changed overloads")
for change in report["changes"]:
    line = expected.pop(change["case"])
    old, new = change["before"], change["after"]
    site, = [n for n in new["cfg"] if n["line"] == line and "ATHROW" in n["tags"]]
    if not (
        not old["wit"] and change["wit_added"]
        and any(w["maybe"] is False and w["throwingLine"] == line
                and w["simplifiedPathConjunction"] == "fieldName == null"
                for w in new["wit"])
        and site["existing"] is False and site["generated"] is True
        and old["test"]["status"] == "ASSERTION"
        and new["test"]["status"] == "PASS"
        and change["result"] == "BEHAVIOR_CHANGE"
    ):
        sys.exit("Unexpected evidence for " + change["key"])
    print(f"Verified L{line}: {change['key']}")
