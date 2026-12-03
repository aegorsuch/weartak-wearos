from pathlib import Path
import re
import unittest


ROOT = Path(__file__).resolve().parents[2]


class GradleCredentialsTests(unittest.TestCase):
    def test_only_gradle_jobs_request_ephemeral_credentials(self):
        ci = (ROOT / ".gitlab-ci.yml").read_text()
        self.assertIn("project: devsecops/gitlab-ci-common", ci)
        self.assertIn("file: /template/artifactory_token_service.yml", ci)
        self.assertIn("\nbefore_script: []", ci)
        self.assertIn("extends: .artifactory_service_create_token_no_depends_bash", ci)
        self.assertIn("!reference [.artifactory_service_create_token_no_depends_bash, before_script]", ci)
        self.assertNotIn("extends: .artifactory_service_create_token_bash\n", ci)
        self.assertIn('ARTIFACTORY_PASSWORD="$CI_JOB_ARTIFACTORY_TOKEN"', ci)
        for job in ("build_plugin_sdk", "android_host_regression", "host_lint_debug", "agp_resolution_diagnostic", ".release_build"):
            block = re.search(rf"(?ms)^{re.escape(job)}:\n(.*?)(?=^\S|\Z)", ci).group(1)
            self.assertIn("extends: .artifactory_credentials", block)
        release = ci.split("\n.release_build:", 1)[1].split("\nmain_release:", 1)[0]
        self.assertIn("!reference [.artifactory_credentials, before_script]", release)
        for job in ("release_publisher_tests", "publish_personal_github_main"):
            block = re.search(rf"(?ms)^{job}:\n(.*?)(?=^\S|\Z)", ci).group(1)
            self.assertNotIn(".artifactory_credentials", block)

    def test_runtime_resolver_uses_same_credential_gated_mirror(self):
        settings = (ROOT / "settings.gradle").read_text()
        self.assertEqual(4, settings.count(".find { it != null && !it.isBlank() }"))
        self.assertIn("if (takUser && takPass) {\n    gradle.ext.takArtifactoryUrl", settings)
        build = (ROOT / "app" / "build.gradle").read_text()
        self.assertIn("if (gradle.ext.has('takArtifactoryUrl'))", build)
        for prop, extra in (("id", "'takArtifactory'"), ("url", "gradle.ext.takArtifactoryUrl"),
                            ("username", "gradle.ext.takArtifactoryUser"),
                            ("password", "gradle.ext.takArtifactoryPassword")):
            self.assertIn(f"test.systemProperty 'robolectric.dependency.repo.{prop}', {extra}", build)

    def test_token_exchange_bounds_curl_timeouts_and_preserves_curlrc(self):
        ci = (ROOT / ".gitlab-ci.yml").read_text()
        creds = ci.split("\n.artifactory_credentials:", 1)[1].split("\nbuild_plugin_sdk:", 1)[0]
        self.assertIn(".curlrc.ci-backup", creds)
        self.assertIn("connect-timeout = 10", creds)
        match = re.search(r"max-time\s*=\s*(\d+)", creds)
        self.assertIsNotNone(match)
        max_time = int(match.group(1))
        self.assertLessEqual(max_time, 30)
        self.assertIn("trap 'if [ -f \"$HOME/.curlrc.ci-backup\" ]", creds)
        self.assertIn("trap - EXIT", creds)
        self.assertIn('[ -z "$CI_JOB_ARTIFACTORY_TOKEN" ] || [ "$CI_JOB_ARTIFACTORY_TOKEN" = "null" ]', creds)

    def test_curlrc_trap_restoration_behavior(self):
        import shutil
        import subprocess
        import tempfile

        sh_path = shutil.which("sh")
        if not sh_path:
            self.skipTest("sh not available in PATH")

        # 1. Behavioral test: failure restores original .curlrc
        with tempfile.TemporaryDirectory() as tmpdir:
            home = Path(tmpdir).resolve()
            curlrc = home / ".curlrc"
            curlrc.write_text("proxy = http://example.com\n")
            script = f"""
export HOME='{home.as_posix()}'
if [ -f "$HOME/.curlrc" ]; then
  cp "$HOME/.curlrc" "$HOME/.curlrc.ci-backup"
fi
printf '\\nconnect-timeout = 10\\nmax-time = 25\\n' >> "$HOME/.curlrc"
trap 'if [ -f "$HOME/.curlrc.ci-backup" ]; then mv -f "$HOME/.curlrc.ci-backup" "$HOME/.curlrc"; else rm -f "$HOME/.curlrc"; fi' EXIT
exit 1
"""
            res = subprocess.run([sh_path, "-c", script], capture_output=True, text=True)
            self.assertEqual(res.returncode, 1)
            self.assertEqual(curlrc.read_text().strip(), "proxy = http://example.com")
            self.assertFalse((home / ".curlrc.ci-backup").exists())

        # 2. Behavioral test: failure without initial .curlrc removes modified .curlrc
        with tempfile.TemporaryDirectory() as tmpdir:
            home = Path(tmpdir).resolve()
            curlrc = home / ".curlrc"
            script = f"""
export HOME='{home.as_posix()}'
if [ -f "$HOME/.curlrc" ]; then
  cp "$HOME/.curlrc" "$HOME/.curlrc.ci-backup"
fi
printf '\\nconnect-timeout = 10\\nmax-time = 25\\n' >> "$HOME/.curlrc"
trap 'if [ -f "$HOME/.curlrc.ci-backup" ]; then mv -f "$HOME/.curlrc.ci-backup" "$HOME/.curlrc"; else rm -f "$HOME/.curlrc"; fi' EXIT
exit 42
"""
            res = subprocess.run([sh_path, "-c", script], capture_output=True, text=True)
            self.assertEqual(res.returncode, 42)
            self.assertFalse(curlrc.exists())
            self.assertFalse((home / ".curlrc.ci-backup").exists())

    def test_git_repository_url_sanitizes_credentials(self):
        build = (ROOT / "build.gradle").read_text()
        self.assertIn('System.getenv("CI_PROJECT_URL")', build)
        self.assertIn('replaceFirst(/:\/\/[^@]+@/, "://")', build)

    def test_cache_writer_is_strictly_controlled_and_pull_by_default(self):
        ci = (ROOT / ".gitlab-ci.yml").read_text()
        top_cache = ci.split("\ncache:", 1)[1].split("\nstages:", 1)[0]
        self.assertNotIn("pull-push", top_cache)
        self.assertIn("policy: pull", top_cache)
        self.assertIn(".gradle/caches/8.14.5/", top_cache)
        self.assertIn(".gradle/caches/build-cache-1/", top_cache)
        self.assertNotIn("transforms-3", top_cache)
        reg_cache = ci.split("\nandroid_host_regression:", 1)[1].split("\nverify_tak_sdk_source_access:", 1)[0]
        self.assertIn("policy: pull-push", reg_cache)
        self.assertIn(".gradle/caches/8.14.5/", reg_cache)
        for py_job in ("release_publisher_tests", "wear_version_check", "publish_personal_github_main", "changelog_draft"):
            block = ci.split(f"\n{py_job}:", 1)[1].split("\n\n", 1)[0]
            self.assertIn("cache: []", block)


if __name__ == "__main__":
    unittest.main()
