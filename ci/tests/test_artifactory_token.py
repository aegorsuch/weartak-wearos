import os
import shutil
import stat
import subprocess
import sys
import tempfile
import threading
import time
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
HELPER = ROOT / "ci" / "artifactory_token.sh"
JWT = "jwt-secret-value"
RESPONSE_TOKEN = "token-secret-value"


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        server = self.server
        body = self.rfile.read(int(self.headers.get("Content-Length", 0))).decode()
        server.requests.append(body)
        index = len(server.requests) - 1
        delay, status = server.plan[min(index, len(server.plan) - 1)]
        time.sleep(delay)
        payload = ('{"access_token":"%s"}' % RESPONSE_TOKEN).encode() if status == 200 else b'{"error":"body-secret"}'
        try:
            self.send_response(status)
            self.send_header("Content-Length", str(len(payload)))
            self.end_headers()
            self.wfile.write(payload)
        except OSError:
            pass

    def log_message(self, *args):
        pass


class TokenExchangeTests(unittest.TestCase):
    def setUp(self):
        self.sh = shutil.which("sh")
        if not self.sh or not shutil.which("curl"):
            self.skipTest("sh and curl required")
        self.tmp = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.path = os.environ["PATH"]
        if not shutil.which("jq"):
            shim = self.tmp / "bin"
            shim.mkdir()
            jq = shim / "jq"
            py = Path(sys.executable).as_posix()
            jq.write_text(
                f"#!/bin/sh\nexec '{py}' -c 'import json,sys; v=json.load(open(sys.argv[-1])).get(\"access_token\"); "
                "print(v if v else \"\")' \"$@\"\n"
            )
            jq.chmod(jq.stat().st_mode | stat.S_IEXEC)
            self.path = f"{shim.as_posix()}{os.pathsep}{self.path}"

    def serve(self, plan):
        server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        server.daemon_threads = True
        server.requests = []
        server.plan = plan
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        return server

    def run_helper(self, server, **limits):
        home = self.tmp / "home"
        home.mkdir(exist_ok=True)
        curlrc = home / ".curlrc"
        curlrc.write_text("silent\n")
        env = {
            **os.environ,
            "PATH": self.path,
            "HOME": home.as_posix(),
            "TPC_ATS_JWT": JWT,
            "ARTIFACTORY_TOKEN_SERVICE_URL": f"http://127.0.0.1:{server.server_port}/v1/create-token",
            "ARTIFACTORY_TOKEN_BACKOFF_STEP": "1",
        }
        env.pop("CI_JOB_ARTIFACTORY_TOKEN", None)
        env.update({f"ARTIFACTORY_TOKEN_{k}": str(v) for k, v in limits.items()})
        script = f'. "{HELPER.as_posix()}"; artifactory_token_exchange; rc=$?; echo "rc=$rc token=${{CI_JOB_ARTIFACTORY_TOKEN:-unset}}"'
        started = time.monotonic()
        res = subprocess.run([self.sh, "-c", script], capture_output=True, text=True, env=env, timeout=60)
        elapsed = time.monotonic() - started
        self.assertEqual("silent\n", curlrc.read_text())
        return res.stdout + res.stderr, elapsed

    def test_slow_response_beyond_old_limit_succeeds_without_leaking_secrets(self):
        server = self.serve([(2.5, 200)])
        out, _ = self.run_helper(server, MAX_TIME=10, DEADLINE=20)
        self.assertIn("rc=0 token=" + RESPONSE_TOKEN, out.replace("\r", ""))
        self.assertIn("Token exchange successful", out)
        self.assertRegex(out, r"dns=\S+ connect=\S+ first_byte=\S+ total=\S+ http=200")
        self.assertEqual(1, len(server.requests))
        self.assertIn("CI_JOB_JWT=" + JWT, server.requests[0])
        printed = out.replace("rc=0 token=" + RESPONSE_TOKEN, "")
        self.assertNotIn(RESPONSE_TOKEN, printed)
        self.assertNotIn(JWT, out)

    def test_retries_after_http_failure_then_succeeds(self):
        server = self.serve([(0, 500), (0, 200)])
        out, _ = self.run_helper(server, DEADLINE=20)
        self.assertIn("rc=0", out)
        self.assertEqual(2, len(server.requests))
        self.assertIn("http=500", out)
        self.assertNotIn("body-secret", out)

    def test_total_deadline_bounds_timeouts_and_backoff(self):
        server = self.serve([(30, 200)])
        out, elapsed = self.run_helper(server, MAX_TIME=2, DEADLINE=5)
        self.assertIn("rc=1 token=unset", out)
        self.assertLess(elapsed, 12)
        self.assertNotIn(JWT, out)
        self.assertNotIn(RESPONSE_TOKEN, out)
        self.assertIn("curl_exit=28", out)

    def test_attempt_count_is_capped(self):
        server = self.serve([(0, 500)])
        out, _ = self.run_helper(server, DEADLINE=100, BACKOFF_STEP=0)
        self.assertIn("rc=1 token=unset", out)
        self.assertEqual(6, len(server.requests))

    def test_existing_token_skips_exchange(self):
        server = self.serve([(0, 500)])
        script = f'. "{HELPER.as_posix()}"; CI_JOB_ARTIFACTORY_TOKEN=preset; artifactory_token_exchange; echo "rc=$?"'
        res = subprocess.run([self.sh, "-c", script], capture_output=True, text=True, timeout=30)
        self.assertIn("rc=0", res.stdout)
        self.assertEqual([], server.requests)


if __name__ == "__main__":
    unittest.main()
