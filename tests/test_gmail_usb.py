import base64
from http.client import HTTPConnection
from threading import Thread
import time
import unittest
from unittest.mock import patch
from tools import gmail_usb as bridge


class ImportTests(unittest.TestCase):
    def test_preview(self):
        body = base64.urlsafe_b64encode("வணக்கம்".encode()).decode()
        message = {"id": "a", "internalDate": "123", "snippet": "hello &amp; welcome",
                   "payload": {"mimeType": "multipart/alternative",
                               "headers": [{"name": "From", "value": "Team <test@example.org>"}],
                               "parts": [{"filename": "attachment", "mimeType": "text/plain"},
                                         {"mimeType": "text/plain", "body": {"data": body}}]}}
        item = bridge.preview(message)
        self.assertEqual(item["address"], "test@example.org")
        self.assertEqual(item["text"], "வணக்கம்")
        message["payload"]["parts"] = []
        self.assertEqual(bridge.preview(message)["text"], "hello & welcome")

    def test_one_use(self):
        with bridge.HTTPServer(("127.0.0.1", 0), bridge.ImportHandler) as server:
            server.done = False
            server.expected = b"Bearer 1234567890"
            server.deadline = time.monotonic()+30
            server.body = b"[]"
            thread = Thread(target=server.serve_forever, daemon=True)
            thread.start()
            try:
                for token, status in [("invalid", 403), ("1234567890", 200), ("1234567890", 403)]:
                    conn = HTTPConnection(*server.server_address, timeout=5)
                    conn.request("GET", "/unread", headers={"Authorization": "Bearer "+token})
                    response = conn.getresponse()
                    self.assertEqual(response.status, status)
                    response.read()
                    conn.close()
            finally:
                server.shutdown()
                thread.join()

    def test_read_only(self):
        with patch("google_auth_oauthlib.flow.InstalledAppFlow.from_client_secrets_file") as flow, \
             patch("googleapiclient.discovery.build") as build:
            endpoint = build.return_value.users.return_value.messages.return_value
            endpoint.list.return_value.execute.return_value = {}
            self.assertEqual(bridge.load("test.json"), [])
            self.assertEqual(flow.call_args.args[1], ["https://www.googleapis.com/auth/gmail.readonly"])
            endpoint.list.assert_called_once_with(userId="me", labelIds=["INBOX", "UNREAD"], maxResults=20)

if __name__ == "__main__":
    unittest.main()
