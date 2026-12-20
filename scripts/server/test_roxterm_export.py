import base64
import fcntl
import importlib.util
import io
import os
import pathlib
import subprocess
import tarfile
import tempfile
import time
import unittest
import zipfile
from PIL import Image


def _load_export_module():
    script_path = pathlib.Path(__file__).resolve().with_name("roxterm-export.py")
    spec = importlib.util.spec_from_file_location("roxterm_export", str(script_path))
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


MOD = _load_export_module()


class RoxTermExportScriptTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.home = os.path.realpath(os.path.join(self._tmp.name, "home_user"))
        self.outbox_root = os.path.join(self.home, "roxterm-outbox", "sloth")
        os.makedirs(self.outbox_root, mode=0o700, exist_ok=True)

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def test_version_reports_pillow_and_sha256(self) -> None:
        res = MOD.cmd_version(self.home)
        self.assertEqual("OK", res["status"])
        self.assertEqual(MOD.VERSION, res["version"])
        self.assertTrue(res["pillow"])
        self.assertEqual(64, len(res["sha256"]))

    def test_thumb_resizes_image_to_512px_with_600_perms_and_cache_hit(self) -> None:
        img_path = os.path.join(self.outbox_root, "chart.png")
        Image.new("RGBA", (1200, 800), (15, 160, 220, 200)).save(img_path, format="PNG")

        first = MOD.cmd_thumb(
            self.home,
            self.outbox_root,
            img_path,
            min_free_disk_bytes=1,
        )
        self.assertEqual("OK", first["status"])
        self.assertFalse(first["cached"])
        self.assertEqual((1200, 800), (first["origWidth"], first["origHeight"]))
        self.assertEqual(512, max(first["thumbWidth"], first["thumbHeight"]))
        thumb_file = first["thumbPath"]
        self.assertTrue(os.path.isfile(thumb_file))
        self.assertEqual(0o600, os.stat(thumb_file).st_mode & 0o777)

        second = MOD.cmd_thumb(
            self.home,
            self.outbox_root,
            img_path,
            min_free_disk_bytes=1,
        )
        self.assertEqual("OK", second["status"])
        self.assertTrue(second["cached"])
        self.assertEqual(thumb_file, second["thumbPath"])

    def test_rejects_png_decompression_bomb_and_corrupt_jpeg_safely(self) -> None:
        # 7000 x 7000 = 49 MP (> 40 MP MAX_IMAGE_PIXELS): PIL rejects before huge RAM alloc.
        bomb_path = os.path.join(self.outbox_root, "bomb.png")
        img = Image.new("1", (7000, 7000), 0)
        img.save(bomb_path, format="PNG")
        img.close()

        bomb_res = MOD.cmd_thumb(self.home, self.outbox_root, bomb_path, min_free_disk_bytes=1)
        self.assertEqual("TOO_LARGE", bomb_res["status"])

        corrupt_path = os.path.join(self.outbox_root, "broken.jpg")
        with open(corrupt_path, "wb") as fh:
            fh.write(b"\xff\xd8\xff\xe0NOT_A_REAL_JPEG_DATA")
        corrupt_res = MOD.cmd_thumb(self.home, self.outbox_root, corrupt_path, min_free_disk_bytes=1)
        self.assertEqual("ERROR", corrupt_res["status"])

    def test_rejects_oversize_over_20mb_without_opening_pillow(self) -> None:
        huge_path = os.path.join(self.outbox_root, "huge.png")
        with open(huge_path, "wb") as fh:
            fh.truncate(MOD.MAX_IMAGE_SOURCE_BYTES + 1024)
        res = MOD.cmd_thumb(self.home, self.outbox_root, huge_path, min_free_disk_bytes=1)
        self.assertEqual("TOO_LARGE", res["status"])

    def test_rejects_symlink_escape_traversal_and_ssh_dir(self) -> None:
        outside_file = os.path.join(self._tmp.name, "secret.png")
        Image.new("RGB", (64, 64), (255, 0, 0)).save(outside_file, format="PNG")
        sym_link = os.path.join(self.outbox_root, "escape.png")
        os.symlink(outside_file, sym_link)

        sym_res = MOD.cmd_thumb(self.home, self.outbox_root, sym_link, min_free_disk_bytes=1)
        self.assertEqual("SYMLINK_BLOCKED", sym_res["status"])

        with self.assertRaises(MOD.ExportValidationError) as ctx:
            MOD.validate_target_within_root(
                self.home,
                self.outbox_root,
                os.path.join(self.outbox_root, "..", "other.png"),
            )
        self.assertEqual("CONTAINMENT", ctx.exception.status)

        with self.assertRaises(MOD.ExportValidationError):
            MOD.validate_target_within_root(
                self.home,
                os.path.join(self.home, ".ssh"),
                os.path.join(self.home, ".ssh", "id_ed25519"),
            )

    def test_supports_base64_encoded_hostile_leaf_filename(self) -> None:
        hostile_name = "hostile\u202e\nshot.png"
        hostile_path = os.path.join(self.outbox_root, hostile_name)
        Image.new("RGB", (128, 128), (20, 200, 40)).save(hostile_path, format="PNG")
        b64_arg = base64.b64encode(hostile_path.encode("utf-8")).decode("ascii")
        decoded = MOD._decode_target_arg(None, b64_arg)
        res = MOD.cmd_thumb(self.home, self.outbox_root, decoded, min_free_disk_bytes=1)
        self.assertEqual("OK", res["status"])

    def test_returns_busy_when_flock_already_held_and_no_space_guard(self) -> None:
        img_path = os.path.join(self.outbox_root, "ok.png")
        Image.new("RGB", (32, 32), (0, 0, 255)).save(img_path, format="PNG")
        _, _, _, _, lock_path = MOD._resolve_cache_layout(self.home)

        fd = os.open(lock_path, os.O_CREAT | os.O_RDWR, 0o600)
        try:
            fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
            busy = MOD.cmd_thumb(self.home, self.outbox_root, img_path, min_free_disk_bytes=1)
            self.assertEqual("BUSY", busy["status"])
        finally:
            fcntl.flock(fd, fcntl.LOCK_UN)
            os.close(fd)

        no_space = MOD.cmd_thumb(
            self.home,
            self.outbox_root,
            img_path,
            min_free_disk_bytes=(1024 * 1024 * 1024 * 1024),
        )
        self.assertEqual("NO_SPACE", no_space["status"])

    def test_prune_evicts_expired_and_enforces_byte_budget(self) -> None:
        _, thumbs_dir, archive_dir, zips_dir, _ = MOD._resolve_cache_layout(self.home)
        now = 2_000_000_000.0

        expired_thumb = os.path.join(thumbs_dir, "old.webp")
        expired_zip = os.path.join(zips_dir, "old.zip")
        fresh_old = os.path.join(thumbs_dir, "fresh_older.webp")
        fresh_new = os.path.join(thumbs_dir, "fresh_newer.webp")

        for path, size, mtime in [
            (expired_thumb, 50, now - MOD.THUMB_META_TTL_SEC - 10),
            (expired_zip, 50, now - MOD.ZIP_TTL_SEC - 10),
            (fresh_old, 80, now - 100),
            (fresh_new, 60, now - 10),
        ]:
            with open(path, "wb") as fh:
                fh.write(b"x" * size)
            os.utime(path, (mtime, mtime))

        deleted, remaining = MOD.prune_cache(
            thumbs_dir,
            archive_dir,
            zips_dir,
            now_sec=now,
            max_cache_bytes=100,
        )
        self.assertEqual(3, deleted)
        self.assertEqual(60, remaining)
        self.assertFalse(os.path.exists(expired_thumb))
        self.assertFalse(os.path.exists(expired_zip))
        self.assertFalse(os.path.exists(fresh_old))
        self.assertTrue(os.path.exists(fresh_new))

    def test_archive_list_zip_and_tar_gz_caps_500_rows_and_caches(self) -> None:
        zip_path = os.path.join(self.outbox_root, "many.zip")
        with zipfile.ZipFile(zip_path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
            for idx in range(550):
                zf.writestr(f"dir/item_{idx:03d}.txt", f"payload-{idx}".encode("utf-8"))

        first = MOD.cmd_archive_list(self.home, self.outbox_root, zip_path, min_free_disk_bytes=1)
        self.assertEqual("OK", first["status"])
        self.assertFalse(first["cached"])
        self.assertEqual("zip", first["archiveFormat"])
        self.assertEqual(500, len(first["entries"]))
        self.assertEqual(550, first["totalEntries"])
        self.assertTrue(first["truncated"])

        second = MOD.cmd_archive_list(self.home, self.outbox_root, zip_path, min_free_disk_bytes=1)
        self.assertEqual("OK", second["status"])
        self.assertTrue(second["cached"])
        self.assertEqual(500, len(second["entries"]))

        tgz_path = os.path.join(self.outbox_root, "bundle.tar.gz")
        with tarfile.open(tgz_path, "w:gz") as tf:
            data = b"hello-tar-gz\n"
            ti = tarfile.TarInfo(name="logs/app.log")
            ti.size = len(data)
            tf.addfile(ti, io.BytesIO(data))
            sym = tarfile.TarInfo(name="../escape")
            sym.type = tarfile.SYMTYPE
            sym.linkname = "/etc/passwd"
            tf.addfile(sym)

        tgz_res = MOD.cmd_archive_list(self.home, self.outbox_root, tgz_path, min_free_disk_bytes=1)
        self.assertEqual("OK", tgz_res["status"])
        self.assertEqual("tar.gz", tgz_res["archiveFormat"])
        self.assertEqual(1, tgz_res["suspiciousCount"])
        self.assertTrue(any(e["isSuspicious"] and e["isSymlink"] for e in tgz_res["entries"]))

    def test_archive_list_detects_zip_bomb_and_handles_unsupported_or_corrupt(self) -> None:
        bomb_zip = os.path.join(self.outbox_root, "bomb.zip")
        with zipfile.ZipFile(bomb_zip, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
            # 12 MB nol terkompresi menjadi ~12 KB (rasio > 1000:1) tanpa menghabiskan RAM.
            zf.writestr("zeros.bin", b"\x00" * (12 * 1024 * 1024))

        bomb_res = MOD.cmd_archive_list(self.home, self.outbox_root, bomb_zip, min_free_disk_bytes=1)
        self.assertEqual("ZIP_BOMB", bomb_res["status"])
        self.assertTrue(bomb_res["bombDetected"])

        seven_z = os.path.join(self.outbox_root, "packed.7z")
        with open(seven_z, "wb") as fh:
            fh.write(b"7z\xbc\xaf\x27\x1c\x00\x04dummy")
        unsup_res = MOD.cmd_archive_list(self.home, self.outbox_root, seven_z, min_free_disk_bytes=1)
        self.assertEqual("UNSUPPORTED", unsup_res["status"])

        bad_zip = os.path.join(self.outbox_root, "corrupt.zip")
        with open(bad_zip, "wb") as fh:
            fh.write(b"PK_NOT_A_VALID_ZIP_FILE")
        err_res = MOD.cmd_archive_list(self.home, self.outbox_root, bad_zip, min_free_disk_bytes=1)
        self.assertEqual("ERROR", err_res["status"])

    def test_zip_stored_skips_symlinks_and_heavy_dirs_and_cleans_up_temp_zip(self) -> None:
        folder = os.path.join(self.outbox_root, "release_bundle")
        sub = os.path.join(folder, "sub")
        heavy = os.path.join(folder, "node_modules")
        os.makedirs(sub, exist_ok=True)
        os.makedirs(heavy, exist_ok=True)

        with open(os.path.join(folder, "a.txt"), "wb") as fh:
            fh.write(b"hello-a\n")
        with open(os.path.join(sub, "b.bin"), "wb") as fh:
            fh.write(b"binary-b" * 16)
        with open(os.path.join(folder, ".env"), "wb") as fh:
            fh.write(b"SECRET=1")
        with open(os.path.join(heavy, "dep.js"), "wb") as fh:
            fh.write(b"ignored")

        outside = os.path.join(self._tmp.name, "outside_secret.txt")
        with open(outside, "wb") as fh:
            fh.write(b"DO_NOT_INCLUDE")
        os.symlink(outside, os.path.join(folder, "link_out.txt"))

        res = MOD.cmd_zip(
            self.home,
            self.outbox_root,
            folder,
            include_hidden=False,
            min_free_disk_bytes=1,
        )
        self.assertEqual("OK", res["status"])
        self.assertEqual(2, res["fileCount"])
        self.assertEqual(1, res["skippedSymlinks"])
        zip_path = res["zipPath"]
        self.assertTrue(os.path.isfile(zip_path))
        self.assertEqual(0o600, os.stat(zip_path).st_mode & 0o777)

        with zipfile.ZipFile(zip_path, "r") as zf:
            names = sorted(zf.namelist())
            self.assertEqual(["release_bundle/a.txt", "release_bundle/sub/b.bin"], names)
            for info in zf.infolist():
                self.assertEqual(zipfile.ZIP_STORED, info.compress_type)

        clean_ok = MOD.cmd_cleanup_zip(self.home, zip_path)
        self.assertEqual("OK", clean_ok["status"])
        self.assertTrue(clean_ok["deleted"])
        self.assertFalse(os.path.exists(zip_path))

        # Menolak penghapusan di luar ~/.cache/roxterm-export/zips/.
        with self.assertRaises(MOD.ExportValidationError) as ctx:
            MOD.cmd_cleanup_zip(self.home, os.path.join(self.outbox_root, "a.txt"))
        self.assertEqual("CONTAINMENT", ctx.exception.status)

    def test_zip_rejects_over_file_limit_or_over_200mb_limit(self) -> None:
        many_dir = os.path.join(self.outbox_root, "too_many")
        os.makedirs(many_dir, exist_ok=True)
        for i in range(6):
            with open(os.path.join(many_dir, f"f_{i}.txt"), "wb") as fh:
                fh.write(b"x")

        too_many_res = MOD.cmd_zip(
            self.home,
            self.outbox_root,
            many_dir,
            min_free_disk_bytes=1,
            max_files=5,
        )
        self.assertEqual("TOO_LARGE", too_many_res["status"])

        too_big_res = MOD.cmd_zip(
            self.home,
            self.outbox_root,
            many_dir,
            min_free_disk_bytes=1,
            max_source_bytes=3,
        )
        self.assertEqual("TOO_LARGE", too_big_res["status"])

    def test_unified_cleanup_script_prunes_inbox_outbox_and_cache(self) -> None:
        script_sh = pathlib.Path(__file__).resolve().with_name("roxterm-inbox-cleanup.sh")
        inbox_dir = os.path.join(self.home, "roxterm-inbox")
        agent_inbox = os.path.join(inbox_dir, "agent1", "2026-11-01")
        agent_outbox = os.path.join(self.outbox_root, "agent1")
        os.makedirs(agent_inbox, exist_ok=True)
        os.makedirs(agent_outbox, exist_ok=True)

        old_part = os.path.join(agent_inbox, "orphan.bin.part")
        old_inbox_file = os.path.join(agent_inbox, "expired.txt")
        old_outbox_file = os.path.join(agent_outbox, "stale_report.txt")
        fresh_outbox_file = os.path.join(agent_outbox, "fresh_report.txt")
        for p in (old_part, old_inbox_file, old_outbox_file, fresh_outbox_file):
            with open(p, "wb") as fh:
                fh.write(b"payload")

        stale_ts = time.time() - (9 * 86400)
        os.utime(old_part, (stale_ts, stale_ts))
        os.utime(old_inbox_file, (stale_ts, stale_ts))
        os.utime(old_outbox_file, (stale_ts, stale_ts))

        cache_zip_dir = os.path.join(self.home, ".cache", "roxterm-export", "zips")
        os.makedirs(cache_zip_dir, exist_ok=True)
        stale_zip = os.path.join(cache_zip_dir, "old.zip")
        with open(stale_zip, "wb") as fh:
            fh.write(b"PK")
        os.utime(stale_zip, (stale_ts, stale_ts))

        env = os.environ.copy()
        env["HOME"] = self.home
        env["ROXTERM_EXPORT_SCRIPT"] = str(pathlib.Path(__file__).resolve().with_name("roxterm-export.py"))

        dry_res = subprocess.run(
            ["bash", str(script_sh), "--dry-run"],
            env=env,
            capture_output=True,
            text=True,
            check=True,
        )
        self.assertIn("[DRY-RUN] rm", dry_res.stdout)
        self.assertTrue(os.path.exists(old_outbox_file))

        real_res = subprocess.run(
            ["bash", str(script_sh)],
            env=env,
            capture_output=True,
            text=True,
            check=True,
        )
        self.assertIn("ROX_CLEANUP_STATUS=OK", real_res.stdout)
        self.assertIn("ROX_CLEANUP_OUTBOX_STATUS=OK", real_res.stdout)
        self.assertIn("ROX_CLEANUP_OUTBOX_DELETED_EXPIRED=1", real_res.stdout)
        self.assertIn("ROX_CLEANUP_CACHE_STATUS=OK", real_res.stdout)
        self.assertFalse(os.path.exists(old_part))
        self.assertFalse(os.path.exists(old_inbox_file))
        self.assertFalse(os.path.exists(old_outbox_file))
        self.assertTrue(os.path.exists(fresh_outbox_file))
        self.assertFalse(os.path.exists(stale_zip))


if __name__ == "__main__":
    unittest.main()
