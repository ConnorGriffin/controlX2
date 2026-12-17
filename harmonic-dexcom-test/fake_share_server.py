#!/usr/bin/env python3
"""A fake Dexcom Share server for checking the Dexcom test app on an emulator.

Every account and reading is made up. It answers the same three requests as
Share (see docs/dexcom-source.md) and makes a reading every five minutes of
real time, back to a day ago.

    python3 harmonic-dexcom-test/fake_share_server.py 8765

Install the fakeServer build of the test app (`./gradlew :harmonic-dexcom-test:assembleFakeServer`);
the build Connor installs cannot be pointed anywhere but Dexcom. Then point it here
before first launch (emulator only):

    adb -s <emulator> shell "run-as com.harmonichq.dexcomtest sh -c 'mkdir -p shared_prefs && echo \
      \"<map><string name=\\\"share_url\\\">http://10.0.2.2:8765/ShareWebServices/Services</string></map>\" \
      > shared_prefs/dexcom-test.xml'"

Sign in with made-up-user / made-up-password. Change its behaviour with
POST /control?mode=ok|fail|expire|empty.
"""
import json
import math
import sys
import time
import uuid
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import parse_qs, urlparse

USERNAME = "made-up-user"
PASSWORD = "made-up-password"
ACCOUNT_ID = "11111111-2222-3333-4444-555555555555"
TRENDS = ["Flat", "FortyFiveUp", "SingleUp", "FortyFiveDown", "Flat", "SingleDown"]

sessions = set()
mode = "ok"


def readings(minutes, max_count):
    """Made-up readings on five-minute marks, newest first."""
    if mode == "empty":
        return []
    step = 300_000
    newest = int(time.time() * 1000) // step * step
    out = []
    for i in range(min(max_count, minutes // 5 + 1)):
        t = newest - i * step
        k = t // step
        value = int(120 + 50 * math.sin(k / 12))
        if k % 97 == 0:
            value = 39  # made-up LOW
        out.append({"WT": f"Date({t})", "ST": f"Date({t})", "DT": f"Date({t}-0700)",
                    "Value": value, "Trend": TRENDS[k % len(TRENDS)]})
    return out


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        global mode
        url = urlparse(self.path)
        query = {k: v[0] for k, v in parse_qs(url.query).items()}
        length = int(self.headers.get("Content-Length") or 0)
        body = json.loads(self.rfile.read(length) or b"{}")
        path = url.path.split("/ShareWebServices/Services/")[-1]
        if url.path == "/control":
            mode = query.get("mode", "ok")
            if mode == "expire":
                sessions.clear()
                mode = "ok"
            return self.reply(200, {"mode": mode})
        if mode == "fail":
            return self.reply(500, "Server Error", raw=True)
        if path == "General/AuthenticatePublisherAccount":
            if body.get("accountName") != USERNAME:
                return self.error("SSO_InternalError", "Cannot Authenticate by AccountName")
            if body.get("password") != PASSWORD:
                return self.error("AccountPasswordInvalid")
            return self.reply(200, ACCOUNT_ID)
        if path == "General/LoginPublisherAccountById":
            if body.get("accountId") != ACCOUNT_ID or body.get("password") != PASSWORD:
                return self.error("AccountPasswordInvalid")
            session = str(uuid.uuid4())
            sessions.add(session)
            return self.reply(200, session)
        if path == "Publisher/ReadPublisherLatestGlucoseValues":
            if query.get("sessionId") not in sessions:
                return self.error("SessionIdNotFound")
            return self.reply(200, readings(int(query["minutes"]), int(query["maxCount"])))
        return self.reply(404, "", raw=True)

    def error(self, code, message="made-up message"):
        self.reply(500, {"Code": code, "Message": message, "TypeName": "FaultException"})

    def reply(self, status, payload, raw=False):
        data = (payload if raw else json.dumps(payload)).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8765
    HTTPServer(("127.0.0.1", port), Handler).serve_forever()
