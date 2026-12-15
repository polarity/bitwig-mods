"""Client defaults follow Patchbay's per-user settings directories."""
import os
from pathlib import Path
import sys
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "package/client"))
from bitwig_agent import endpoint_path


class EndpointTest(unittest.TestCase):
    def test_platform_defaults(self):
        for platform, env, root in [
            ("darwin", {}, "home/Library/Application Support/BML"),
            ("win32", {"LOCALAPPDATA": "local"}, "local/BML"),
            ("linux", {"XDG_CONFIG_HOME": "xdg"}, "xdg/bml"),
            ("linux", {}, "home/.config/bml"),
        ]:
            with self.subTest(platform=platform, env=env), patch.dict(os.environ, env, clear=True), \
                    patch.object(sys, "platform", platform), patch.object(Path, "home", return_value=Path("home")):
                self.assertEqual(endpoint_path(None), Path(root) / "mods/agent-bridge/endpoint.json")

    def test_portable_overrides(self):
        with patch.dict(os.environ, {"BITWIG_AGENT_ENDPOINT": "env.json"}, clear=True):
            self.assertEqual(endpoint_path("cli.json"), Path("cli.json"))
            self.assertEqual(endpoint_path(None), Path("env.json"))


if __name__ == "__main__":
    unittest.main()
