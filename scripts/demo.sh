#!/usr/bin/env bash
# Reproduce two comparisons without a provider key or any changes to the current repository.
set -euo pipefail
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
work=$(cd "$work" && pwd -P)
out=$(mktemp -d "$PWD/wit-check-out-demo.XXXXXXXX")
mkdir -p "$work/src/main/java/foo" "$work/src/test/java/foo" "$work/regression"
cp examples/boundary/Scale.java "$work/src/main/java/foo/"
cp examples/boundary/ScaleTest.java "$work/src/test/java/foo/"
git -C "$work" init -q
git -C "$work" add src
git -C "$work" -c user.name=Demo -c user.email=demo@example.org commit -qm base
sed 's/x > 10/x > 11/' examples/boundary/Scale.java > "$work/src/main/java/foo/Scale.java"
git -C "$work" -c user.name=Demo -c user.email=demo@example.org commit -qam change
sed 's/apply(12)/apply(11)/' examples/replay/*.txt > "$work/regression/bc13f025715ae7d6dcce.txt"
docker build -t witcheck:demo .
run_demo() {
    mkdir "$out/$1"
    docker run --rm --network none --read-only --tmpfs /tmp:rw,exec,nosuid,size=2g \
        --user "$(id -u):$(id -g)" --cap-drop ALL --security-opt=no-new-privileges \
        --pids-limit 256 --memory=4g -v "$work:/repo:ro" -v "$2:/responses:ro" \
        -v "$out/$1:/out" witcheck:demo --responses /responses --pit 2 --strict --fail-on-gap
}
run_demo boundary "$PWD/examples/replay"
rc=0
run_demo regression "$work/regression" || rc=$?
test "$rc" = 1
grep -q 'POSSIBLE_REGRESSION' "$out/regression/wit-check-report.json"
grep -q '"KILLED"' "$out/boundary/wit-check-report.json"
grep -q '"SURVIVED"' "$out/boundary/wit-check-report.json"
echo "Reports: $out"
