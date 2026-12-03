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

    def test_token_exchange_uses_bounded_helper(self):
        ci = (ROOT / ".gitlab-ci.yml").read_text()
        creds = ci.split("\n.artifactory_credentials:", 1)[1].split("\nbuild_plugin_sdk:", 1)[0]
        self.assertIn(". ci/artifactory_token.sh", creds)
        self.assertIn("artifactory_token_exchange || exit 1", creds)
        self.assertNotIn(".curlrc", creds)
        self.assertIn('[ -z "$CI_JOB_ARTIFACTORY_TOKEN" ] || [ "$CI_JOB_ARTIFACTORY_TOKEN" = "null" ]', creds)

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
