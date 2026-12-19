import unittest

from pc.downloads.download_jobs import page_url


class PageUrlTests(unittest.TestCase):
    def test_accepts_any_site_and_x_status_links(self):
        self.assertEqual(page_url('x.com/i/status/1234567890'), 'https://x.com/i/status/1234567890')
        self.assertEqual(page_url('https://x.com/i/status/1234567890?s=20'), 'https://x.com/i/status/1234567890?s=20')
        self.assertEqual(page_url('https://twitter.com/name/status/1234567890'), 'https://twitter.com/name/status/1234567890')
        self.assertEqual(page_url('example.com/watch/abc'), 'https://example.com/watch/abc')
        self.assertEqual(page_url('see https://video.example/a/b'), 'https://video.example/a/b')

    def test_rejects_text_that_is_not_a_url(self):
        with self.assertRaises(ValueError):
            page_url('not a link')


if __name__ == '__main__':
    unittest.main()
