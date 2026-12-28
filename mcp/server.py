"""MCP server of Aiyu Store: AI agents read the publishing rules here and publish apps. Standard library only.

    pnpm mcp

Settings come from .env, see .env.example. It speaks MCP over HTTP without sessions: each POST gets one JSON answer.
"""

import hmac
import json
import os
import re
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parent.parent
VERSIONS = ("2025-11-25", "2025-06-18", "2025-03-26")
MAX_BODY = 1 << 20
INSTRUCTIONS = (
    "Publishes apps in Aiyu Store. Call publishing_guidelines before you prepare or publish an app: it says what the "
    "store folder holds, how a release gets into the store, and where."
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


def tool(run, description, properties=None, required=(), read_only=True):
    schema = {"type": "object", "properties": properties or {}, "required": list(required), "additionalProperties": False}
    return {"run": run, "about": {
        "name": run.__name__, "description": description, "inputSchema": schema, "annotations": {"readOnlyHint": read_only},
    }}


TOOLS = {t["about"]["name"]: t for t in (
    tool(publishing_guidelines, "How an app is published in Aiyu Store and where: the store folder, texts, pictures, versions, the release workflow. Read it first."),
)}


def call(config, name, arguments):
    if name not in TOOLS:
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
