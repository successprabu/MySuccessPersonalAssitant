"""One-shot, read-only USB import for MySuccess PA. Keep credentials outside Git."""
import argparse
import base64
from email.utils import parseaddr, getaddresses
from html import unescape
from http.server import BaseHTTPRequestHandler, HTTPServer
import json
from pathlib import Path
import secrets
import re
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
    return dict(id=message["id"], thread=message.get("threadId",""), time=int(message["internalDate"]),
                sender=(sender or address or "Gmail")[:100], address=address[:254],
                subject=headers.get("subject", "")[:160],
                text=(plain(payload) or unescape(message.get("snippet", "")))[:3300])


def connect(path):
    from google_auth_oauthlib.flow import InstalledAppFlow
    from googleapiclient.discovery import build
    flow = InstalledAppFlow.from_client_secrets_file(str(path), ["https://www.googleapis.com/auth/gmail.readonly"])
    credentials = flow.run_local_server(host="127.0.0.1", port=0, access_type="online",
                                        prompt="select_account", timeout_seconds=180)
    return build("gmail", "v1", credentials=credentials, cache_discovery=False).users()


def load(path):
    api = connect(path).messages()
    result = api.list(userId="me", labelIds=["INBOX", "UNREAD"], maxResults=20).execute()
    return [preview(api.get(userId="me", id=item["id"], format="full").execute())
            for item in result.get("messages", [])]


def sent_items(path):
    api = connect(path).messages()
    items = api.list(userId="me", labelIds=["SENT"], maxResults=20).execute()
    rows = []
    for item in items.get("messages", []):
        m = api.get(userId="me", id=item["id"], format="metadata",
                    metadataHeaders=["To", "Subject", "Cc", "Bcc"]).execute()
        headers = m.get("payload", {}).get("headers", [])
        recipients = getaddresses([h["value"] for h in headers if h["name"].lower() in ("to", "cc", "bcc")])
        if len(recipients) != 1 or not recipients[0][1]:
            continue
        subject = next((h["value"] for h in headers if h["name"].lower() == "subject"), "")
        rows.append(dict(id=m["id"], thread=m["threadId"], time=int(m["internalDate"]),
                         sender=recipients[0][0], address=recipients[0][1],
                         subject=subject[:160], text="Sent email"))
    return rows


def thread_snapshot(api, thread_id, anchor):
    # Only return counts. Never transfer other participants or message bodies.
    thread = api.threads().get(userId="me", id=thread_id, format="metadata",
                               fields="id,messages(id,labelIds,internalDate)").execute()
    rows = thread["messages"]
    index = next(i for i, m in enumerate(rows) if m["id"] == anchor)
    if thread["id"] != thread_id or len({m["id"] for m in rows}) != len(rows):
        raise ValueError("Unexpected thread")
    stamp = int(rows[index]["internalDate"])
    incoming = sent = 0
    for i, row in enumerate(rows):
        if i == index:
            continue
        labels = set(row.get("labelIds", []))
        if "DRAFT" in labels:
            continue
        if i < index and int(row["internalDate"]) < stamp:
            continue
        if "SENT" in labels:
            sent += 1
        else:
            incoming += 1
    return dict(thread=thread_id, anchor=anchor, incoming=incoming, sent=sent)


class ImportHandler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def setup(self):
        super().setup()
        self.connection.settimeout(3)

    def do_GET(self):
        server = self.server
        supplied = self.headers.get("Authorization", "").encode()
        check = getattr(server, "api", None)
        match = re.fullmatch(r"/thread/([a-f0-9]{1,32})/([a-f0-9]{1,32})", self.path)
        valid = bool(match) if check is not None else self.path == getattr(server, "route", "/unread")
        if (not valid or server.done or time.monotonic() > server.deadline
                or not secrets.compare_digest(supplied, server.expected)):
            self.send_error(403)
            return
        server.done = True
        if check is not None:
            try:
                server.body = json.dumps(thread_snapshot(check, *match.groups())).encode()
            except Exception:
                self.send_error(409)
                return
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(server.body)))
        self.end_headers()
        self.wfile.write(server.body)


def serve(rows, adb, api=None, route="/unread"):
    pin = f"{secrets.randbelow(10**10):010d}"
    port = "tcp:18765"
    reverse = [adb, "-d", "reverse"]
    with HTTPServer(("127.0.0.1", 18765), ImportHandler) as server:
        server.route = route
        server.api = api
        server.body = json.dumps(rows, ensure_ascii=False).encode()
        server.expected = ("Bearer " + pin).encode()
        server.done = False
        server.timeout = 1
        subprocess.run(reverse + ["--no-rebind", port, port], check=True)
        try:
            server.deadline = time.monotonic() + 120
            screen = "Goals > Check thread" if api is not None else "Mail & Calendar > Fetch unread via USB"
            if route == "/sent":
                screen = "Goals > Track a Gmail thread > Choose sent email"
            print(f"MySuccess PA > {screen}. Enter {pin} within 2 minutes.")
            while not server.done and time.monotonic() < server.deadline:
                server.handle_request()
            print("Import served." if server.done else "Code expired.")
        finally:
            subprocess.run(reverse + ["--remove", port], check=False)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--credentials", type=Path, default=Path.home() / "MySuccessPA" / "credentials.json")
    parser.add_argument("--adb", default="adb")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--sent", action="store_true", help="Choose a single-recipient sent email for Goals")
    mode.add_argument("--check-thread", action="store_true", help="Check one linked goal without fetching unread mail")
    options = parser.parse_args()
    if not options.credentials.is_file():
        parser.error("Download your Desktop OAuth client file as " + str(options.credentials))
    subprocess.run([options.adb, "-d", "get-state"], check=True)
    if options.sent:
        serve(sent_items(options.credentials), options.adb, route="/sent")
    elif options.check_thread:
        serve([], options.adb, connect(options.credentials))
    else:
        serve(load(options.credentials), options.adb)
