#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd -P)
cd "$here/../.."
outdir=$(mktemp -d "$PWD/wit-check-out-demo.XXXXXXXX")
echo "Reports: $outdir"
docker build -q -t witcheck:lang121 .
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
git init -q lang
base=8bb3526317408fba3ae351719feb68703aa5fdbb
head=bec30ff404ea52b822ee47d9e6271b789697c19c
git -C lang fetch -q --depth=2 https://github.com/apache/commons-lang.git refs/pull/121/head
test "$(git -C lang rev-parse FETCH_HEAD)" = "$head"
test "$(git -C lang rev-parse FETCH_HEAD^)" = "$base"
pkg=org/apache/commons/lang3/builder
test "$(git -C lang diff --name-only "$base" "$head")" = "src/main/java/$pkg/DiffBuilder.java"
mkdir -p snapshot/{base,head} deps
git -C lang archive "$base" src/main/java | tar xf - -C deps
for side in base head; do
  ref=${!side}
  echo "$ref" >"snapshot/$side.sha"
  git -C lang archive "$ref" src/main/java/$pkg/DiffBuilder.java src/test/java/$pkg/{DiffBuilderTest,DiffResultTest}.java | tar xf - -C "snapshot/$side"
done
opts=(--rm --user "$(id -u):$(id -g)" --network none --read-only --tmpfs /tmp:rw,exec,nosuid,size=2g --pids-limit 256 --memory=4g --cap-drop ALL --security-opt=no-new-privileges)
docker run "${opts[@]}" -v "$PWD/deps:/deps" --entrypoint sh witcheck:lang121 -c 'find /deps/src/main/java -name "*.java" >/tmp/list && javac -encoding ISO-8859-1 -proc:none --release 8 -d /deps/classes @/tmp/list'
docker run "${opts[@]}" -v "$PWD/deps/classes:/deps:ro" -v "$PWD/snapshot/base/src/test/java:/tests:ro" --entrypoint sh witcheck:lang121 -ec '
  find /tests -name "*.java" >/tmp/tests
  javac -proc:none --release 8 -cp /deps:.wit-tools/junit.jar -d /tmp/classes @/tmp/tests
  java -ea -cp /tmp/classes:/deps:.wit-tools/junit.jar org.junit.platform.console.ConsoleLauncher execute --scan-class-path=/tmp/classes --fail-if-no-tests --disable-ansi-colors --details=summary
' | tee "$outdir/junit-base.txt"
docker run "${opts[@]}" -v "$PWD/snapshot:/repo:ro" -v "$PWD/deps/classes:/deps:ro" -v "$here/responses:/responses:ro" -v "$outdir:/out" witcheck:lang121 --snapshots /repo --classpath /deps --release 8 --intent 'Reject null field names when appending Object or Object[]' --responses /responses
python3 "$here/verify.py" "$outdir/wit-check-report.json"
