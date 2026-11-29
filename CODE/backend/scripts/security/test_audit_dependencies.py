# AC-06 (T9.3): Scanner must fail closed on incomplete OSV responses and distinguish findings from scan failures.
import contextlib
import io
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import audit_dependencies


class AuditDependenciesTests(unittest.TestCase):
    def run_scan(self, responses):
        with tempfile.TemporaryDirectory() as directory:
            manifest = Path(directory) / "dependencies.txt"
            output = Path(directory) / "osv.json"
            manifest.write_text("example:library:1.0\n", encoding="utf-8")
            with patch("sys.argv", ["audit", "--manifest", str(manifest), "--output", str(output)]), \
                    patch.object(audit_dependencies, "request_json", side_effect=responses), \
                    contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
                result = audit_dependencies.main()
            return result, json.loads(output.read_text(encoding="utf-8"))

    def test_clean_complete_result(self):
        code, report = self.run_scan([{"results": [{}]}])
        self.assertEqual(0, code)
        self.assertTrue(report["complete"])
        self.assertEqual(1, report["packageCount"])
        self.assertEqual(0, report["advisoryCount"])

    def test_findings_are_not_reported_as_success(self):
        code, report = self.run_scan([{"results": [{"vulns": [{"id": "GHSA-test"}]}]}, {"summary": "test finding"}])
        self.assertEqual(1, code)
        self.assertTrue(report["complete"])
        self.assertEqual(1, report["advisoryCount"])

    def test_incomplete_response_and_network_errors_fail_closed(self):
        for responses in [[{"results": []}], [OSError("unreachable")], [{"results": [{"error": "query failed"}]}]]:
            with self.subTest(responses=responses):
                code, report = self.run_scan(responses)
                self.assertEqual(2, code)
                self.assertFalse(report["complete"])
                self.assertIn("error", report)


if __name__ == "__main__":
    unittest.main()
