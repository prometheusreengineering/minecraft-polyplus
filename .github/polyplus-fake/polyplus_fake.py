#!/usr/bin/env python3
"""A stand-in for PolyPlus's server, for the in-game checks: no account, no token.

    polyplus_fake.py serve <port> <record.jsonl> [--upstream https://plus.polyfrost.org]
    polyplus_fake.py check <record.jsonl>

The game points PolyPlus at it with -Dpolyplus.apiUrl=http://127.0.0.1:<port> (PolyPlus's own override) and Mojang's
session join with -Dminecraft.api.session.host=http://127.0.0.1:<port> (authlib's). It answers:

- the session join and PolyPlus's sign-in (/account/login, /account/refresh) for whatever account the game has, with
  a made-up token;
- the player's cosmetics (GET /cosmetics/player) for an account that owns and wears nothing;
- the websocket (/websocket), which it keeps open and reads;
- every other GET (the public catalog first of all) from PolyPlus's real server, without any credentials, so the
  catalog the patch hands out is the live one;
- anything else with 204.

Every request and websocket message goes to the record, one JSON object per line. check fails when anything the patch
should have answered itself reached the fake (an equip, an emote, a color), or when the game never signed in or got
the catalog, which would leave the in-game checks with nothing to check.
"""

import base64
import hashlib
import json
import socket
import struct
import sys
import threading
import time
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

TOKEN = "prometheus-fake-token"
WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
# What the patch answers itself: none of these may reach the server.
ANSWERED_HTTP = {("PUT", "/cosmetics/player")}
ANSWERED_WS = {"PlayEmote", "StopEmote", "SetParticleColor", "SetCosmeticColors"}


class Record:
    def __init__(self, path):
        self.lock = threading.Lock()
        self.file = open(path, "a", encoding="utf-8")

    def add(self, **entry):
        entry["time"] = round(time.time(), 3)
        with self.lock:
            self.file.write(json.dumps(entry, sort_keys=True) + "\n")
            self.file.flush()


# What authlib's YggdrasilUserApiService reads: every privilege on, nothing banned.
PLAYER_ATTRIBUTES = {
    "privileges": {name: {"enabled": True} for name in ("onlineChat", "multiplayerServer", "multiplayerRealms", "telemetry")},
    "profanityFilterPreferences": {"profanityFilterOn": False},
    "banStatus": {"bannedScopes": {}},
}




def discovery(base):
    """Mojang's discovery document (discovery.minecraftservices.com/minecraft/client), which authlib 10+ (Minecraft
    26.3+) reads its endpoints from instead of host properties, with every Mojang host pointing here."""
    def service(**endpoints):
        return {"endpoints": {name: {"uri": base + path} for name, path in endpoints.items()}}
    return {
        "environment": "prod",
        "product": "minecraft",
        "discovery": {
            "authentication": service(getPublicKeys="/publickeys", loginXbox="/authentication/login_with_xbox"),
            "session": service(getProfileById="/session/minecraft/profile/{profileId}",
                               verify="/session/minecraft/hasJoined", join="/session/minecraft/join"),
            "player": service(updatePresence="/presence", sendReport="/player/report", getAttributes="/player/attributes",
                              getFriends="/friends", getCertificates="/player/certificates",
                              updateAttributes="/player/attributes", updateFriends="/friends",
                              getBlocklist="/privacy/blocklist"),
            "profiles": {"endpoints": {
                "getManyByName": {"uri": base + "/profiles/minecraft"},
                "getByName": {"uri": base + "/users/profiles/minecraft/{name}"},
                "getTexture": {"validUris": ["https://textures.minecraft.net/texture/{textureId}",
                                             "http://textures.minecraft.net/texture/{textureId}"]},
            }},
            "telemetry": service(sendEvents="/events"),
            "signaling": service(getConfiguration="/signaling/configuration", connect="{signalingUri}/ws/v1.0/messaging/connect/java"),
        },
    }


def handler(record, upstream):
    class Handler(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"
        server_version = "polyplus-fake"

        def log_message(self, fmt, *args):
            pass  # everything is in the record

        def body(self):
            length = int(self.headers.get("Content-Length") or 0)
            return self.rfile.read(length) if length else b""

        def reply(self, status, payload=None, content_type="application/json"):
            data = b"" if payload is None else (payload if isinstance(payload, bytes) else json.dumps(payload).encode())
            self.send_response(status)
            if status != 204:
                self.send_header("Content-Type", content_type)
                self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            if status != 204:
                self.wfile.write(data)
            record.add(kind="http", method=self.command, path=self.path, status=status)

        def path_only(self):
            return self.path.split("?", 1)[0].rstrip("/") or "/"

        def do_GET(self):
            path = self.path_only()
            if path == "/websocket" and self.headers.get("Upgrade", "").lower() == "websocket":
                return self.websocket()
            if path == "/cosmetics/player":
                return self.reply(200, {"cosmetics": [], "emotes": [], "equipped": {}})
            if path == "/discovery":
                return self.reply(200, discovery("http://" + self.headers.get("Host", "127.0.0.1")))
            # Minecraft's own services (authlib reads these at startup once every Mojang host points here).
            if path == "/player/attributes":
                return self.reply(200, PLAYER_ATTRIBUTES)
            if path == "/privacy/blocklist":
                return self.reply(200, {"blockedProfiles": []})
            # Only PolyPlus's public catalog goes to the real server; nothing meant for Mojang reaches Polyfrost.
            if path == "/cosmetics" or path.startswith("/cosmetics/"):
                return self.proxy()
            self.reply(404, {"error": "not faked"})

        def do_POST(self):
            self.body()
            path = self.path_only()
            if path in ("/account/login", "/account/refresh"):
                return self.reply(200, {"token": TOKEN})
            self.reply(204)

        def do_PUT(self):
            self.body()
            self.reply(204)

        do_PATCH = do_PUT
        do_DELETE = do_PUT

        def proxy(self):
            request = urllib.request.Request(upstream + self.path, headers={"User-Agent": "polyplus-fake"})
            # Only the fetch is in the try: a game that quits while waiting closes its socket, and the reply's
            # write error (WinError 10054 on Windows) is the game's, not PolyPlus's server's.
            try:
                with urllib.request.urlopen(request, timeout=30) as response:
                    status, body, kind = response.status, response.read(), response.headers.get("Content-Type", "application/json")
            except urllib.error.HTTPError as e:
                status, body, kind = e.code, e.read(), e.headers.get("Content-Type", "text/plain")
            except (urllib.error.URLError, OSError) as e:
                record.add(kind="upstream", path=self.path, error=str(e))
                status, body, kind = 502, b"upstream unreachable", "text/plain"
            self.reply(status, body, kind)

        def websocket(self):
            accept = base64.b64encode(hashlib.sha1((self.headers["Sec-WebSocket-Key"] + WS_GUID).encode()).digest()).decode()
            self.send_response(101)
            self.send_header("Upgrade", "websocket")
            self.send_header("Connection", "Upgrade")
            self.send_header("Sec-WebSocket-Accept", accept)
            self.end_headers()
            self.wfile.flush()
            record.add(kind="ws", event="open")
            sock = self.connection
            send_lock = threading.Lock()
            closed = threading.Event()

            def send(opcode, payload=b""):
                header = bytes([0x80 | opcode])
                n = len(payload)
                if n < 126:
                    header += bytes([n])
                elif n < 1 << 16:
                    header += bytes([126]) + struct.pack(">H", n)
                else:
                    header += bytes([127]) + struct.pack(">Q", n)
                with send_lock:
                    sock.sendall(header + payload)

            def keepalive():
                # PolyPlus drops a socket that's quiet for 60 s
                while not closed.wait(20):
                    try:
                        send(0x9, b"fake")
                    except OSError:
                        return

            threading.Thread(target=keepalive, daemon=True).start()
            try:
                while True:
                    opcode, payload = read_frame(self.rfile)
                    if opcode is None or opcode == 0x8:
                        try:
                            send(0x8, payload[:2] if payload else b"")
                        except OSError:
                            pass
                        break
                    if opcode == 0x9:
                        send(0xA, payload)
                    elif opcode == 0x1:
                        text = payload.decode("utf-8", "replace")
                        try:
                            type_ = json.loads(text).get("type")
                        except ValueError:
                            type_ = None
                        record.add(kind="ws", event="message", type=type_)
            except (OSError, ValueError):
                pass
            finally:
                closed.set()
                record.add(kind="ws", event="close")
                self.close_connection = True

    return Handler


def read_exact(stream, n):
    data = b""
    while len(data) < n:
        chunk = stream.read(n - len(data))
        if not chunk:
            return None
        data += chunk
    return data


def read_frame(stream):
    """One client frame (fragments are joined): (opcode, payload), or (None, b"") at the end of the stream."""
    opcode, message = None, b""
    while True:
        head = read_exact(stream, 2)
        if head is None:
            return None, b""
        fin, op = head[0] & 0x80, head[0] & 0x0F
        n = head[1] & 0x7F
        if n == 126:
            n = struct.unpack(">H", read_exact(stream, 2))[0]
        elif n == 127:
            n = struct.unpack(">Q", read_exact(stream, 8))[0]
        mask = read_exact(stream, 4) if head[1] & 0x80 else b"\0\0\0\0"
        payload = read_exact(stream, n) if n else b""
        if payload is None or mask is None:
            return None, b""
        payload = bytes(b ^ mask[i % 4] for i, b in enumerate(payload))
        if op >= 0x8:
            return op, payload  # control frames come whole, even between fragments
        if op != 0:
            opcode = op
        message += payload
        if fin:
            return opcode, message


def serve(port, path, upstream):
    record = Record(path)
    server = ThreadingHTTPServer(("127.0.0.1", port), handler(record, upstream.rstrip("/")))
    server.daemon_threads = True
    print(f"polyplus-fake: listening on 127.0.0.1:{port}, catalog from {upstream}, recording to {path}", flush=True)
    server.serve_forever()


def check(path):
    """Prints what reached the fake and returns the problems: the in-game checks can't see the server's side."""
    entries = []
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line:
                entries.append(json.loads(line))
    http = [e for e in entries if e.get("kind") == "http"]
    ws = [e for e in entries if e.get("kind") == "ws" and e.get("event") == "message"]
    print(f"{len(http)} requests, {len(ws)} websocket messages")
    for e in http:
        print(f"  {e['method']} {e['path'].split('?', 1)[0]} -> {e['status']}")
    for t in sorted({str(e.get('type')) for e in ws}):
        print(f"  websocket {t}: {sum(1 for e in ws if str(e.get('type')) == t)}")
    problems = []
    for e in http:
        if (e["method"], e["path"].split("?", 1)[0]) in ANSWERED_HTTP:
            problems.append(f"{e['method']} {e['path']} reached the server")
    for e in ws:
        if e.get("type") in ANSWERED_WS:
            problems.append(f"websocket {e['type']} reached the server")
    if not any(e["method"] == "POST" and e["path"].startswith("/account/login") for e in http):
        problems.append("the game never signed in (no POST /account/login)")
    if not any(e["method"] == "GET" and e["path"].split("?", 1)[0] == "/cosmetics" and e["status"] == 200 for e in http):
        problems.append("the game never got the catalog (no GET /cosmetics answered 200)")
    for e in entries:
        if e.get("kind") == "upstream":
            problems.append(f"PolyPlus's server unreachable for {e['path']}: {e['error']}")
    return problems


def main(argv):
    if len(argv) >= 3 and argv[0] == "serve":
        upstream = "https://plus.polyfrost.org"
        if "--upstream" in argv:
            upstream = argv[argv.index("--upstream") + 1]
        serve(int(argv[1]), argv[2], upstream)
        return 0
    if len(argv) == 2 and argv[0] == "check":
        problems = check(argv[1])
        for p in problems:
            print(f"::error::{p}")
        return 1 if problems else 0
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
