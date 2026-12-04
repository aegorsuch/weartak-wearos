import os
import signal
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

    def fixture_env(self, server):
        env = {
            **os.environ,
            "PATH": self.path,
            "TPC_ATS_JWT": JWT,
            "ARTIFACTORY_TOKEN_SERVICE_PROJECT_ID": "fixture-project",
            "ARTIFACTORY_TOKEN_SERVICE_READ_API_TOKEN": "fixture-read-token",
            "ARTIFACTORY_TOKEN_SERVICE_REF": "fixture-ref",
            "ARTIFACTORY_TOKEN_SERVICE_TRIGGER_TOKEN": "fixture-trigger-token",
            "ARTIFACTORY_TOKEN_SERVICE_URL": f"http://127.0.0.1:{server.server_port}/v1/create-token",
        }
        env.pop("CI_JOB_ARTIFACTORY_TOKEN", None)
        for key in ("CONNECT_TIMEOUT", "MAX_TIME", "DEADLINE", "BACKOFF_STEP"):
            env.pop(f"ARTIFACTORY_TOKEN_{key}", None)
        for key in ("HTTP_PROXY", "HTTPS_PROXY", "ALL_PROXY", "http_proxy", "https_proxy",
                    "all_proxy", "NO_PROXY", "no_proxy"):
            env.pop(key, None)
        return env

    def run_helper(self, server, curl_config="silent\n", extra_env=None, **limits):
        home = self.tmp / "home"
        home.mkdir(exist_ok=True)
        curlrc = home / ".curlrc"
        curlrc.write_text(curl_config)
        tempdir = self.tmp / "temporary"
        tempdir.mkdir(exist_ok=True)
        env = {
            **self.fixture_env(server),
            "HOME": home.as_posix(),
            "TMPDIR": tempdir.as_posix(),
            "EXPECTED_TOKEN": RESPONSE_TOKEN,
            "ARTIFACTORY_TOKEN_BACKOFF_STEP": "1",
        }
        env.update(extra_env or {})
        env.update({f"ARTIFACTORY_TOKEN_{k}": str(v) for k, v in limits.items()})
        script = f'. "{HELPER.as_posix()}"; artifactory_token_exchange; rc=$?; if [ "${{CI_JOB_ARTIFACTORY_TOKEN:-}}" = "$EXPECTED_TOKEN" ]; then token=matched; else token=unset; fi; echo "rc=$rc token=$token"'
        started = time.monotonic()
        res = subprocess.run([self.sh, "-c", script], capture_output=True, text=True, env=env, timeout=60)
        elapsed = time.monotonic() - started
        self.assertEqual(curl_config, curlrc.read_text())
        self.assertEqual([], list(tempdir.iterdir()))
        self.assertNotIn("Token exchange preflight:", res.stdout)
        return res.stdout + res.stderr, elapsed

    def test_slow_response_beyond_old_limit_succeeds_without_leaking_secrets(self):
        server = self.serve([(26, 200)])
        out, _ = self.run_helper(server)
        self.assertIn("rc=0 token=matched", out.replace("\r", ""))
        self.assertIn("Token exchange successful", out)
        self.assertRegex(out, r"dns=\S+ connect=\S+ first_byte=\S+ total=\S+ http=200")
        self.assertEqual(1, len(server.requests))
        self.assertIn("CI_JOB_JWT=" + JWT, server.requests[0])
        self.assertNotIn(RESPONSE_TOKEN, out)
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
        self.assertLess(elapsed, 6.5)
        self.assertNotIn(JWT, out)
        self.assertNotIn(RESPONSE_TOKEN, out)
        self.assertIn("curl_exit=28", out)

    def test_attempt_count_is_capped(self):
        server = self.serve([(0, 500)])
        out, _ = self.run_helper(server, DEADLINE=100, BACKOFF_STEP=0)
        self.assertIn("rc=1 token=unset", out)
        self.assertEqual(6, len(server.requests))

    def test_curlrc_retries_cannot_exceed_budget_or_leak_body(self):
        server = self.serve([(30, 200)])
        config = "retry = 20\nretry-delay = 2\ninclude\n"
        out, elapsed = self.run_helper(server, curl_config=config, MAX_TIME=2, DEADLINE=5)
        self.assertIn("rc=1 token=unset", out)
        self.assertLess(elapsed, 6.5)
        self.assertIn("curl_exit=28", out)
        self.assertNotIn(JWT, out)

    def test_loopback_token_service_ignores_inherited_proxy(self):
        service = self.serve([(0, 200)])
        proxy = self.serve([(0, 502)])
        proxy_url = f"http://127.0.0.1:{proxy.server_port}"
        for proxy_var, exclusions in (("http_proxy", {}), ("ALL_PROXY", {"no_proxy": "", "NO_PROXY": ""})):
            with self.subTest(proxy_var=proxy_var):
                out, _ = self.run_helper(service, extra_env={proxy_var: proxy_url, **exclusions},
                                         MAX_TIME=3, DEADLINE=8, BACKOFF_STEP=8)
                self.assertIn("rc=0 token=matched", out)
                self.assertIn("route=direct jwt=present trigger_config=complete proxy_env=present no_proxy_env=absent",
                              out)
                self.assertNotIn(proxy_url, out)
        self.assertEqual(len(service.requests), 2)
        self.assertEqual(proxy.requests, [])

    def test_remote_url_still_uses_configured_proxy(self):
        service = self.serve([(0, 502)])
        proxy = self.serve([(0, 200)])
        proxy_url = f"http://127.0.0.1:{proxy.server_port}"
        for authority in ("token.example.invalid", "localhost:dummy@token.example.invalid"):
            with self.subTest(authority=authority):
                out, _ = self.run_helper(
                    service, extra_env={"http_proxy": proxy_url, "no_proxy": "other.example.invalid",
                                        "ARTIFACTORY_TOKEN_SERVICE_URL": f"http://{authority}/v1/create-token"},
                    MAX_TIME=3, DEADLINE=8, BACKOFF_STEP=8,
                )
                self.assertIn("rc=0 token=matched", out)
                self.assertIn(
                    "route=inherited jwt=present trigger_config=complete proxy_env=present no_proxy_env=present", out
                )
                for value in (proxy_url, authority, "other.example.invalid", JWT, RESPONSE_TOKEN,
                              "fixture-read-token", "fixture-trigger-token", "fixture-project", "fixture-ref"):
                    self.assertNotIn(value, out)
        self.assertEqual(service.requests, [])
        self.assertEqual(len(proxy.requests), 2)

    def test_preflight_reports_missing_inputs_without_changing_request_policy(self):
        service = self.serve([(0, 200)])
        out, _ = self.run_helper(
            service, extra_env={"TPC_ATS_JWT": "", "ARTIFACTORY_TOKEN_SERVICE_READ_API_TOKEN": ""},
        )
        self.assertIn("route=direct jwt=absent trigger_config=incomplete proxy_env=absent no_proxy_env=absent", out)
        self.assertIn("rc=0 token=matched", out)
        self.assertEqual(len(service.requests), 1)

    def test_invalid_limits_fail_before_request(self):
        server = self.serve([(0, 200)])
        for key, value in (("CONNECT_TIMEOUT", 0), ("MAX_TIME", 0), ("DEADLINE", -1),
                           ("BACKOFF_STEP", -1), ("MAX_TIME", ""), ("DEADLINE", "1.5"),
                           ("MAX_TIME", 100000), ("CONNECT_TIMEOUT", 11),
                           ("MAX_TIME", 91), ("DEADLINE", 181)):
            with self.subTest(key=key, value=value):
                out, _ = self.run_helper(server, **{key: value})
                self.assertIn("rc=1 token=unset", out)
        self.assertEqual([], server.requests)

    @unittest.skipIf(os.name == "nt", "process-group signals require POSIX")
    def test_interruption_removes_response_and_preserves_caller_trap(self):
        server = self.serve([(30, 200)])
        tempdir = self.tmp / "temporary"
        tempdir.mkdir()
        marker = self.tmp / "caller-exit"
        env = {
            **self.fixture_env(server),
            "TMPDIR": str(tempdir),
        }
        script = f'trap "echo preserved > \\"{marker}\\"" EXIT; trap "exit 1" TERM; . "{HELPER}"; artifactory_token_exchange'
        proc = subprocess.Popen([self.sh, "-c", script], env=env, stdout=subprocess.DEVNULL,
                                stderr=subprocess.DEVNULL, start_new_session=True)
        try:
            end = time.monotonic() + 10
            while not server.requests and time.monotonic() < end and proc.poll() is None:
                time.sleep(0.05)
            self.assertTrue(server.requests)
            os.killpg(proc.pid, signal.SIGTERM)
            proc.wait(timeout=10)
            end = time.monotonic() + 5
            while list(tempdir.iterdir()) and time.monotonic() < end:
                time.sleep(0.05)
            self.assertEqual([], list(tempdir.iterdir()))
            self.assertEqual("preserved", marker.read_text().strip())
        finally:
            if proc.poll() is None:
                os.killpg(proc.pid, signal.SIGTERM)
                proc.wait(timeout=10)

    def test_existing_token_skips_exchange(self):
        server = self.serve([(0, 500)])
        script = f'. "{HELPER.as_posix()}"; CI_JOB_ARTIFACTORY_TOKEN=preset; artifactory_token_exchange; echo "rc=$?"'
        res = subprocess.run([self.sh, "-c", script], capture_output=True, text=True,
                             env=self.fixture_env(server), timeout=30)
        self.assertIn("rc=0", res.stdout)
        self.assertEqual([], server.requests)


if __name__ == "__main__":
    unittest.main()
