import json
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


if __name__ == "__main__":
    unittest.main()
