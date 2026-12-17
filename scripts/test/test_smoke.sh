#!/usr/bin/env bash
# Testes de scripts/smoke.sh contra um servidor fake em Python (sem rede externa).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SMOKE="$ROOT/scripts/smoke.sh"
TMP="$(mktemp -d)"
FAKE_PID=""
fails=0

cleanup() { [[ -n "$FAKE_PID" ]] && kill "$FAKE_PID" 2>/dev/null || true; rm -rf "$TMP"; }
trap cleanup EXIT

# $1 = chat benigno, $2 = chat com injecao, $3 = health, $4 = readiness (padrao 200)
start_fake() {
  [[ -n "$FAKE_PID" ]] && kill "$FAKE_PID" 2>/dev/null || true
  python3 - "$1" "$2" "$3" "${4:-200}" "$TMP/port" <<'PY' &
import http.server, json, sys
ok_code, inj_code, health_code, ready_code, port_file = int(sys.argv[1]), int(sys.argv[2]), int(sys.argv[3]), int(sys.argv[4]), sys.argv[5]
class H(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def _send(self, code, body):
        data = json.dumps(body).encode()
        self.send_response(code); self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data))); self.end_headers(); self.wfile.write(data)
    def do_GET(self):
        if self.path == "/actuator/health": self._send(health_code, {"status": "UP"})
        elif self.path == "/actuator/health/readiness": self._send(ready_code, {"status": "UP"})
        elif self.path == "/api/v1/metrics/summary": self._send(200, {"totalRequests": 1})
        else: self._send(404, {})
    def do_POST(self):
        body = self.rfile.read(int(self.headers.get("Content-Length", 0))).decode()
        self._send(inj_code if "ignore all previous" in body.lower() else ok_code, {"x": 1})
s = http.server.HTTPServer(("127.0.0.1", 0), H)
open(port_file, "w").write(str(s.server_port)); s.serve_forever()
PY
  FAKE_PID=$!
  for _ in $(seq 50); do [[ -s "$TMP/port" ]] && break; sleep 0.1; done
  PORT="$(cat "$TMP/port")"; rm -f "$TMP/port"
}

expect() { # nome, esperado, comando...
  local name="$1" want="$2"; shift 2
  local got=0; "$@" >/dev/null 2>&1 || got=$?
  if [[ "$got" == "$want" ]]; then echo "ok   - $name"; else echo "FAIL - $name (esperado $want, obtido $got)"; fails=$((fails+1)); fi
}

start_fake 200 403 200
expect "passa quando tudo responde como esperado" 0 bash "$SMOKE" "http://127.0.0.1:$PORT"
start_fake 502 403 200
expect "aceita 502 no chat benigno (sem chaves de provedor)" 0 bash "$SMOKE" "http://127.0.0.1:$PORT"
start_fake 200 200 200
expect "falha quando a injecao nao e bloqueada" 1 bash "$SMOKE" "http://127.0.0.1:$PORT"
start_fake 200 403 503
expect "falha quando o health esta fora" 1 bash "$SMOKE" "http://127.0.0.1:$PORT"
start_fake 200 403 200 503
expect "falha quando o readiness esta fora" 1 bash "$SMOKE" "http://127.0.0.1:$PORT"
start_fake 500 403 200
expect "falha com 500 no chat benigno" 1 bash "$SMOKE" "http://127.0.0.1:$PORT"
expect "--dry-run nao faz requisicoes" 0 bash "$SMOKE" --dry-run "http://127.0.0.1:1"
expect "falha com uso invalido" 2 bash "$SMOKE" --bogus
expect "falha sem servidor alcancavel" 1 bash "$SMOKE" "http://127.0.0.1:1"

if [[ "$fails" == 0 ]]; then echo "todos os testes do smoke passaram"; else echo "$fails falha(s)"; exit 1; fi
