#!/usr/bin/env bash
# Runs FamLogic behind real reverse proxies with the settings in docs/BehindAProxy.md (deploy/proxy/) and makes the
# calls the Android app makes: the setup check, sign-in, the live-update stream (which must arrive at once and stay
# alive), and a file upload (large, and over the limit). Also proves the check can fail: nginx with its default
# settings refuses the same upload. Needs Docker, curl and jq. Used by CI; safe to run by hand. Made-up data only.
set -euo pipefail
cd "$(dirname "$0")/../.."
export FAMLOGIC_HOST_PORT=18093 FAMLOGIC_SETUP_PASSWORD="drill setup password"
c() { docker compose -f deploy/docker-compose.yml -p famlogic-proxy-drill "$@"; }
work="$(mktemp -d)"
names=(drill-nginx drill-caddy drill-traefik drill-nginx-default)
cleanup() {
  c logs --tail 20 server 2>/dev/null || true
  for n in "${names[@]}"; do docker logs --tail 10 "$n" 2>/dev/null || true; docker rm -f "$n" >/dev/null 2>&1 || true; done
  c down -v 2>/dev/null || true
  rm -rf "$work"
}
trap cleanup EXIT
step() { printf '\n== %s\n' "$*"; }
fail() { echo "FAILED: $*"; exit 1; }
UA='okhttp/4.12.0'   # what the Android app announces itself as; some proxies filter on this

step "start FamLogic and set it up"
c up --build -d
for _ in $(seq 100); do curl -fs "127.0.0.1:$FAMLOGIC_HOST_PORT/readyz" >/dev/null && break; sleep 0.3; done
curl -fs -X POST "127.0.0.1:$FAMLOGIC_HOST_PORT/v1/setup" -H 'content-type: application/json' \
  -d "{\"username\":\"drill-admin\",\"password\":\"a long drill password\",\"setupPassword\":\"$FAMLOGIC_SETUP_PASSWORD\",\"groupName\":\"Cedar household\",\"deviceName\":\"drill\",\"deviceKind\":\"web\"}" >/dev/null

step "start the proxies"
docker run -d --name drill-nginx --network host -v "$PWD/deploy/proxy/nginx.conf:/etc/nginx/nginx.conf:ro" nginx:1.27-alpine >/dev/null
docker run -d --name drill-caddy --network host -v "$PWD/deploy/proxy/Caddyfile:/etc/caddy/Caddyfile:ro" caddy:2 >/dev/null
docker run -d --name drill-traefik --network host \
  -v "$PWD/deploy/proxy/traefik-static.yml:/etc/traefik/traefik.yml:ro" -v "$PWD/deploy/proxy/traefik-dynamic.yml:/etc/traefik/dynamic.yml:ro" traefik:v3.1 >/dev/null
# The control: nginx as it comes, with no settings for FamLogic.
printf 'events {}\nhttp { server { listen 18104; location / { proxy_pass http://127.0.0.1:18093; } } }\n' >"$work/default.conf"
docker run -d --name drill-nginx-default --network host -v "$work/default.conf:/etc/nginx/nginx.conf:ro" nginx:1.27-alpine >/dev/null

head -c 5242880 /dev/zero | tr '\0' 'a' >"$work/five.txt"
head -c 27262976 /dev/zero | tr '\0' 'a' >"$work/twentysix.txt"

wait_for() { for _ in $(seq 100); do [ "$(curl -s -o /dev/null -w '%{http_code}' -H "User-Agent: $UA" "127.0.0.1:$1/healthz")" = 200 ] && return; sleep 0.3; done; fail "nothing answered on port $1"; }

drill() { # name port
  local name=$1 port=$2 b="127.0.0.1:$2"
  step "$name: the calls the Android app makes"
  wait_for "$port"
  code=$(curl -s -o "$work/setup.json" -w '%{http_code}' -H "User-Agent: $UA" "$b/v1/setup")
  [ "$code" = 200 ] || fail "$name: /v1/setup answered $code"
  jq -e '.needsSetup == false' "$work/setup.json" >/dev/null || fail "$name: /v1/setup did not come back as FamLogic's answer"
  token=$(curl -fs -X POST "$b/v1/session" -H "User-Agent: $UA" -H 'content-type: application/json' \
    -d '{"username":"drill-admin","password":"a long drill password","deviceName":"drill phone","deviceKind":"android"}' | jq -r .token)
  [ -n "$token" ] && [ "$token" != null ] || fail "$name: sign-in through the proxy failed"
  group=$(curl -fs "$b/v1/groups" -H "User-Agent: $UA" -H "authorization: Bearer $token" | jq -r '.groups[0].groupId // .[0].groupId')
  [ -n "$group" ] && [ "$group" != null ] || fail "$name: could not list groups"

  # live updates: the first line must arrive at once, and the stream must still be open after the keep-alive interval
  curl -sN --max-time 20 -H "User-Agent: $UA" -H 'accept: text/event-stream' -H "authorization: Bearer $token" "$b/v1/events" >"$work/$name.sse" || true
  grep -q '^: connected' "$work/$name.sse" || fail "$name: the live stream never started"
  grep -q '^: keep-alive' "$work/$name.sse" || fail "$name: the live stream did not stay open for 20 seconds"

  # uploads: 5 MiB goes through, 26 MiB is refused by FamLogic itself (its own words), not by the proxy
  code=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$b/v1/groups/$group/blobs?purpose=drill&name=five.txt" \
    -H "User-Agent: $UA" -H "authorization: Bearer $token" -H 'content-type: text/plain' --data-binary "@$work/five.txt")
  [ "$code" = 201 ] || fail "$name: a 5 MiB upload answered $code"
  code=$(curl -s -o "$work/big.json" -w '%{http_code}' -X POST "$b/v1/groups/$group/blobs?purpose=drill&name=big.txt" \
    -H "User-Agent: $UA" -H "authorization: Bearer $token" -H 'content-type: text/plain' --data-binary "@$work/twentysix.txt")
  [ "$code" = 413 ] && grep -q 'too large' "$work/big.json" || fail "$name: a 26 MiB upload answered $code, not FamLogic's own refusal"
  echo "$name ok"
}

drill nginx 18101
drill caddy 18102
drill traefik 18103

step "the control: nginx with its defaults must fail the 5 MiB upload"
wait_for 18104
token=$(curl -fs -X POST "127.0.0.1:18104/v1/session" -H 'content-type: application/json' \
  -d '{"username":"drill-admin","password":"a long drill password","deviceName":"drill phone","deviceKind":"android"}' | jq -r .token)
group=$(curl -fs "127.0.0.1:18104/v1/groups" -H "authorization: Bearer $token" | jq -r '.groups[0].groupId // .[0].groupId')
code=$(curl -s -o /dev/null -w '%{http_code}' -X POST "127.0.0.1:18104/v1/groups/$group/blobs?purpose=drill&name=five.txt" \
  -H "authorization: Bearer $token" -H 'content-type: text/plain' --data-binary "@$work/five.txt")
[ "$code" = 413 ] || fail "the control should have been refused with 413 by nginx's default limit, got $code"
echo "control ok: default nginx refuses uploads over 1 MiB"
