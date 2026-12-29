"""One-shot, read-only USB import for MySuccess PA. Keep credentials outside Git."""
import argparse
import base64
from email.utils import parseaddr
from html import unescape
from http.server import BaseHTTPRequestHandler, HTTPServer
import json
from pathlib import Path
import secrets
import subprocess
import time


def plain(part):
    if part.get("filename"):
        return ""
    if part.get("mimeType") == "text/plain":
        data = part.get("body", {}).get("data", "")
        return base64.urlsafe_b64decode(data + "===").decode("utf-8", "replace").strip()
    if part.get("mimeType", "").startswith("multipart/"):
        for child in part.get("parts", []):
            text = plain(child)
            if text:
                return text
    return ""


def preview(message):
    payload = message.get("payload", {})
    headers = {h["name"].lower(): h["value"] for h in payload.get("headers", [])}
    sender, address = parseaddr(headers.get("from", ""))
    return dict(id=message["id"], time=int(message["internalDate"]),
                sender=(sender or address or "Gmail")[:100], address=address[:254],
                subject=headers.get("subject", "")[:160],
                text=(plain(payload) or unescape(message.get("snippet", "")))[:3300])


def load(path):
    from google_auth_oauthlib.flow import InstalledAppFlow
    from googleapiclient.discovery import build
    flow = InstalledAppFlow.from_client_secrets_file(str(path), ["https://www.googleapis.com/auth/gmail.readonly"])
    credentials = flow.run_local_server(host="127.0.0.1", port=0, access_type="online",
                                        prompt="select_account", timeout_seconds=180)
    api = build("gmail", "v1", credentials=credentials, cache_discovery=False).users().messages()
    result = api.list(userId="me", labelIds=["INBOX", "UNREAD"], maxResults=20).execute()
    return [preview(api.get(userId="me", id=item["id"], format="full").execute())
            for item in result.get("messages", [])]


class ImportHandler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def setup(self):
        super().setup()
        self.connection.settimeout(3)

    def do_GET(self):
        server = self.server
        supplied = self.headers.get("Authorization", "").encode()
        if (self.path != "/unread" or server.done or time.monotonic() > server.deadline
                or not secrets.compare_digest(supplied, server.expected)):
            self.send_error(403)
            return
        server.done = True
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(server.body)))
        self.end_headers()
        self.wfile.write(server.body)


def serve(rows, adb):
    pin = f"{secrets.randbelow(10**10):010d}"
    port = "tcp:18765"
    reverse = [adb, "-d", "reverse"]
    with HTTPServer(("127.0.0.1", 18765), ImportHandler) as server:
        server.body = json.dumps(rows, ensure_ascii=False).encode()
        server.expected = ("Bearer " + pin).encode()
        server.done = False
        server.timeout = 1
        subprocess.run(reverse + ["--no-rebind", port, port], check=True)
        try:
            server.deadline = time.monotonic() + 120
            print(f"MySuccess PA > Mail & Calendar > Fetch unread via USB. Enter {pin} within 2 minutes.")
            while not server.done and time.monotonic() < server.deadline:
                server.handle_request()
            print("Import served." if server.done else "Code expired.")
        finally:
            subprocess.run(reverse + ["--remove", port], check=False)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--credentials", type=Path, default=Path.home() / "MySuccessPA" / "credentials.json")
    parser.add_argument("--adb", default="adb")
    options = parser.parse_args()
    if not options.credentials.is_file():
        parser.error("Download your Desktop OAuth client file as " + str(options.credentials))
    subprocess.run([options.adb, "-d", "get-state"], check=True)
    serve(load(options.credentials), options.adb)
