"""Run the independent example against the file Maven repository on loopback."""
from http.server import BaseHTTPRequestHandler, HTTPServer
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import threading

if os.getenv("MINECRAFT_EULA") != "true":
    sys.exit("Review https://aka.ms/MinecraftEULA and set MINECRAFT_EULA=true if you agree.")


class Receiver(BaseHTTPRequestHandler):
    def do_POST(self):
        payload = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        self.server.messages.append(payload["embeds"][0]["description"])
        self.send_response(204)
        self.end_headers()
        self.server.received.set()


def verify(mode, directory, receiver):
    directory.joinpath("eula.txt").write_text("eula=true\n")
    directory.joinpath("server.properties").write_text(
        "server-ip=127.0.0.1\nserver-port=0\nview-distance=2\nsimulation-distance=3\n")
    config = directory / "config/discord-alerts.toml"
    config.parent.mkdir()
    config.write_text(f'''enabled = {str(mode == "ACCEPTED").lower()}
[webhooks.local]
url = "http://127.0.0.1:{receiver.server_port}/hook"
[routes."alerts-example"]
webhook = "local"
color = 1234
[routes."alerts-example.server"]
title = "Lifecycle"
''')
    receiver.messages = []
    receiver.received = threading.Event()
    args = ["./gradlew", "-p", "example", "--console=plain", "runServer",
            "-PsmokeDir=" + str(directory.relative_to("example"))]
    if mode != "ABSENT":
        args.append("-PwithAlerts")
    if "--offline" in sys.argv:
        args.append("--offline")
    expected = ["Done (", "Example submission " + mode, "Stopping server"]
    commands = ["stop"]
    if mode == "ACCEPTED":
        commands = ["discordalerts validate", "discordalerts route alerts-example.server.started",
                    "discordalerts status"]
        expected.extend(["Configuration is valid", "Webhook: local", "Color: 1234", "Delivered: 1"])
    with subprocess.Popen(args, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                          stderr=subprocess.STDOUT, text=True) as proc:
        timer = threading.Timer(180, proc.kill)
        timer.start()
        try:
            output = []
            polls = 0
            for line in proc.stdout:
                print(line, end="", flush=True)
                output.append(line)
                if mode == "ACCEPTED" and "System chat: Delivered:" in line:
                    polls += 1
                    done = "Delivered: 1" in line or polls >= 20
                    proc.stdin.write("stop\n" if done else "discordalerts status\n")
                    proc.stdin.flush()
                if "Example submission " in line:
                    if mode == "ACCEPTED":
                        receiver.received.wait(5)
                    proc.stdin.write("\n".join(commands) + "\n")
                    proc.stdin.flush()
            log = "".join(output)
            if proc.wait() or any(marker not in log for marker in expected):
                sys.exit(f"Server checks failed for {mode}")
        finally:
            timer.cancel()
    expected_messages = ["Example server ready"] if mode == "ACCEPTED" else []
    if receiver.messages != expected_messages:
        sys.exit(f"Unexpected webhook deliveries for {mode}: {receiver.messages}")


with HTTPServer(("127.0.0.1", 0), Receiver) as server:
    threading.Thread(target=server.serve_forever, daemon=True).start()
    Path("example/build").mkdir(exist_ok=True)
    for scenario in ("ABSENT", "DISABLED", "ACCEPTED"):
        with tempfile.TemporaryDirectory(dir="example/build") as folder:
            verify(scenario, Path(folder).resolve().relative_to(Path.cwd()), server)
    server.shutdown()
