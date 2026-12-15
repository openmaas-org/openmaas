#!/usr/bin/env python3
"""本地 Canary webhook 验收接收器：校验 HMAC-SHA256 并记录请求。"""
from __future__ import annotations

import argparse
import hashlib
import hmac
import json
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from datetime import datetime, timezone

ARGS = None


class Handler(BaseHTTPRequestHandler):
    """处理 POST webhook。"""

    def do_POST(self) -> None:  # noqa: N802
        if ARGS.path and self.path != ARGS.path:
            self.send_response(404)
            self.end_headers()
            return
        body = self.rfile.read(int(self.headers.get("Content-Length", "0")))
        signature = self.headers.get("X-MaaS-Signature", "")
        expected = ""
        if ARGS.secret:
            expected = "sha256=" + hmac.new(ARGS.secret.encode(), body, hashlib.sha256).hexdigest()
        ok = not ARGS.secret or hmac.compare_digest(signature, expected)
        record = {
            "receivedAt": datetime.now(timezone.utc).isoformat(),
            "signature": signature,
            "signatureOk": ok,
            "body": json.loads(body.decode("utf-8")) if body else None,
        }
        with Path(ARGS.output).open("a", encoding="utf-8") as fh:
            fh.write(json.dumps(record, ensure_ascii=False) + "\n")
        self.send_response(200 if ok else 401)
        self.end_headers()

    def log_message(self, fmt: str, *args) -> None:
        print("[webhook] " + fmt % args, flush=True)


def main() -> None:
    global ARGS
    parser = argparse.ArgumentParser()
    parser.add_argument("--host", default="0.0.0.0")
    parser.add_argument("--port", type=int, default=19090)
    parser.add_argument("--path", default="/hook")
    parser.add_argument("--secret", default="")
    parser.add_argument("--output", default="/tmp/maas-webhook-received.jsonl")
    ARGS = parser.parse_args()
    HTTPServer((ARGS.host, ARGS.port), Handler).serve_forever()


if __name__ == "__main__":
    main()
