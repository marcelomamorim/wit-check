#!/usr/bin/env bash
# Run two hand-written exception checks against two actual Apache commits.
set -euo pipefail
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
work=$(cd "$work" && pwd -P)
out=$(mktemp -d "$PWD/wit-check-out-demo.XXXXXXXX")
echo "Reports: $out"
base=fab24443938b17b71eedc19fd3aa0267e98f7dcf
head=f5023f3201125a88e52902cd61a117ad2a76ac3b
git -C "$work" init -q
git -C "$work" fetch --no-tags --depth=2 https://github.com/apache/commons-numbers.git "$head"
test "$(git -C "$work" rev-parse "$head^")" = "$base"
docker build -q -t witcheck:primes .
docker run --rm --user "$(id -u):$(id -g)" --network none --read-only \
  --tmpfs /tmp:rw,exec,nosuid,size=2g --pids-limit 256 --memory=4g \
  --cap-drop ALL --security-opt=no-new-privileges \
  -v "$work:/repo:ro" -v "$PWD/docs/replay:/responses:ro" -v "$out:/out" \
  witcheck:primes --base "$base" --head "$head" \
  --src commons-numbers-primes/src/main/java \
  --tests commons-numbers-primes/src/test/java --pit 2 --responses /responses --strict
