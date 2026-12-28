import json
import struct
import subprocess
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
from pathlib import Path
from unittest import mock

import server

KEY = "k" * 32
CONFIG = {
    "MCP_URL": "http://127.0.0.1:8092/mcp", "MCP_AUTH_KEY": KEY,
    "STORE_URL": "https://store.test", "STORE_REPOSITORY": "aiyu-ayaan/aiyu-store",
}


def use(name, **arguments):
    result = server.answer(CONFIG, {"id": 1, "method": "tools/call", "params": {"name": name, "arguments": arguments}})["result"]
    return result["isError"], result["content"][0]["text"]


class Settings(unittest.TestCase):
    def read(self, text, environment=None):
        with tempfile.TemporaryDirectory() as temp, mock.patch.dict("os.environ", environment or {}, clear=True):
            path = Path(temp, ".env")
            path.write_text(text)
            return server.settings(path)

    def test_reads_the_env_file(self):
        text = f'# note\nMCP_URL=http://127.0.0.1:1/mcp\nMCP_AUTH_KEY="{KEY}"\nSTORE_REPOSITORY=\n'
        found = self.read(text)
        self.assertEqual((found["MCP_AUTH_KEY"], found["STORE_REPOSITORY"]), (KEY, "aiyu-ayaan/aiyu-store"))
        self.assertEqual(self.read(text, {"MCP_URL": "https://x.test/mcp"})["MCP_URL"], "https://x.test/mcp")

    def test_does_not_start_without_link_or_with_a_weak_key(self):
        for text, message in ((f"MCP_AUTH_KEY={KEY}", "MCP_URL"), ("MCP_URL=http://a/mcp\nMCP_AUTH_KEY=short", "MCP_AUTH_KEY")):
            with self.subTest(message), self.assertRaisesRegex(server.Problem, message):
                self.read(text)


class Http(unittest.TestCase):
    def setUp(self):
        self.server = server.make_server(CONFIG, 0)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.addCleanup(self.server.server_close)
        self.addCleanup(self.server.shutdown)

    def post(self, message, path="/mcp", **headers):
        body = message if isinstance(message, bytes) else json.dumps(message).encode()
        request = urllib.request.Request(f"http://127.0.0.1:{self.server.server_port}{path}", body, {"Authorization": f"Bearer {KEY}", **headers})
        try:
            with urllib.request.urlopen(request) as response:
                return response.status, json.loads(response.read() or "null")
        except urllib.error.HTTPError as err:
            with err:
                return err.code, None

    def test_refuses_strangers(self):
        ping = {"jsonrpc": "2.0", "id": 1, "method": "ping"}
        self.assertEqual(self.post(ping), (200, {"jsonrpc": "2.0", "id": 1, "result": {}}))
        self.assertEqual(self.post(ping, Authorization="Bearer wrong")[0], 401)
        self.assertEqual(self.post(ping, Authorization="")[0], 401)
        self.assertEqual(self.post(ping, Origin="https://evil.test")[0], 403)
        self.assertEqual(self.post(ping, path="/other")[0], 404)
        self.assertEqual(self.post(b"{")[0], 400)

    def test_handshake(self):
        ask = {"jsonrpc": "2.0", "id": 0, "method": "initialize", "params": {"protocolVersion": "2025-06-18"}}
        self.assertEqual(self.post(ask)[1]["result"]["protocolVersion"], "2025-06-18")
        ask["params"]["protocolVersion"] = "1999-01-01"
        self.assertEqual(self.post(ask)[1]["result"]["protocolVersion"], server.VERSIONS[0])
        self.assertEqual(self.post({"jsonrpc": "2.0", "method": "notifications/initialized"}), (202, None))


class Tools(unittest.TestCase):
    def test_guidelines_say_how_and_where(self):
        failed, text = use("publishing_guidelines")
        self.assertFalse(failed)
        for part in ("https://store.test", "aiyu-ayaan/aiyu-store", "store.toml"):
            self.assertIn(part, text)

    def test_refuses_unknown_tools_and_arguments(self):
        self.assertTrue(use("nothing")[0])
        self.assertTrue(use(["publishing_guidelines"])[0])
        self.assertTrue(use("publishing_guidelines", x="1")[0])

    def test_publishes_only_what_passed_the_check(self):
        app = {"repository": "aiyu-ayaan/tasker", "tag": "v1.2.0"}
        with mock.patch.object(server, "check_app", return_value="fine"), mock.patch.object(server, "run") as run:
            self.assertFalse(use("publish_app", **app, id="com.aiyu.tasker")[0])
            self.assertEqual(run.call_args.args, (
                "gh", "workflow", "run", "publish-app.yml", "-R", "aiyu-ayaan/aiyu-store", "-f", "action=publish",
                "-f", "repository=aiyu-ayaan/tasker", "-f", "tag=v1.2.0", "-f", "id=com.aiyu.tasker"))
        with mock.patch.object(server, "check_app", side_effect=server.Problem("no icon")), mock.patch.object(server, "run") as run:
            self.assertEqual(use("publish_app", **app), (True, "no icon"))
            run.assert_not_called()

    def test_hides_an_app(self):
        with mock.patch.object(server, "run") as run:
            self.assertFalse(use("unlist_app", id="com.aiyu.tasker")[0])
            self.assertEqual(run.call_args.args[6:], ("-f", "action=unlist", "-f", "repository=aiyu-ayaan/aiyu-store", "-f", "id=com.aiyu.tasker"))

    def test_runs_nothing_for_wrong_arguments(self):
        cases = [{"repository": "someone/tasker", "tag": "v1.2.0"}, {"repository": "--help", "tag": "v1.2.0"}, {"repository": "aiyu-ayaan/x", "tag": "nightly"},
                 {"repository": "aiyu-ayaan/x", "tag": "v1.2.0", "id": "../x"}, {"repository": "aiyu-ayaan/x", "tag": "v1.2.0\n"}, {"repository": "aiyu-ayaan/x"}]
        for arguments in cases:
            with self.subTest(arguments), mock.patch.object(server.subprocess, "run") as run:
                self.assertTrue(use("publish_app", **arguments)[0])
                run.assert_not_called()


class Update(unittest.TestCase):
    """Against a repository on this computer in place of GitHub."""

    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root, self.origin = Path(temp.name), Path(temp.name, "origin.git")
        settings = {"GIT_CONFIG_GLOBAL": str(self.root / "gitconfig"), "GIT_CONFIG_NOSYSTEM": "1"}
        (self.root / "gitconfig").write_text(f'[user]\nname = t\nemail = t@t.test\n[init]\ndefaultBranch = main\n[url "file://{self.origin}"]\ninsteadOf = https://github.com/aiyu-ayaan/app.git\n')
        patches = mock.patch.dict("os.environ", settings), mock.patch.object(server, "check_folder", side_effect=self.check)
        for patch in patches:
            patch.start()
            self.addCleanup(patch.stop)
        work = self.root / "work"
        (work / "store").mkdir(parents=True)
        (work / "README.md").write_text("mine")
        (work / "store/store.toml").write_text("old")
        self.git("init", "-q", "--bare", self.origin)
        self.git("init", "-q", work)
        self.git("-C", work, "add", ".")
        self.git("-C", work, "commit", "-qm", "first")
        self.git("-C", work, "push", "-q", self.origin, "HEAD:main")
        self.icon = self.root / "picture"
        self.icon.write_bytes(b"\x89PNG\r\n\x1a\n" + bytes(8) + struct.pack(">II", 512, 512))
        self.refuse = False

    def check(self, folder, *_):
        if self.refuse:
            raise server.Problem("refused")
        return "fine"

    def git(self, *command):
        return subprocess.run(["git", *map(str, command)], check=True, capture_output=True, text=True).stdout

    def files(self):
        return self.git("-C", self.origin, "ls-tree", "-r", "--name-only", "main").split()

    def test_changes_texts_and_pictures_in_one_commit(self):
        failed, text = use("update_app", repository="aiyu-ayaan/app", texts={"store.toml": "new"}, media={"icon.png": str(self.icon), "screenshots/android/01.png": str(self.icon)})
        self.assertFalse(failed, text)
        self.assertEqual(self.files(), ["README.md", "store/icon.png", "store/screenshots/android/01.png", "store/store.toml"])
        self.assertEqual(self.git("-C", self.origin, "rev-list", "--count", "main").strip(), "2")
        self.assertIn("=== store.toml\nnew", use("read_app", repository="aiyu-ayaan/app")[1])
        self.assertFalse(use("update_app", repository="aiyu-ayaan/app", remove=["screenshots/android/01.png"])[0])
        self.assertNotIn("store/screenshots/android/01.png", self.files())
        self.assertIn("nothing changed", use("update_app", repository="aiyu-ayaan/app", texts={"store.toml": "new"})[1])

    def test_a_link_becomes_a_file(self):
        work = self.root / "work"
        (work / "store/icon.png").symlink_to("/etc/passwd")
        self.git("-C", work, "add", ".")
        self.git("-C", work, "commit", "-qm", "link")
        self.git("-C", work, "push", "-q", self.origin, "HEAD:main")
        self.assertFalse(use("update_app", repository="aiyu-ayaan/app", media={"icon.png": str(self.icon)})[0])
        self.assertTrue(self.git("-C", self.origin, "ls-tree", "main", "store/icon.png").startswith("100644"))

    def test_pushes_nothing_that_is_refused(self):
        secret = self.root / "secret"
        secret.write_text("key")
        cases = [{"texts": {"../README.md": "x"}}, {"texts": {"icon.png": "x"}}, {"media": {"icon.png": str(secret)}}, {"media": {"notes.txt": str(secret)}},
                 {"media": {"icon.png": "picture"}}, {"remove": ["../README.md"]}, {"remove": ["icon.png"]}, {"texts": {"store.toml": 1}}, {"texts": {"store.toml": "\ud800"}}, {"media": {f"{'x' * 300}.png": "x"}}, {"media": {f"screenshots/android/{'x' * 300}.png": str(self.icon)}}, {"texts": "x"}]
        for arguments in cases:
            with self.subTest(arguments):
                self.assertTrue(use("update_app", repository="aiyu-ayaan/app", **arguments)[0])
        self.refuse = True
        self.assertEqual(use("update_app", repository="aiyu-ayaan/app", texts={"store.toml": "bad"}), (True, "refused"))
        self.assertEqual(self.files(), ["README.md", "store/store.toml"])


if __name__ == "__main__":
    unittest.main()
