import io
import json
import runpy
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import MagicMock, Mock, patch
from xml.etree import ElementTree as ET

CLI = Path(__file__).resolve().parents[1] / "mbrc-device"
tool = runpy.run_path(str(CLI))
env = tool["main"].__globals__
Failure = tool["Failure"]


class DeviceTest(unittest.TestCase):
    def test_require_explicit_transport_and_fixed_commands(self):
        for args in (
            ["status"],
            ["status", "--transport", "0"],
            ["shell", "--transport", "1"],
            ["install", "--transport", "1", "other.apk"],
        ):
            self.assertEqual(
                subprocess.run(
                    [CLI, *args], check=False, capture_output=True
                ).returncode,
                2,
            )

    def test_dry_run_never_needs_adb(self):
        for action in ("queue", "scroll", "memory", "status", "install"):
            report = subprocess.check_output(
                [CLI, action, "--transport", "1", "--dry-run"]
            )
            self.assertTrue(json.loads(report)["dry_run"])

    def test_remote_requires_paired_transport(self):
        adb = Mock(return_value="host:5555")
        for remote in (True, False):
            with self.assertRaises(Failure):
                tool["transport"](adb, remote)
        adb.return_value = "usb:1"
        tool["transport"](adb, False)
        adb.return_value = "adb-device._adb-tls-connect._tcp"
        tool["transport"](adb, True)

    def test_focus_guard(self):
        adb = Mock(return_value="mCurrentFocus=other")
        with self.assertRaises(Failure):
            tool["screen"](adb)
        adb.assert_called_once()

    def test_queue_probe_only_requests_v4_and_one_complete_page(self):
        for size in (0, 1, 99, 100, 101):
            with self.subTest(size=size):
                row = {"title": "one", "artist": "a", "path": "p"}
                page = {"offset": 0, "total": size, "data": [row] * size}
                replies = [
                    ("player", "MusicBee"),
                    ("protocol", 4),
                    ("nowplayinglist", page),
                ]
                body = "".join(
                    json.dumps({"context": k, "data": v}) + "\n" for k, v in replies
                )
                sock = MagicMock()
                sock.makefile.return_value = io.BytesIO(body.encode())
                with (
                    patch.object(
                        Path,
                        "read_text",
                        return_value='export MBRC_DESKTOP_DESTINATION="quic://192.168.1.1:1234"',
                    ),
                    patch.object(tool["socket"], "create_connection") as connect,
                ):
                    connect.return_value.__enter__.return_value = sock
                    if 1 <= size <= 100:
                        self.assertEqual(len(tool["queue_snapshot"]()), size)
                    else:
                        with self.assertRaises(Failure):
                            tool["queue_snapshot"]()
                calls = [json.loads(c.args[0]) for c in sock.sendall.call_args_list]
                self.assertEqual([c["context"] for c in calls], [k for k, _ in replies])
                self.assertTrue(calls[1]["data"]["no_broadcast"])
                self.assertEqual(calls[2]["data"], {"offset": 0, "limit": 100})

    def test_public_host_rejected_before_connection(self):
        with (
            patch.object(
                Path,
                "read_text",
                return_value="MBRC_DESKTOP_DESTINATION=quic://8.8.8.8:1234",
            ),
            patch.object(tool["socket"], "create_connection") as connect,
            self.assertRaisesRegex(Failure, "expected-lan-host"),
        ):
            tool["queue_snapshot"]()
        connect.assert_not_called()

    def test_queue_excludes_mini_player_and_retains_duplicates(self):
        queue = [("one", "a", "path"), ("one", "a", "path")]
        nodes = ET.fromstring(
            '<root><node scrollable="false"><node clickable="true"><node text="one"/><node text="a"/></node>'
            '<node clickable="true"><node text="one"/><node text="a"/></node></node><node text="one"/></root>'
        )
        with patch.dict(
            env,
            focus=Mock(),
            navigate=Mock(return_value=list(nodes)),
            queue_snapshot=lambda: queue,
        ):
            self.assertEqual(tool["check_queue"](Mock()), {"matched_rows": 2})
            queue[1] = ("two", "a", "other")
            with self.assertRaisesRegex(Failure, "queue-mismatch"):
                tool["check_queue"](Mock())

    def test_reject_queue_changes(self):
        with (
            patch.dict(
                env,
                focus=Mock(),
                navigate=Mock(
                    return_value=[ET.fromstring('<node scrollable="true"/>')]
                ),
                queue_snapshot=Mock(side_effect=[[("one", "a", "p")], []]),
            ),
            self.assertRaisesRegex(Failure, "queue-changed"),
        ):
            tool["check_queue"](Mock())

    def test_tracks_selects_rows_inside_pager(self):
        pager = ET.fromstring(
            '<node scrollable="true"><node scrollable="true">'
            '<node clickable="true"/><node clickable="true"/></node></node>'
        )
        self.assertIs(tool["list_area"](list(pager.iter())), pager[0])
        for nodes in ([pager], [pager[0], pager[0]]):
            with self.assertRaises(Failure):
                tool["list_area"](nodes)

    def test_frame_counters(self):
        text = "Total frames rendered: 10\nJanky frames: 1\n50th percentile: 6ms\n95th percentile: 14ms"
        self.assertEqual(tool["frames"](text)["95th percentile"], 14)
        for invalid in (
            "",
            text.replace("10", "0"),
            text.replace("10", "1").replace("frames: 1", "frames: 2"),
        ):
            with self.assertRaises(Failure):
                tool["frames"](invalid)

    def test_memory_keeps_pss_separate_from_rss(self):
        adb = Mock(
            return_value="Java Heap: 1 4\nNative Heap: 2 6\nGraphics: 3\nCode: 4\n"
            "TOTAL PSS: 10 TOTAL RSS: 20"
        )
        self.assertEqual(tool["memory"](adb)["TOTAL PSS"], 10)
        adb.return_value = "TOTAL RSS: 20"
        with self.assertRaises(Failure):
            tool["memory"](adb)

    def test_install_checks_before_adb_and_verifies_after(self):
        with (
            tempfile.TemporaryDirectory() as temp,
            patch.object(Path, "home", return_value=Path(temp)),
        ):
            folder = Path(temp)
            checkout = tool["hashlib"].sha256(bytes(Path.cwd())).hexdigest()[:16]
            cache = folder / ".cache/mbrc-check" / checkout
            cache.mkdir(parents=True)
            apk = cache / "debug.apk"
            apk.write_bytes(b"fixture")
            digest = tool["digest"](apk)
            report = {
                "ok": True,
                "schema": 1,
                "tasks": [":app:assembleGithubDebug"],
                "revision": "rev",
                "dirty": False,
                "checkout": checkout,
                "apk_sha256": digest,
                "debug_cert_sha256": "key",
            }
            adb = Mock(return_value="Success")
            with patch.dict(
                env,
                run=lambda *a: "rev" if "HEAD" in a else "",
                certificate=lambda path: "key",
                installed=lambda *a: (digest, "key"),
            ):
                for override in (
                    {"ok": False},
                    {"tasks": []},
                    {"checkout": "wrong"},
                    {"dirty": True},
                    {"revision": "old"},
                    {"apk_sha256": "bad"},
                    {"debug_cert_sha256": "bad"},
                    {},
                ):
                    (cache / "latest.json").write_text(json.dumps(report | override))
                    with self.assertRaises(Failure):
                        tool["update"](adb, folder, "key" if override else "other", {})
                    adb.assert_not_called()
                result = {}
                tool["update"](adb, folder, "key", result)
                self.assertEqual(result["install_stage"], "verified")
                self.assertEqual(result["apk_sha256"], digest)
                adb.assert_called_once_with(
                    "install", "-r", str(folder / "candidate.apk")
                )

                with (
                    patch.dict(env, installed=lambda *a: ("other", "key")),
                    self.assertRaisesRegex(Failure, "installation-mismatch"),
                ):
                    tool["update"](adb, folder, "key", result)
                self.assertEqual(result["install_stage"], "verifying")

    def test_focus_rejects_similar_packages_and_multiple_windows(self):
        focused = "mCurrentFocus=Window{123 u0 " + tool["APP"] + "/MainActivity}"
        tool["focus"](Mock(return_value=focused))
        for value in (
            focused.replace("u0 ", "u0 other."),
            focused + "\nmCurrentFocus=other",
        ):
            with self.assertRaises(Failure):
                tool["focus"](Mock(return_value=value))

    def test_missing_and_split_installs_are_refused_before_pull(self):
        for path in (
            "",
            "package:/data/app/test/base.apk\npackage:/data/app/test/split.apk",
        ):
            adb = Mock(return_value=path)
            with self.assertRaises(Failure):
                tool["installed"](adb, Path("."))
            adb.assert_called_once_with("shell", "pm", "path", tool["APP"])


if __name__ == "__main__":
    unittest.main()
