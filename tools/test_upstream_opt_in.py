from pathlib import Path
import subprocess
import unittest


class UpstreamOptInTest(unittest.TestCase):
    def test_upstream_scripts_stop_before_fetching_or_contacting_a_tv(self):
        base = Path(__file__).parent
        for name in ("get.sh", "install.sh", "restore.sh"):
            with self.subTest(name=name):
                env = {"PATH": "", "TV": "example.invalid"}
                result = subprocess.run(["/bin/bash", str(base / name)], env=env, text=True,
                                        capture_output=True, timeout=2)
                self.assertEqual(result.returncode, 2)
                self.assertIn("tools/halo-guard.sh", result.stderr)
