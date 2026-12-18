#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
out=$(mktemp -d "$PWD/wit-check-out-demo.XXXXXXXX")
echo "Reports: $out"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
work=$(cd "$work" && pwd -P)
src="$work/src/main/java/demo"
mkdir -p "$src" "$work/src/test/java/demo"
cp examples/ingressos/Bilheteria.java "$src/"
cp examples/ingressos/BilheteriaTest.java "$work/src/test/java/demo/"
git -C "$work" init -q
git -C "$work" add src
git -C "$work" -c user.name=Demo -c user.email=demo@example.org commit -qm base
awk '/return quantidade/ {
    print "        if (quantidade > 6) {"
    print "            throw new IllegalArgumentException(\"Limite de 6 ingressos\");"
    print "        }"
} {print}' examples/ingressos/Bilheteria.java > "$src/Bilheteria.java"
git -C "$work" -c user.name=Demo -c user.email=demo@example.org commit -qam 'Reject purchases above six tickets with IllegalArgumentException'
docker build -q -t witcheck:ingressos .
docker run --rm --network none --read-only --tmpfs /tmp:rw,exec,nosuid,size=2g \
  --user "$(id -u):$(id -g)" --cap-drop ALL --security-opt=no-new-privileges \
  --pids-limit 256 --memory=4g -v "$work:/repo:ro" -v "$PWD/examples/ingressos/responses:/responses:ro" \
  -v "$out:/out" witcheck:ingressos --responses /responses --pit 24 --fail-on-gap
