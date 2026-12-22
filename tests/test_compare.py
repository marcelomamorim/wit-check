"""The optional real-engine test runs offline after bootstrap."""

import json
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

from wit_check.__main__ import main
from wit_check.compare import annotations, measure, prompt
from wit_check.evidence import finalize

ROOT = Path(__file__).resolve().parents[1]


class ComparisonTest(unittest.TestCase):
    def test_signature_matching_and_prompts(self):
        with tempfile.TemporaryDirectory() as d:
            f = Path(d) / "wit.json"
            f.write_text(
                json.dumps(
                    {
                        "classes": [
                            {
                                "methods": [
                                    {
                                        "qualifiedSignature": "a.X.f(int, int)",
                                        "pathCojunction": "x < 0",
                                    },
                                    {
                                        "qualifiedSignature": "a.X.f(long)",
                                        "pathCojunction": "y < 1",
                                    },
                                ]
                            }
                        ]
                    }
                )
            )
            entries = annotations(None, None, None, f)
            m = {
                "signature": "a.X.f(int,int)",
                "wit": entries["a.X.f(int,int)"],
                "source": "...",
                "cfg": [],
                "branches_to_sites": [],
            }
            r = {"key": "a.X#f(II)V", "after": m}
            self.assertNotIn("x < 0", prompt(r, "baseline", ""))
            self.assertIn("x < 0", prompt(r, "wit", ""))
            self.assertNotIn("y < 1", prompt(r, "wit", ""))

    def test_failed_measurements_are_unknown(self):
        m = {"cfg": [{"id": 0, "tags": ["HANDLER"], "next": [], "line": 10}]}
        measure(m, "x", "SUITE_ERROR", set(), set())
        self.assertIsNone(m["cfg"][0]["existing"])
        self.assertEqual(measure({"cfg": []}, "x", "PASS", set(), set()), "UNMAPPED")

    def test_generated_oracles_are_matched_only_to_points_reached_by_their_test(self):
        record = {
            "framework": "junit4",
            "after": {
                "cfg": [{"generated": True}, {"generated": True}, {"generated": True}],
                "traced_test": {"hits_by_test": {
                    "demo.GeneratedTest.invalid": [0, 2],
                    "demo.GeneratedTest.capacity": [1],
                }},
            },
            "evidence": {"points": [
                {"node": 0, "exception": "IllegalArgumentException"},
                {"node": 1, "exception": "IllegalStateException"},
                {"node": 2, "exception": "IllegalStateException"},
            ]},
            "oracle_candidates": [
                ["demo.GeneratedTest", "invalid", "java.lang.IllegalArgumentException"],
                ["demo.GeneratedTest", "capacity", "java.lang.IllegalStateException"],
            ],
        }
        finalize(record)
        self.assertEqual(
            [p["oracle"] for p in record["evidence"]["points"]],
            ["MATCH", "MATCH", "INCONCLUSIVE"],
        )

    @unittest.skipUnless(
        os.getenv("WIT_INTEGRATION") == "1", "requires bootstrapped Java tools"
    )
    def test_probe_backward_jump_to_branch_destination(self):
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp)
            src = out / "Loop.java"
            src.write_text("""
                public class Loop {
                    static int run(int x) {
                        if (x < 0) throw new IllegalArgumentException();
                        while (x > 0) x--;
                        return x;
                    }
                    public static void main(String[] args) {
                        if (run(3) != 0) throw new AssertionError();
                    }
                }
            """)
            key = "Loop#run(I)I"
            selected = out / "selected"
            selected.write_text(key)
            cp = os.pathsep.join(
                map(
                    str,
                    [out, ROOT / ".wit-tools/asm.jar", ROOT / ".wit-tools/tree.jar"],
                )
            )
            java = ROOT / "wit_check/java"
            subprocess.run(
                [
                    "javac",
                    "--release",
                    "17",
                    "-cp",
                    cp,
                    "-d",
                    out,
                    java / "Inspect.java",
                    java / "Probe.java",
                    src,
                ],
                check=True,
            )
            graph = subprocess.check_output(
                ["java", "-cp", cp, "Inspect", "probe", out, out, selected], text=True
            )
            self.assertIn("ATHROW", graph)
            trace = subprocess.check_output(
                ["java", "-cp", cp, "Loop"], stderr=subprocess.STDOUT, text=True
            )
            self.assertEqual(trace.count("WITCHECK-EDGE " + key), 3)

    @unittest.skipUnless(
        os.getenv("WIT_INTEGRATION") == "1", "requires bootstrapped Java tools"
    )
    def test_real_pair(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)

            def git(*args):
                subprocess.run(
                    [
                        "git",
                        "-c",
                        "user.name=Test",
                        "-c",
                        "user.email=test@example.org",
                        *args,
                    ],
                    cwd=root,
                    check=True,
                    stdout=subprocess.PIPE,
                )

            git("init", "-q")
            for group, filename in [("test", "ScaleTest.java"), ("main", "Scale.java")]:
                src = root / "src" / group / "java/foo" / filename
                src.parent.mkdir(parents=True)
                src.write_bytes((ROOT / "examples/boundary" / filename).read_bytes())
            git("add", "src")
            git("commit", "-qm", "Initial implementation")
            src.write_text(src.read_text().replace("x > 10", "x > 11"))
            git("commit", "-qam", "Change upper bound")
            out = root / "output"
            options = [
                "compare",
                "--repo",
                str(root),
                "--output-dir",
                str(out),
                "--strict",
                "--fail-on-gap",
            ]
            rc = main(
                options + ["--responses", str(ROOT / "examples/replay"), "--pit", "12"]
            )
            report = json.loads((out / "wit-check-report.json").read_text())
            self.assertEqual(rc, 0)
            self.assertEqual(report["suites"], ["PASS", "PASS"])
            (change,) = report["changes"]
            self.assertEqual(change["result"], "PASS")
            self.assertEqual(
                {v["verdict"] for v in change["mutants"]}, {"KILLED", "SURVIVED"}
            )
            for side, limit in [("before", 10), ("after", 11)]:
                m = change[side]
                self.assertIn(f"x > {limit}", str(m["wit"]))
                self.assertEqual(len(m["branches_to_sites"]), 3)
                self.assertEqual(sum(x["existing"] for x in m["branches_to_sites"]), 1)
                self.assertEqual(len(m["traced_test"]["branches_to_sites"]), 2)
            response = change["case"] + ".txt"
            (root / response).write_text(
                (ROOT / "examples/replay" / response)
                .read_text()
                .replace("apply(12)", "apply(11)")
            )
            self.assertEqual(main(options + ["--responses", str(root)]), 1)
            updated = json.loads((out / "wit-check-report.json").read_text())
            self.assertEqual(updated["changes"][0]["result"], "POSSIBLE_REGRESSION")
            self.assertNotIn("mutants", updated["changes"][0])
