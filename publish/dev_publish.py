"""Publishes real releases to a store on this machine, for development.

    python3 publish/dev_publish.py aiyu-ayaan/tasker@v0.0.1-alpha.6=apps/com.aiyu.tasker [more ...]

Stands in for GitHub's token service: it signs with a key made for this run and serves the public half on port 8091.
The server must be started with STORE_JWKS_URL=http://127.0.0.1:8091/jwks (that is what `pnpm server` does).
"""

import base64
import json
import os
import re
import subprocess
import sys
import tempfile
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

PORT = 8091
STORE = os.environ.get("STORE_URL", "http://127.0.0.1:8090")
OWNER_ID, STORE_REPOSITORY_ID = "76834976", "1"


def b64(data):
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    with tempfile.TemporaryDirectory() as temp:
        key = Path(temp, "key.pem")
        subprocess.run(["openssl", "genrsa", "-out", key, "2048"], check=True, capture_output=True)
        modulus = subprocess.run(["openssl", "rsa", "-in", key, "-noout", "-modulus"], check=True, capture_output=True, text=True).stdout
        kid = f"dev-{int(time.time())}"
        jwks = {"keys": [{"kid": kid, "n": b64(bytes.fromhex(modulus.strip().split("=")[1])), "e": "AQAB"}]}

        def token():
            claims = {
                "iss": "https://token.actions.githubusercontent.com", "aud": STORE, "exp": int(time.time()) + 300,
                "repository": "local/aiyu-store", "repository_id": STORE_REPOSITORY_ID, "repository_owner_id": OWNER_ID,
                "ref": "refs/heads/master", "run_id": "0", "repository_visibility": "public",
            }
            text = ".".join(b64(json.dumps(part).encode()) for part in ({"alg": "RS256", "typ": "JWT", "kid": kid}, claims))
            signed = subprocess.run(["openssl", "dgst", "-sha256", "-sign", key], input=text.encode(), check=True, capture_output=True).stdout
            return f"{text}.{b64(signed)}"

        class Issuer(BaseHTTPRequestHandler):
            def do_GET(self):
                body = json.dumps(jwks if self.path == "/jwks" else {"value": token()}).encode()
                self.send_response(200)
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            def log_message(self, *_):
                pass

        server = ThreadingHTTPServer(("127.0.0.1", PORT), Issuer)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        failed = False
        for target in sys.argv[1:]:
            match = re.fullmatch(r"([^@]+)@([^=]+)=(.+)", target)
            if not match:
                sys.exit(f"not repository@tag=folder: {target}")
            repository, tag, folder = match.groups()
            print(f"== {repository} {tag}", flush=True)
            env = os.environ | {
                "STORE_URL": STORE, "REPOSITORY": repository, "TAG": tag, "FOLDER": folder,
                "ACTIONS_ID_TOKEN_REQUEST_URL": f"http://127.0.0.1:{PORT}/token", "ACTIONS_ID_TOKEN_REQUEST_TOKEN": "dev",
            }
            failed |= subprocess.run([sys.executable, Path(__file__).with_name("publish.py")], env=env).returncode != 0
        sys.exit(failed)


if __name__ == "__main__":
    main()
