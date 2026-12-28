import fnmatch
import itertools
from pathlib import Path
import re
import shlex
import unittest


ROOT = Path(__file__).resolve().parents[2]


class PipelineWorkflowTests(unittest.TestCase):
    def test_only_duplicate_nondefault_branch_push_is_suppressed(self):
        ci = (ROOT / ".gitlab-ci.yml").read_text(encoding="utf-8")
        block = re.search(r"(?m)^workflow:\n((?:[ \t]+.*\n|\n)+)", ci)[1]
        expression = re.search(r"if: '([^']+)'", block)[1]
        self.assertRegex(block, r"when: never\n\s+- when: always\n")
        self.assertEqual(block.count("if:"), 1)
        # Evaluate the actual GitLab conjunction, not a separately copied policy.
        def suppress(env):
            outcomes = []
            for clause in expression.split(" && "):
                tokens = shlex.split(clause)
                values = [env.get(t[1:], "") if t.startswith("$") else t for t in tokens]
                if len(values) == 1:
                    outcomes.append(bool(values[0]))
                elif len(values) == 3 and values[1] in ("==", "!="):
                    same = values[0] == values[2]
                    outcomes.append(same if values[1] == "==" else not same)
                else:
                    self.fail(f"Unsupported workflow clause: {clause}")
            return all(outcomes)

        sources = ("push", "merge_request_event", "web", "schedule", "trigger",
                   "pipeline", "parent_pipeline", "api", "external", "chat", "webide")
        for source, branch, mr in itertools.product(sources, ("feature", "main", ""), ("", "6739!694")):
            with self.subTest(source=source, branch=branch, open_mr=mr):
                env = dict(CI_PIPELINE_SOURCE=source, CI_COMMIT_BRANCH=branch,
                           CI_DEFAULT_BRANCH="main", CI_OPEN_MERGE_REQUESTS=mr)
                self.assertEqual(suppress(env), source == "push" and branch == "feature" and bool(mr))
        # A tag push has no CI_COMMIT_BRANCH; preserve it even with open-MR context.
        self.assertFalse(suppress(dict(CI_PIPELINE_SOURCE="push", CI_COMMIT_TAG="v5.8.4",
                                       CI_DEFAULT_BRANCH="main", CI_OPEN_MERGE_REQUESTS="6739!1")))

    def test_publisher_remains_serialized_and_all_mr_jobs_keep_their_gates(self):
        ci = (ROOT / ".gitlab-ci.yml").read_text(encoding="utf-8")
        publisher = ci.split("\npublish_personal_github_main:", 1)[1].split("\nchangelog_draft:", 1)[0]
        self.assertIn("resource_group: wearos-github-development", publisher)
        self.assertIn("interruptible: false", publisher)
        for name in ("build_plugin_sdk", "android_host_regression", "release_publisher_tests",
                     "wear_version_check"):
            job = ci.split(f"\n{name}:", 1)[1].split("\n\n", 1)[0]
            self.assertIn('$CI_PIPELINE_SOURCE == "merge_request_event"', job)

    def test_host_regression_selects_voice_log_share_and_position_suites(self):
        ci = (ROOT / ".gitlab-ci.yml").read_text(encoding="utf-8")
        job = ci.split("\nandroid_host_regression:", 1)[1].split("\nverify_tak_sdk_source_access:", 1)[0]
        selectors = re.findall(r"--tests\s+['\"]([^'\"]+)['\"]", job)
        suites = (
            "HostCommandCatalogTest", "HostInContextConfirmationsTest",
            "HostVoiceCommandV1ImplTest", "PluginActivityLauncherTest",
            "HostPluginLogShareV1Test", "PluginLogShareSessionsTest", "PluginLogSnapshotTest",
            "PluginLogShareReviewRegistryTest", "DiagnosticsDeliveryCorrelationTest",
            "DiagnosticsOfferTest", "DiagnosticsDeliveryDestinationsTest",
            "PositionLogTest", "DiagnosticsPackageTest",
        )
        for suite in suites:
            with self.subTest(suite=suite):
                matches = list((ROOT / "app" / "src" / "test" / "java").rglob(f"{suite}.kt"))
                self.assertEqual(len(matches), 1, f"Expected exactly one {suite} test source")
                self.assertTrue(any(fnmatch.fnmatchcase(suite, selector) for selector in selectors))


if __name__ == "__main__":
    unittest.main()
