import unittest
from unittest.mock import Mock, patch
from tools import gmail_usb as bridge


class GoalBridgeTests(unittest.TestCase):
    def snapshot(self, rows, anchor="aa"):
        api = Mock()
        api.threads().get().execute.return_value = {"id": "ab", "messages": rows}
        return bridge.thread_snapshot(api, "ab", anchor)

    def test_read_and_sent(self):
        rows = [{"id": name, "labelIds": labels, "internalDate": str(i)}
                for i, (name, labels) in enumerate([
                    ("aa", ["SENT"]), ("bb", ["INBOX"]), ("cc", ["SENT"]),
                    ("dd", ["DRAFT"]), ("ee", [])])]
        result = self.snapshot(rows)
        self.assertEqual(result, dict(thread="ab", anchor="aa", incoming=2, sent=1))
        self.assertEqual(self.snapshot(rows, "ee")["incoming"], 0)

    def test_missing_anchor(self):
        with self.assertRaises(StopIteration):
            self.snapshot([])

    def test_duplicate(self):
        with self.assertRaises(ValueError):
            self.snapshot([{"id":"aa"}]*2)

    @patch("tools.gmail_usb.connect")
    def test_sent(self, connect):
        api = connect.return_value.messages.return_value
        api.list.return_value.execute.return_value = {"messages":[{"id":"aa"}]}
        headers = [{"name":"To","value":"Alex <alex@example.org>"},{"name":"Subject","value":"Quote"}]
        api.get.return_value.execute.return_value = {"id":"aa","threadId":"ab","internalDate":"10","payload":{"headers":headers}}
        self.assertEqual(bridge.sent_items("test")[0]["address"], "alex@example.org")
        headers.append({"name":"Cc","value":"ben@example.org"})
        self.assertEqual(bridge.sent_items("test"), [])
