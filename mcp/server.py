"""MCP server of Aiyu Store: AI agents read the publishing rules here and publish apps. Standard library only.

    pnpm mcp

Settings come from .env, see .env.example. It speaks MCP over HTTP without sessions: each POST gets one JSON answer.
"""

import hmac
import json
import os
import re
import subprocess
import sys
import tempfile
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parent.parent
VERSIONS = ("2025-11-25", "2025-06-18", "2025-03-26")
MAX_BODY = 1 << 20
WORKFLOW = "publish-app.yml"
APP = {
    "repository": {"type": "string", "pattern": r"^[A-Za-z0-9-]+/[A-Za-z0-9._-]+$", "description": "Repository of the app on GitHub, such as aiyu-ayaan/tasker"},
    "tag": {"type": "string", "pattern": r"^v?\d+\.\d+\.\d+[A-Za-z0-9.+-]*$", "description": "Tag of a published release, such as v1.2.0"},
    "id": {"type": "string", "pattern": r"^[A-Za-z0-9][A-Za-z0-9._-]{0,99}$", "description": "App id, such as com.aiyu.tasker. To check, publish or update it is only needed when the repository has no store folder: apps/<id> of the store's repository is used then"},
}
INSTRUCTIONS = (
    "Publishes apps in Aiyu Store. Call publishing_guidelines before you prepare or publish an app: it says what the "
    "store folder holds, how a release gets into the store, and where. Then check_app, publish_app and publish_status."
)


class Problem(Exception):
    """Something the agent or its user can fix."""


def settings(path=ROOT / ".env"):
    """The environment, completed by the .env file."""
    found = {"STORE_URL": "https://store.aiyu.co.in", "STORE_REPOSITORY": "aiyu-ayaan/aiyu-store"}
    text = path.read_text("utf-8") if path.is_file() else ""
    for source in (dict(re.findall(r"^[ \t]*(\w+)[ \t]*=[ \t]*(.*?)[ \t]*$", text, re.M)), os.environ):
        found |= {key: value.strip("\"'") for key, value in source.items() if value}
    if not re.fullmatch(r"https?://[^/]+/\S*", found.get("MCP_URL", "")):
        raise Problem("MCP_URL is missing in .env, such as http://127.0.0.1:8092/mcp")
    if len(found.get("MCP_AUTH_KEY", "")) < 32:
        raise Problem("MCP_AUTH_KEY in .env needs at least 32 characters: openssl rand -hex 32")
    return found


def publishing_guidelines(config):
    rules = (ROOT / "skills/aiyu-store/GUIDELINES.md").read_text("utf-8")
    return f"Store: {config['STORE_URL']}\nRepository with the publish workflow: {config['STORE_REPOSITORY']}\n\n{rules}"


def run(*command, **more):
    """The output of a command, or its error for the agent."""
    # Nobody sits there to answer a question of git or gh.
    env = os.environ | {"GH_PROMPT_DISABLED": "1", "GIT_TERMINAL_PROMPT": "0"} | more
    try:
        done = subprocess.run([str(c) for c in command], capture_output=True, text=True, env=env, stdin=subprocess.DEVNULL, timeout=120)
    except FileNotFoundError as err:
        raise Problem(f"{command[0]} is not installed where the MCP server runs") from err
    except subprocess.TimeoutExpired as err:
        raise Problem(f"{command[0]} took longer than two minutes") from err
    if done.returncode:
        raise Problem(f"{Path(command[0]).name} failed: {(done.stdout + done.stderr).strip()[-2000:]}")
    return done.stdout.strip()


def check_app(config, repository, tag, id=None):
    owner = config["STORE_REPOSITORY"].split("/")[0]
    if repository.split("/")[0].lower() != owner.lower():
        raise Problem(f"only repositories of {owner} can publish")
    with tempfile.TemporaryDirectory() as temp:
        # Only the store folder, as it is on the default branch: the workflow takes that one too.
        run("git", "clone", "--quiet", "--depth=1", "--filter=blob:none", "--no-checkout", "-c", "credential.https://github.com.helper=!gh auth git-credential",
            f"https://github.com/{repository}.git", temp)
        # Not the cone mode, which also loads every file at the root.
        run("git", "-C", temp, "sparse-checkout", "set", "--no-cone", "/store/")
        run("git", "-C", temp, "checkout", "--quiet")
        folder = Path(temp, "store")
        if not (folder / "store.toml").is_file():
            folder = ROOT / "apps" / (id or "")
            if not id or not (folder / "store.toml").is_file():
                raise Problem(f"{repository} has no store/store.toml on its default branch, and there is no apps/{id or '<id>'} in the store's repository")
        return run(sys.executable, ROOT / "publish/publish.py", "--check", folder, f"{repository}@{tag}", GH_TOKEN=run("gh", "auth", "token"))


def publish_app(config, repository, tag, id=None):
    checked = check_app(config, repository, tag, id)
    run("gh", "workflow", "run", WORKFLOW, "-R", config["STORE_REPOSITORY"], "-f", "action=publish",
        "-f", f"repository={repository}", "-f", f"tag={tag}", *(("-f", f"id={id}") if id else ()))
    return f"{checked}\nThe publish workflow was started. It is not in the store yet: publish_status says when the run \"publish {repository} {tag}\" is done."


def unlist_app(config, id):
    # The workflow wants a repository in every run, but does not use it here.
    run("gh", "workflow", "run", WORKFLOW, "-R", config["STORE_REPOSITORY"], "-f", "action=unlist", "-f", f"repository={config['STORE_REPOSITORY']}", "-f", f"id={id}")
    return f"The workflow was started. {id} is hidden when publish_status shows its run as done. publish_app lists it again."


def publish_status(config, run_id=None):
    where = ("-R", config["STORE_REPOSITORY"])
    fields = "databaseId,displayTitle,status,conclusion,createdAt,url"
    if not run_id:
        return run("gh", "run", "list", *where, "--workflow", WORKFLOW, "--limit", "10", "--json", fields)
    text = run("gh", "run", "view", run_id, *where, "--json", fields)
    if json.loads(text)["conclusion"] == "failure":
        text += "\n" + run("gh", "run", "view", run_id, *where, "--log-failed")[-3000:]
    return text


def tool(run, description, properties=None, required=(), read_only=True):
    schema = {"type": "object", "properties": properties or {}, "required": list(required), "additionalProperties": False}
    return {"run": run, "about": {
        "name": run.__name__, "description": description, "inputSchema": schema, "annotations": {"readOnlyHint": read_only},
    }}


TOOLS = {t["about"]["name"]: t for t in (
    tool(publishing_guidelines, "How an app is published in Aiyu Store and where: the store folder, texts, pictures, versions, the release workflow. Read it first."),
    tool(check_app, "Checks the pushed store folder of an app and whether its file patterns fit a release. Publishes nothing.", APP, ("repository", "tag")),
    tool(publish_app, "Adds an app to the public store, or updates it: checks it, then starts the publish workflow with gh. Everybody can see the result, so only use it when the user asked to publish.",
         APP, ("repository", "tag"), read_only=False),
    tool(unlist_app, "Hides an app from the store. Nothing is deleted, and publish_app lists it again.", {"id": APP["id"]}, ("id",), read_only=False),
    tool(publish_status, "The last ten publish runs, or one run with its error log when it failed.",
         {"run_id": {"type": "string", "pattern": r"^\d{1,20}$", "description": "databaseId of a run. Without it the last ten are listed"}}),
)}


def call(config, name, arguments):
    if not isinstance(name, str) or name not in TOOLS:
        raise Problem(f"there is no tool {name}")
    schema = TOOLS[name]["about"]["inputSchema"]
    if not isinstance(arguments, dict) or set(arguments) - set(schema["properties"]):
        raise Problem(f"{name} takes only: {', '.join(schema['properties']) or 'nothing'}")
    if missing := [key for key in schema["required"] if key not in arguments]:
        raise Problem(f"{name} needs {', '.join(missing)}")
    for key, value in arguments.items():
        if not isinstance(value, str) or not re.fullmatch(schema["properties"][key]["pattern"], value, re.A):
            raise Problem(f"{key} is not valid. {schema['properties'][key]['description']}")
    return TOOLS[name]["run"](config, **arguments)


def answer(config, message):
    """The JSON-RPC answer to one message, or None for a notification."""
    if not isinstance(message, dict) or not isinstance(message.get("method"), str):
        return {"jsonrpc": "2.0", "id": None, "error": {"code": -32600, "message": "not a single JSON-RPC request"}}
    if "id" not in message:
        return None
    reply = {"jsonrpc": "2.0", "id": message["id"]}
    params = message.get("params") if isinstance(message.get("params"), dict) else {}
    match message["method"]:
        case "initialize":
            asked = params.get("protocolVersion")
            return reply | {"result": {
                "protocolVersion": asked if asked in VERSIONS else VERSIONS[0],
                "capabilities": {"tools": {}},
                "serverInfo": {"name": "aiyu-store", "version": "0.0.0"},
                "instructions": INSTRUCTIONS,
            }}
        case "ping":
            return reply | {"result": {}}
        case "tools/list":
            return reply | {"result": {"tools": [t["about"] for t in TOOLS.values()]}}
        case "tools/call":
            try:
                text, failed = call(config, params.get("name"), params.get("arguments") or {}), False
            except Problem as problem:
                text, failed = str(problem), True
            return reply | {"result": {"content": [{"type": "text", "text": text}], "isError": failed}}
    return reply | {"error": {"code": -32601, "message": f"unknown method {message['method']}"}}


def make_server(config, port):
    link = urlsplit(config["MCP_URL"])

    class Handler(BaseHTTPRequestHandler):
        timeout = 30

        def reply(self, status, body=None, **headers):
            data = b"" if body is None else json.dumps(body).encode()
            self.send_response(status)
            for name, value in {"Content-Type": "application/json", "Content-Length": len(data), **headers}.items():
                self.send_header(name.replace("_", "-"), str(value))
            self.end_headers()
            self.wfile.write(data)

        def do_POST(self):
            length = self.headers.get("Content-Length", "")
            if not re.fullmatch(r"\d{1,9}", length, re.A) or int(length) > MAX_BODY:
                return self.reply(413, {"error": "the request needs a length of at most 1 MB"})
            body = self.rfile.read(int(length))
            sent = self.headers.get("Authorization", "").encode()
            if not hmac.compare_digest(sent, f"Bearer {config['MCP_AUTH_KEY']}".encode()):
                return self.reply(401, {"error": "the MCP_AUTH_KEY is needed as a bearer token"}, WWW_Authenticate="Bearer")
            # A web page must not talk to a server on this computer.
            if self.headers.get("Origin") not in (None, f"{link.scheme}://{link.netloc}"):
                return self.reply(403, {"error": "this origin is not allowed"})
            if urlsplit(self.path).path != link.path:
                return self.reply(404, {"error": f"MCP is at {link.path}"})
            try:
                message = json.loads(body)
            except ValueError:
                return self.reply(400, {"jsonrpc": "2.0", "id": None, "error": {"code": -32700, "message": "not JSON"}})
            result = answer(config, message)
            self.reply(202 if result is None else 200, result)

        def do_GET(self):
            # There is no stream of messages from the server.
            self.reply(405, {"error": "use POST"}, Allow="POST")

    return ThreadingHTTPServer(("127.0.0.1", port), Handler)


def main():
    config = settings()
    link = urlsplit(config["MCP_URL"])
    port = link.port if link.scheme == "http" and link.port else 8092
    print(f"Aiyu Store MCP: {config['MCP_URL']}, listening on 127.0.0.1:{port}", flush=True)
    make_server(config, port).serve_forever()


if __name__ == "__main__":
    try:
        main()
    except Problem as problem:
        sys.exit(str(problem))
    except KeyboardInterrupt:
        pass
