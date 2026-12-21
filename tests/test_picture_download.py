import tempfile
import unittest
from pathlib import Path

from pc.downloads.download_jobs import IMAGE_TYPES, media_export_args, picture_export_args, ready_cookie_file, start_download, trim_save_dir


class PictureDownloadTests(unittest.TestCase):
    def test_image_and_gif_save_in_the_image_folder(self):
        self.assertEqual(trim_save_dir("image").name, "image")
        self.assertEqual(trim_save_dir("gif").name, "image")
        self.assertEqual(trim_save_dir("mp4").name, "video")

    def test_image_export_keeps_the_chosen_type(self):
        args = picture_export_args("image", "png", "720")
        self.assertIn("-frames:v", args)
        self.assertIn("scale=720:720:force_original_aspect_ratio=decrease", args)

    def test_gif_export_uses_the_chosen_width(self):
        args = picture_export_args("gif", "jpg", "360")
        self.assertTrue(any("scale=360:" in part for part in args))

    def test_netscape_true_without_a_leading_dot_is_repaired(self):
        with tempfile.TemporaryDirectory() as folder:
            source = Path(folder) / "facebook.txt"
            source.write_text(
                "# Netscape HTTP Cookie File\nwww.facebook.com\tTRUE\t/\tFALSE\t0\tdatr\tvalue\n",
                encoding="utf-8",
            )
            ready = ready_cookie_file(source)
            text = ready.read_text(encoding="utf-8")
            self.assertIn(".www.facebook.com\tTRUE\t/\tFALSE\t0\tdatr\tvalue", text)
            self.assertEqual(source.read_text(encoding="utf-8").splitlines()[1], "www.facebook.com\tTRUE\t/\tFALSE\t0\tdatr\tvalue")

    def test_tiff_is_an_image_type(self):
        self.assertIn("tiff", IMAGE_TYPES)

    def test_unknown_image_type_is_rejected(self):
        with self.assertRaises(ValueError):
            start_download({
                "url": "https://example.com/video",
                "format": "image",
                "image_type": "tga",
                "quality": "best",
                "auth_source": "none",
            })

    def test_music_and_video_types_save_in_their_folders(self):
        self.assertEqual(trim_save_dir("ogg").name, "music")
        self.assertEqual(trim_save_dir("webm").name, "video")
        self.assertIn("libvorbis", media_export_args("ogg", "192"))
        self.assertIn("libvpx-vp9", media_export_args("webm", "best"))


if __name__ == "__main__":
    unittest.main()
