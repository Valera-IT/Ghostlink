import unittest

from expire import matches_preview


class ExpireTest(unittest.TestCase):
    def test_clears_only_matching_preview(self):
        message = {'senderId': 'alice', 'sentAt': 100, 'ttl': 3600}
        self.assertTrue(matches_preview({**message, 'text': 'preview'}, message))
        self.assertFalse(matches_preview({**message, 'sentAt': 101}, message))
        self.assertFalse(matches_preview({**message, 'senderId': 'bob'}, message))
        self.assertFalse(matches_preview({**message, 'ttl': 86400}, message))
        self.assertFalse(matches_preview(None, message))
