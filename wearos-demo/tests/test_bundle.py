import hashlib
import ctypes
import json
import os
from pathlib import Path
import shutil
import socket
import struct
import subprocess
import tempfile
import threading
import unittest
import zipfile


ROOT = Path(__file__).resolve().parents[1]
POWERSHELL = shutil.which("powershell.exe")
COMPILER = Path(os.environ.get("WINDIR", "")) / "Microsoft.NET" / "Framework64" / "v4.0.30319" / "csc.exe"


@unittest.skipUnless(os.name == "nt" and POWERSHELL and COMPILER.is_file(), "Windows PowerShell and C# compiler required")
class StandaloneTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.temp = tempfile.TemporaryDirectory(prefix="weartak standalone test ")
        cls.output = Path(cls.temp.name)
        cls.builder = ROOT / "Build-WEARTAK-SIM-DEV.ps1"
        published = os.environ.get("WEARTAK_SIM_EXE_UNDER_TEST")
        if published:
            cls.launcher = Path(published)
            digest = hashlib.sha256(cls.launcher.read_bytes()).hexdigest()
            expected_digest = os.environ.get("WEARTAK_SIM_EXE_SHA256", "").lower()
            if not expected_digest or digest != expected_digest:
                raise AssertionError("Published EXE hash mismatch or WEARTAK_SIM_EXE_SHA256 is missing.")
        else:
            result = cls.run_builder(cls.output)
            if result.returncode:
                raise AssertionError(result.stdout + result.stderr)
            launchers = list(cls.output.glob("WEARTAK-SIM-DEV-*-windows-x86_64.exe"))
            if len(launchers) != 1:
                raise AssertionError("Expected one standalone EXE.")
            cls.launcher = launchers[0]
        cls.child = cls.output / "ConsoleChild.exe"
        result = subprocess.run(
            [str(COMPILER), "/nologo", "/target:exe", "/out:" + str(cls.child),
             str(ROOT / "tests" / "ConsoleChild.cs")],
            capture_output=True, text=True, timeout=30, creationflags=subprocess.CREATE_NO_WINDOW,
        )
        if result.returncode:
            raise AssertionError(result.stdout + result.stderr)
        cls.probe = cls.output / "LauncherProbe.exe"
        result = subprocess.run(
            [str(COMPILER), "/nologo", "/target:exe", "/reference:System.Web.Extensions.dll", "/reference:System.Security.dll",
             "/out:" + str(cls.probe), str(ROOT / "tests" / "LauncherProbe.cs")],
            capture_output=True, text=True, timeout=30, creationflags=subprocess.CREATE_NO_WINDOW,
        )
        if result.returncode:
            raise AssertionError(result.stdout + result.stderr)

    @classmethod
    def tearDownClass(cls):
        cls.temp.cleanup()

    @classmethod
    def run_builder(cls, output, env=None):
        return subprocess.run(
            [POWERSHELL, "-NoProfile", "-File", str(cls.builder), "-OutputDirectory", str(output)],
            capture_output=True, text=True, env=env, timeout=120, creationflags=subprocess.CREATE_NO_WINDOW,
        )

    def probe_run(self, *args, input=None):
        return subprocess.run(
            [str(self.probe), str(self.launcher), *map(str, args)],
            input=input, capture_output=True, text=True, timeout=30, creationflags=subprocess.CREATE_NO_WINDOW,
        )

    def test_acceleration_requires_successful_process_and_structured_status(self):
        fixture = self.output / "acceleration.txt"
        for exit_code, output, usable in [
            (0, "accel:\r\n0\r\nWHPX is installed and usable.\r\naccel\r\n", True),
            (0, "accel:\n0\nAEHD is installed and usable.\naccel\n", True),
            (1, "accel:\n0\nWHPX\naccel\n", False),
            (0, "accel:\n12\nHypervisor unavailable\naccel\n", False),
            (12, "accel:\n12\nHypervisor unavailable\naccel\n", False),
        ]:
            with self.subTest(exit_code=exit_code, output=output):
                fixture.write_bytes(output.encode("ascii"))
                result = self.probe_run("acceleration-result", exit_code, fixture)
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertEqual(result.stdout.strip(), str(usable))
        fixture.write_text("unrecognized failure")
        result = self.probe_run("acceleration-result", 0, fixture)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("unrecognized result", result.stderr)

    def test_acceleration_ready_needs_no_setup_or_capability_queries(self):
        result = self.probe_run("acceleration-flow", "true", "true", "unknown", "unknown", "0", input="")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("checks=1;firmware=0;feature=0;enables=0", result.stdout)
        self.assertNotIn("[y/n]", result.stdout)

    def test_acceleration_setup_decline_and_eof_never_elevate(self):
        for answer in ["n\n", ""]:
            with self.subTest(answer=answer):
                result = self.probe_run("acceleration-flow", "false", "true", "true", "2", "0", input=answer)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("enables=0", result.stdout)
                self.assertIn("No Windows feature was changed", result.stderr)

    def test_acceleration_disabled_firmware_and_enabled_platform_do_not_reinstall(self):
        for firmware, state, message in [("false", "2", "BIOS/UEFI"), ("true", "1", "already enabled")]:
            with self.subTest(firmware=firmware, state=state):
                result = self.probe_run("acceleration-flow", "false", "false", firmware, state, "0", input="y\n")
                self.assertNotEqual(result.returncode, 0)
                self.assertIn(message, result.stderr)
                self.assertIn("enables=0", result.stdout)
                self.assertNotIn("[y/n]", result.stdout)

    def test_acceleration_setup_only_continues_after_successful_recheck(self):
        for platform in ["2", "3", "unknown"]:
            for exit_code in ["0", "3010"]:
                with self.subTest(platform=platform, exit_code=exit_code):
                    result = self.probe_run("acceleration-flow", "false", "true", "unknown", platform, exit_code, input="y\n")
                    self.assertEqual(result.returncode, 0, result.stderr)
                    self.assertIn("enables=1", result.stdout)
                    self.assertIn("checks=2", result.stdout)
                    self.assertIn("continuing without restarting Windows", result.stdout)

    def test_acceleration_setup_cancellation_failure_and_pending_restart_stop(self):
        for code, message, checks in [
            ("cancel", "administrator approval was cancelled", 1),
            ("5", "Windows feature setup failed", 1),
            ("-2146498548", "Windows feature setup failed", 1),
            ("3010", "Windows requires a restart", 2),
            ("0", "acceleration is still unavailable", 2),
        ]:
            with self.subTest(code=code):
                result = self.probe_run("acceleration-flow", "false", "false", "true", "2", code, input="y\n")
                self.assertNotEqual(result.returncode, 0)
                self.assertIn(message, result.stderr)
                self.assertIn("enables=1", result.stdout)
                self.assertIn("checks=" + str(checks), result.stdout)

    def test_platform_setup_uses_only_trusted_dism_no_restart_and_uac(self):
        result = self.probe_run("platform-setup-info")
        self.assertEqual(result.returncode, 0, result.stderr)
        info = json.loads(result.stdout)
        self.assertEqual(Path(info["FileName"]), Path(os.environ["WINDIR"]) / "System32" / "dism.exe")
        self.assertEqual(info["WorkingDirectory"], str(Path(info["FileName"]).parent))
        self.assertEqual(info["Arguments"], "/Online /Enable-Feature /FeatureName:HypervisorPlatform /All /NoRestart /English")
        self.assertTrue(info["UseShellExecute"])
        self.assertEqual(info["Verb"], "runas")

    def test_acceleration_check_captures_diagnostics_and_bounds_wait(self):
        result = self.probe_run("acceleration-check", self.child, "acceleration-check")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("[emulator acceleration] WHPX is installed and usable.", result.stdout)
        self.assertIn("[emulator acceleration stderr] fixture profile=%USERPROFILE%", result.stdout)
        self.assertIn("usable=True", result.stdout)
        result = self.probe_run("acceleration-check", self.child, "acceleration-timeout")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("acceleration check timed out", result.stderr)

    def test_build_is_single_exe_and_rejects_arguments(self):
        self.assertEqual(self.launcher.read_bytes()[:2], b"MZ")
        self.assertFalse(list(self.output.glob("*.ps1")))
        result = subprocess.run([str(self.launcher), "invalid"], input="", capture_output=True, text=True, timeout=30, creationflags=subprocess.CREATE_NO_WINDOW)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("does not accept arguments", result.stderr)
        worker = subprocess.run(
            [str(self.launcher), "--apply-update"], stdin=subprocess.DEVNULL,
            capture_output=True, text=True, timeout=5, creationflags=subprocess.CREATE_NO_WINDOW,
        )
        self.assertNotEqual(worker.returncode, 0)

    def test_emulator_failure_prints_both_streams_before_exit_summary(self):
        result = self.probe_run("emulator-output", self.child, "emulator-failure")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("[emulator stdout] startup progress 2047", result.stdout)
        self.assertIn("[emulator stderr] graphics diagnostic 2047", result.stdout)
        self.assertIn("[emulator stderr] ERROR: x86_64 emulation requires hardware acceleration.", result.stdout)
        self.assertIn("fixture profile=%USERPROFILE%", result.stdout)
        self.assertIn("Emulator exited before boot, code 1.", result.stderr)
        self.assertIn("Copy the console text", result.stderr)
        self.assertIn("https://developer.android.com/studio/run/emulator-acceleration", result.stderr)
        result = self.probe_run("emulator-output", self.child, "emulator-success")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("[emulator stdout] emulator fixture completed", result.stdout)
        self.assertNotIn("Emulator exited before boot", result.stderr)

    def test_exe_embeds_weartak_dev_icon(self):
        kernel = ctypes.WinDLL("kernel32", use_last_error=True)
        kernel.LoadLibraryExW.argtypes = [ctypes.c_wchar_p, ctypes.c_void_p, ctypes.c_uint]
        kernel.LoadLibraryExW.restype = ctypes.c_void_p
        kernel.FreeLibrary.argtypes = [ctypes.c_void_p]
        callback_type = ctypes.WINFUNCTYPE(
            ctypes.c_bool, ctypes.c_void_p, ctypes.c_void_p, ctypes.c_void_p, ctypes.c_ssize_t)
        kernel.EnumResourceNamesW.argtypes = [
            ctypes.c_void_p, ctypes.c_void_p, callback_type, ctypes.c_ssize_t]
        kernel.FindResourceW.argtypes = [ctypes.c_void_p, ctypes.c_void_p, ctypes.c_void_p]
        kernel.FindResourceW.restype = ctypes.c_void_p
        kernel.LoadResource.argtypes = [ctypes.c_void_p, ctypes.c_void_p]
        kernel.LoadResource.restype = ctypes.c_void_p
        kernel.SizeofResource.argtypes = [ctypes.c_void_p, ctypes.c_void_p]
        kernel.LockResource.argtypes = [ctypes.c_void_p]
        kernel.LockResource.restype = ctypes.c_void_p
        module = kernel.LoadLibraryExW(str(self.launcher), None, 2)
        self.assertTrue(module, ctypes.get_last_error())
        try:
            groups = []
            @callback_type
            def collect(module, kind, name, parameter):
                groups.append(name)
                return True
            self.assertTrue(kernel.EnumResourceNamesW(module, 14, collect, 0))
            self.assertEqual(len(groups), 1)

            def resource(name, kind):
                entry = kernel.FindResourceW(module, name, kind)
                self.assertTrue(entry)
                size = kernel.SizeofResource(module, entry)
                pointer = kernel.LockResource(kernel.LoadResource(module, entry))
                self.assertTrue(pointer)
                return ctypes.string_at(pointer, size)

            group = resource(groups[0], 14)
            icon = (ROOT / "WearTAK-Dev.ico").read_bytes()
            self.assertEqual(group[:6], icon[:6])
            count = struct.unpack_from("<H", group, 4)[0]
            for index in range(count):
                image = struct.unpack_from("<BBBBHHIH", group, 6 + index * 14)
                original = struct.unpack_from("<BBBBHHII", icon, 6 + index * 16)
                self.assertEqual(image[:-1], original[:-1])
                self.assertEqual(resource(image[-1], 3),
                                 icon[original[-1]:original[-1] + original[-2]])
        finally:
            kernel.FreeLibrary(module)

    def test_update_worker_accepts_parent_that_exited_before_it_started(self):
        result = self.probe_run("wait-missing-parent")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "returned")

    def test_update_worker_accepts_versioned_stage_with_canonical_install_name(self):
        target = self.output / "WEARTAK-SIM-DEV.exe"
        stage_name = ".WEARTAK-SIM-DEV-20990101T000000000Z-deadbeef-windows-x86_64.exe." + "a" * 32 + ".staged"
        stage = target.parent / stage_name
        result = self.probe_run("update-paths", target, stage)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "True")
        outside = self.output.parent / stage_name
        result = self.probe_run("update-paths", target, outside)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "False")

    def test_self_update_accepts_downloaded_versioned_launcher_name(self):
        versioned = self.output / "WEARTAK-SIM-DEV-20990101T000000000Z-deadbeef-windows-x86_64.exe"
        result = self.probe_run("update-target-name", versioned)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "True")
        canonical = self.output / "WEARTAK-SIM-DEV.exe"
        result = self.probe_run("update-target-name", canonical)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "True")
        invalid = self.output / "launcher.exe"
        result = self.probe_run("update-target-name", invalid)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "False")

    def test_update_cleanup_removes_worker_and_all_update_artifacts(self):
        result = self.probe_run("cleanup-test", self.output)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "clean")

    def test_selection_rejects_ambiguous_or_untrusted_metadata(self):
        name = "WearTAK-Dev-5.9.0-vc615-Emulator-x86_64.apk"
        asset = {
            "name": name, "digest": "sha256:" + "1" * 64, "state": "uploaded",
            "browser_download_url": "https://github.com/aegorsuch/weartak-wearos/releases/download/WearTAK-Dev/" + name,
        }
        watch = {"name": "WearTAK-Dev-5.9.0-Watch-armeabi-v7a.apk"}
        base = {"tag_name": "WearTAK-Dev", "draft": False, "prerelease": True, "assets": [asset, watch]}
        cases = [
            (base, True),
            ({**base, "assets": [watch]}, False),
            ({**base, "assets": [asset, asset]}, False),
            ({**base, "assets": [asset, {"name": "WearTAK-Dev-provenance.json"}]}, False),
            ({**base, "assets": [{**asset, "digest": "sha256:bad"}]}, False),
            ({**base, "assets": [{**asset, "browser_download_url": "https://example.com/" + name}]}, False),
            ({**base, "draft": True}, False),
        ]
        for index, (data, valid) in enumerate(cases):
            with self.subTest(index=index):
                fixture = self.output / ("release-" + str(index) + ".json")
                fixture.write_text(json.dumps(data), encoding="utf-8")
                result = self.probe_run("select", fixture)
                self.assertEqual(result.returncode == 0, valid, result.stderr)
                if valid:
                    self.assertEqual(result.stdout.strip(), name)

    def test_zip_path_and_symlink_safety(self):
        for index, (name, symlink, valid) in enumerate([
            ("nested/file.txt", False, True),
            ("../escape.txt", False, False),
            ("link", True, False),
        ]):
            archive = self.output / ("archive-" + str(index) + ".zip")
            with zipfile.ZipFile(archive, "w") as out:
                entry = zipfile.ZipInfo(name)
                if symlink:
                    entry.create_system = 3
                    entry.external_attr = 0o120777 << 16
                out.writestr(entry, "content")
            result = self.probe_run("extract", archive, self.output / ("extract-" + str(index)))
            self.assertEqual(result.returncode == 0, valid, result.stderr)
        self.assertFalse((self.output / "escape.txt").exists())

    def test_batch_quoting_and_isolation_environment(self):
        batch = self.output / "argument test.cmd"
        batch.write_text("@echo off\necho arg=%~1\necho usb=%ADB_USB% mdns=%ADB_MDNS% emu=%ADB_EMU%\necho legacy=%ANDROID_SDK_HOME%%ANDROID_PREFS_ROOT%\n", encoding="ascii")
        old = {key: os.environ.get(key) for key in ("ANDROID_SDK_HOME", "ANDROID_PREFS_ROOT")}
        try:
            os.environ["ANDROID_SDK_HOME"] = "conflicting"
            os.environ["ANDROID_PREFS_ROOT"] = "conflicting"
            result = self.probe_run("batch", batch, "space safe")
        finally:
            for key, value in old.items():
                if value is None:
                    os.environ.pop(key, None)
                else:
                    os.environ[key] = value
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("arg=space safe", result.stdout)
        self.assertIn("usb=0 mdns=0 emu=0", result.stdout)
        self.assertIn("legacy=\n", result.stdout)
        for unsafe in ("%PATH%", "space & unsafe"):
            result = self.probe_run("batch", batch, unsafe)
            self.assertNotEqual(result.returncode, 0)
            self.assertIn("unsupported shell metacharacters", result.stderr)

    def test_digest_mismatch_is_rejected(self):
        fixture = self.output / "hash fixture.bin"
        fixture.write_bytes(b"fixture")
        digest = hashlib.sha256(fixture.read_bytes()).hexdigest()
        self.assertEqual(self.probe_run("hash", fixture, digest).returncode, 0)
        result = self.probe_run("hash", fixture, "0" * 64)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("checksum does not match", result.stderr)

    def test_new_avd_uses_official_large_round_watch_profile(self):
        sdk = self.output / "new-avd-sdk"
        manager = sdk / "cmdline-tools" / "latest" / "bin" / "avdmanager.bat"
        manager.parent.mkdir(parents=True)
        home = self.output / "new-avd-home"
        home.mkdir()
        avd = home / "WearTAK_Demo.avd"
        ini = home / "WearTAK_Demo.ini"
        marker = home / "creation-arguments.txt"
        manager.write_text(
            '@echo off\n'
            f'echo %*>"{marker}"\n'
            f'mkdir "{avd}"\n'
            f'echo path={avd}>"{ini}"\n'
            f'echo hw.keyboard = no>"{avd / "config.ini"}"\n'
            'exit /b 0\n',
            encoding="ascii",
        )
        result = self.probe_run("ensure-avd", sdk, home)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn('"--device" "wearos_large_round"', marker.read_text())
        self.assertNotIn("wearos_small_round", marker.read_text())
        self.assertIn("hw.keyboard = yes", (avd / "config.ini").read_text())

    def test_existing_avd_keeps_display_and_accessibility_preferences(self):
        home = self.output / "existing-avd-home"
        home.mkdir()
        avd = home / "WearTAK_Demo.avd"
        avd.mkdir()
        ini = home / "WearTAK_Demo.ini"
        ini.write_text(f"path={avd}\n", encoding="ascii")
        config = avd / "config.ini"
        config.write_bytes(b"hw.lcd.width=384\nhw.keyboard = no\nhw.lcd.height=384\nhw.lcd.density=320\n")
        userdata = avd / "userdata-qemu.img"
        userdata.write_bytes(b"existing app data and deliberate accessibility settings")
        before = {path: path.read_bytes() for path in (ini, userdata)}
        result = self.probe_run("ensure-avd", self.output / "absent-sdk", home)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(before, {path: path.read_bytes() for path in before})
        self.assertEqual(config.read_bytes(), b"hw.lcd.width=384\nhw.keyboard = yes\nhw.lcd.height=384\nhw.lcd.density=320\n")
        updated = config.read_bytes()
        result = self.probe_run("ensure-avd", self.output / "absent-sdk", home)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(updated, config.read_bytes())

    def test_avd_keyboard_missing_and_duplicate_entries(self):
        home = self.output / "keyboard-avd-home"
        home.mkdir()
        avd = home / "WearTAK_Demo.avd"
        avd.mkdir()
        (home / "WearTAK_Demo.ini").write_text(f"path={avd}\n", encoding="ascii")
        config = avd / "config.ini"
        config.write_bytes(b"\xef\xbb\xbfhw.lcd.width=454\r\n")
        result = self.probe_run("ensure-avd", self.output / "absent-sdk", home)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(config.read_bytes(), b"\xef\xbb\xbfhw.lcd.width=454\r\nhw.keyboard = yes\r\n")
        config.write_bytes(b"hw.keyboard=no\nhw.keyboard=yes\n")
        result = self.probe_run("ensure-avd", self.output / "absent-sdk", home)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("duplicate keyboard settings", result.stderr)
        self.assertEqual(config.read_bytes(), b"hw.keyboard=no\nhw.keyboard=yes\n")

    def test_only_exact_online_simulator_transports_are_selected(self):
        fixture = self.output / "demo-transport-list.txt"
        fixture.write_text(
            "List of devices attached\n"
            "emulator-5680 device product:wear transport_id:1\n"
            "127.0.0.1:5681 device product:wear transport_id:2\n"
            "emulator-56800 device transport_id:3\n"
            "127.0.0.1:56810 device transport_id:4\n"
            "emulator-5682 device transport_id:5\n"
            "emulator-5680 offline transport_id:6\n",
            encoding="ascii",
        )
        result = self.probe_run("demo-transports", fixture, 5680)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.splitlines(), ["1", "2"])

    def test_dns_mapping_is_loopback_only_and_preserves_other_queries(self):
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as available:
            available.bind(("127.0.0.2", 0))
            port = available.getsockname()[1]
        process = subprocess.Popen(
            [str(self.probe), str(self.launcher), "dns-fixture", str(port)],
            stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
            text=True, creationflags=subprocess.CREATE_NO_WINDOW,
        )
        try:
            self.assertEqual(process.stdout.readline().strip(), "ready")
            def query(name, kind):
                labels = b"".join(bytes([len(label)]) + label for label in name.split(b"."))
                return b"\x12\x34\x01\x00\x00\x01\x00\x00\x00\x00\x00\x00" + labels + b"\x00" + struct.pack("!HH", kind, 1)
            with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as udp:
                udp.settimeout(3)
                udp.sendto(query(b"DEVICE-lab.local", 1), ("127.0.0.2", port))
                answer = udp.recv(512)
                self.assertEqual(answer[:2], b"\x12\x34")
                self.assertEqual(answer[6:8], b"\x00\x01")
                self.assertEqual(answer[-4:], bytes([10, 0, 2, 2]))
                udp.sendto(query(b"device-lab.local", 28), ("127.0.0.2", port))
                answer = udp.recv(512)
                self.assertEqual(answer[6:8], b"\x00\x00")
                udp.sendto(query(b"example.invalid", 1), ("127.0.0.2", port))
                answer = udp.recv(512)
                self.assertEqual(answer[3] & 15, 2)
            with socket.create_connection(("127.0.0.2", port), timeout=3) as tcp:
                request = query(b"device-lab.local", 1)
                tcp.sendall(struct.pack("!H", len(request)) + request)
                size = struct.unpack("!H", tcp.recv(2))[0]
                chunks = b""
                while len(chunks) < size:
                    chunks += tcp.recv(size - len(chunks))
                self.assertEqual(chunks[-4:], bytes([10, 0, 2, 2]))
        finally:
            process.communicate("\n", timeout=10)

    def test_dns_selects_available_loopback_when_default_port_is_occupied(self):
        for kind in (socket.SOCK_DGRAM, socket.SOCK_STREAM):
            with self.subTest(kind=kind), socket.socket(socket.AF_INET, kind) as occupied:
                occupied.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
                occupied.bind(("127.0.0.2", 0))
                port = occupied.getsockname()[1]
                if kind == socket.SOCK_STREAM:
                    occupied.listen(1)
                process = subprocess.Popen(
                    [str(self.probe), str(self.launcher), "dns-fallback-fixture", str(port)],
                    stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                    text=True, creationflags=subprocess.CREATE_NO_WINDOW,
                )
                try:
                    address = process.stdout.readline().strip()
                    self.assertTrue(address.startswith("127.0.0."), address)
                    self.assertNotEqual(address, "127.0.0.2")
                    query = b"\x12\x34\x01\x00\x00\x01\x00\x00\x00\x00\x00\x00\x0adevice-lab\x05local\x00\x00\x01\x00\x01"
                    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as client:
                        client.settimeout(3)
                        client.sendto(query, (address, port))
                        self.assertEqual(client.recv(512)[-4:], bytes([10, 0, 2, 2]))
                    result = self.probe_run("emulator-arguments", 5680, "false", address)
                    self.assertEqual(result.returncode, 0, result.stderr)
                    self.assertEqual(result.stdout.split()[-2:], ["-dns-server", address])
                finally:
                    process.communicate("\n", timeout=10)

    def test_dns_forwards_other_names_to_configured_upstream(self):
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as upstream:
            upstream.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
            upstream.bind(("127.0.0.30", 53))
            upstream.settimeout(4)
            with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as available:
                available.bind(("127.0.0.2", 0))
                port = available.getsockname()[1]
            process = subprocess.Popen(
                [str(self.probe), str(self.launcher), "dns-fixture", str(port), "127.0.0.30"],
                stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                text=True, creationflags=subprocess.CREATE_NO_WINDOW,
            )
            try:
                self.assertEqual(process.stdout.readline().strip(), "ready")
                query = b"\x56\x78\x01\x00\x00\x01\x00\x00\x00\x00\x00\x00\x07example\x04test\x00\x00\x01\x00\x01"
                response = query[:2] + b"\x81\x80" + query[4:]
                received = []
                def serve():
                    packet, peer = upstream.recvfrom(1024)
                    received.append(packet)
                    upstream.sendto(response, peer)
                thread = threading.Thread(target=serve)
                thread.start()
                with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as client:
                    client.settimeout(3)
                    client.sendto(query, ("127.0.0.2", port))
                    self.assertEqual(client.recv(1024), response)
                thread.join(4)
                self.assertFalse(thread.is_alive())
                self.assertEqual(received, [query])
            finally:
                process.communicate("\n", timeout=10)

    def test_reads_windows_dns_configuration(self):
        result = self.probe_run("dns-upstream-count")
        self.assertEqual(result.returncode, 0, result.stderr)
        int(result.stdout.strip())

    def test_dns_uses_changed_upstream_without_restart(self):
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as first, \
             socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as second:
            for server, address in ((first, "127.0.0.30"), (second, "127.0.0.31")):
                server.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
                server.bind((address, 53))
                server.settimeout(4)
            with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as available:
                available.bind(("127.0.0.2", 0))
                port = available.getsockname()[1]
            process = subprocess.Popen(
                [str(self.probe), str(self.launcher), "dns-changing-fixture", str(port), "127.0.0.30"],
                stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                text=True, creationflags=subprocess.CREATE_NO_WINDOW,
            )
            try:
                self.assertEqual(process.stdout.readline().strip(), "ready")
                query = b"\x56\x78\x01\x00\x00\x01\x00\x00\x00\x00\x00\x00\x07example\x04test\x00\x00\x01\x00\x01"
                response = query[:2] + b"\x81\x80" + query[4:]
                with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as client:
                    client.settimeout(4)
                    for index, upstream in enumerate((first, second)):
                        if index:
                            process.stdin.write("127.0.0.31\n")
                            process.stdin.flush()
                            self.assertEqual(process.stdout.readline().strip(), "ready")
                        client.sendto(query, ("127.0.0.2", port))
                        packet, peer = upstream.recvfrom(1024)
                        self.assertEqual(packet, query)
                        upstream.sendto(response, peer)
                        self.assertEqual(client.recv(1024), response)
            finally:
                process.communicate("\n", timeout=10)

    def test_local_dns_is_disabled_without_machine_opt_in(self):
        self.assertEqual(self.probe_run("dns-disabled").stdout.strip(), "(disabled)")
        self.assertEqual(self.probe_run("dns-alias", "device-lab.local").stdout.strip(), "device-lab.local")
        for invalid in ("example.com", "-host.local", "host.local\nextra.local", "a" * 64 + ".local"):
            self.assertNotEqual(self.probe_run("dns-alias", invalid).returncode, 0)
        self.assertNotEqual(self.probe_run("dns-invalid-protected").returncode, 0)
        registry = self.probe_run("dns-registry-fixture")
        self.assertEqual(registry.returncode, 0, registry.stderr)
        self.assertEqual(registry.stdout.strip(), "ok")

    def test_dns_forwards_tcp_queries(self):
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as upstream:
            upstream.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
            upstream.bind(("127.0.0.30", 53))
            upstream.listen(1)
            upstream.settimeout(4)
            with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as available:
                available.bind(("127.0.0.2", 0))
                port = available.getsockname()[1]
            process = subprocess.Popen(
                [str(self.probe), str(self.launcher), "dns-fixture", str(port), "127.0.0.30"],
                stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                text=True, creationflags=subprocess.CREATE_NO_WINDOW,
            )
            try:
                self.assertEqual(process.stdout.readline().strip(), "ready")
                query = b"\x56\x78\x01\x00\x00\x01\x00\x00\x00\x00\x00\x00\x07example\x04test\x00\x00\x01\x00\x01"
                response = query[:2] + b"\x81\x80" + query[4:]
                received = []
                def serve():
                    with upstream.accept()[0] as connection:
                        prefix = connection.recv(2)
                        size = struct.unpack("!H", prefix)[0]
                        packet = b""
                        while len(packet) < size:
                            packet += connection.recv(size - len(packet))
                        received.append(packet)
                        connection.sendall(struct.pack("!H", len(response)) + response)
                thread = threading.Thread(target=serve)
                thread.start()
                with socket.create_connection(("127.0.0.2", port), timeout=3) as client:
                    client.sendall(struct.pack("!H", len(query)) + query)
                    size = struct.unpack("!H", client.recv(2))[0]
                    packet = b""
                    while len(packet) < size:
                        packet += client.recv(size - len(packet))
                    self.assertEqual(packet, response)
                thread.join(4)
                self.assertFalse(thread.is_alive())
                self.assertEqual(received, [query])
            finally:
                process.communicate("\n", timeout=10)

    def test_package_abi_and_signer_checks(self):
        sdk = self.output / "mock-sdk"
        tools = sdk / "build-tools" / "35.0.0"
        tools.mkdir(parents=True, exist_ok=True)
        result = subprocess.run(
            [str(COMPILER), "/nologo", "/target:exe", "/out:" + str(tools / "aapt.exe"),
             str(ROOT / "tests" / "FakeAapt.cs")],
            capture_output=True, text=True, timeout=30, creationflags=subprocess.CREATE_NO_WINDOW,
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        apk = self.output / "mock.apk"
        apk.write_bytes(b"fixture")
        badging = self.output / "badging.txt"
        signer = tools / "apksigner.bat"
        good_signer = "a3ed63aa088d53fcd0b5e3f2dabeda4cf06775bbaa0b5d29e4d4a286a16d4830"
        template = "package: name='{}' versionCode='1'\nnative-code: '{}'\nlaunchable-activity: name='com.example.Main'\n"
        old = os.environ.get("WEARTAK_TEST_BADGING")
        os.environ["WEARTAK_TEST_BADGING"] = str(badging)
        try:
            for package, abi, digest, valid in [
                ("com.weartak.wearos.dev", "x86_64", good_signer, True),
                ("wrong.package", "x86_64", good_signer, False),
                ("com.weartak.wearos.dev", "armeabi-v7a", good_signer, False),
                ("com.weartak.wearos.dev", "x86_64", "0" * 64, False),
            ]:
                with self.subTest(package=package, abi=abi, valid=valid, digest=digest):
                    badging.write_text(template.format(package, abi), encoding="ascii")
                    signer.write_text("@echo off\necho Signer #1 certificate SHA-256 digest: " + digest + "\n", encoding="ascii")
                    result = self.probe_run("inspect-apk", sdk, apk)
                    self.assertEqual(result.returncode == 0, valid, result.stderr)
        finally:
            if old is None:
                os.environ.pop("WEARTAK_TEST_BADGING", None)
            else:
                os.environ["WEARTAK_TEST_BADGING"] = old

    def test_unavailable_network_fails_explicitly(self):
        import socket
        sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
        sock.close()
        result = self.probe_run("offline", "https://127.0.0.1:" + str(port) + "/")
        self.assertNotEqual(result.returncode, 0)
        self.assertTrue(result.stderr.strip())
        self.assertEqual(self.probe_run("transient", "ConnectFailure").stdout.strip(), "True")
        self.assertEqual(self.probe_run("transient", "TrustFailure").stdout.strip(), "False")
        self.assertEqual(self.probe_run("transient", "ProtocolError").stdout.strip(), "False")

    def test_offline_cache_revalidates_compatible_signed_apk(self):
        sdk = self.output / "cached-sdk"
        tools = sdk / "build-tools" / "35.0.0"
        tools.mkdir(parents=True, exist_ok=True)
        compile_result = subprocess.run(
            [str(COMPILER), "/nologo", "/target:exe", "/out:" + str(tools / "aapt.exe"),
             str(ROOT / "tests" / "FakeAapt.cs")],
            capture_output=True, text=True, timeout=30, creationflags=subprocess.CREATE_NO_WINDOW,
        )
        self.assertEqual(compile_result.returncode, 0, compile_result.stderr)
        signer = tools / "apksigner.bat"
        good_signer = "a3ed63aa088d53fcd0b5e3f2dabeda4cf06775bbaa0b5d29e4d4a286a16d4830"
        signer.write_text("@echo off\necho Signer #1 certificate SHA-256 digest: " + good_signer + "\n", encoding="ascii")
        badging = self.output / "cached-badging.txt"
        badging.write_text(
            "package: name='com.weartak.wearos.dev' versionCode='615'\n"
            "native-code: 'x86_64'\nlaunchable-activity: name='com.example.Main'\n", encoding="ascii")
        cache = self.output / "WearTAK-Dev-x86_64.apk"
        cache.write_bytes(b"fixture-cache")
        old = os.environ.get("WEARTAK_TEST_BADGING")
        os.environ["WEARTAK_TEST_BADGING"] = str(badging)
        try:
            result = self.probe_run("cache", sdk, cache, "ConnectFailure")
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertIn("Network unavailable", result.stdout)
            self.assertTrue(result.stdout.rstrip().endswith(str(cache)))
            signer.write_text("@echo off\necho Signer #1 certificate SHA-256 digest: " + "0" * 64 + "\n", encoding="ascii")
            result = self.probe_run("cache", sdk, cache, "ConnectFailure")
            self.assertNotEqual(result.returncode, 0)
            self.assertIn("APK signer does not match", result.stderr)
        finally:
            if old is None:
                os.environ.pop("WEARTAK_TEST_BADGING", None)
            else:
                os.environ["WEARTAK_TEST_BADGING"] = old

    def test_signed_launcher_update_manifest_and_rollback_policy(self):
        build = "20990101T000000000Z-deadbeef"
        filename = "WEARTAK-SIM-DEV-" + build + "-windows-x86_64.exe"
        digest = "a" * 64
        signed = self.probe_run("sign-test", build, filename, digest)
        self.assertEqual(signed.returncode, 0, signed.stderr)
        signer = json.loads(signed.stdout)
        manifest = {"build_id": build, "file": filename, "sha256": digest, "signature": signer["signature"]}
        manifest_path = self.output / "update-manifest.json"
        manifest_path.write_text(json.dumps(manifest), encoding="utf-8")
        assets = [
            {"name": filename, "digest": "sha256:" + digest, "state": "uploaded",
             "browser_download_url": "https://github.com/aegorsuch/weartak-wearos/releases/download/WearTAK-Dev/" + filename},
        ]
        assets_path = self.output / "update-assets.json"
        assets_path.write_text(json.dumps(assets), encoding="utf-8")
        result = self.probe_run("select-update", assets_path, manifest_path, build, "20981231T235959999Z-00000000", signer["publicKey"])
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), filename)
        result = self.probe_run("select-update", assets_path, manifest_path, "20990101T000000000Z-deadbeef",
                                "21000101T000000000Z-00000000", signer["publicKey"])
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "none")
        result = self.probe_run("select-update", assets_path, manifest_path, "../malformed",
                                "20981231T235959999Z-00000000", signer["publicKey"])
        self.assertNotEqual(result.returncode, 0)
        manifest["signature"] = "AAAA"
        manifest_path.write_text(json.dumps(manifest), encoding="utf-8")
        result = self.probe_run("select-update", assets_path, manifest_path, build,
                                "20981231T235959999Z-00000000", signer["publicKey"])
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("signature is invalid", result.stderr)

    def test_key_publication_never_replaces_existing_files(self):
        source = self.output / "generated-key"
        source.write_text("new-private", encoding="ascii")
        Path(str(source) + ".pub").write_text("new-public", encoding="ascii")
        target = self.output / "target-key"
        target.write_text("existing-private", encoding="ascii")
        self.assertNotEqual(self.probe_run("publish-key", source, target).returncode, 0)
        self.assertEqual(target.read_text(), "existing-private")
        target.unlink()
        public = Path(str(target) + ".pub")
        public.write_text("existing-public", encoding="ascii")
        self.assertNotEqual(self.probe_run("publish-key", source, target).returncode, 0)
        self.assertEqual(public.read_text(), "existing-public")
        self.assertFalse(target.exists())
        public.unlink()
        self.assertEqual(self.probe_run("publish-key", source, target).returncode, 0)
        self.assertEqual(target.read_text(), "new-private")
        self.assertEqual(public.read_text(), "new-public")

    def test_tcp_listener_owners(self):
        result = self.probe_run("ports")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("Verified 127.0.0.1", result.stdout)

    def test_headless_mode_is_explicit_and_preserves_normal_demo_window(self):
        expected = [
            "-avd", "WearTAK_Demo", "-port", "5680", "-no-snapshot-load", "-dns-server", "127.0.0.2",
        ]
        for headless in (False, True):
            with self.subTest(headless=headless):
                result = self.probe_run("emulator-arguments", 5680, str(headless).lower())
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertEqual(result.stdout.split(), expected + (["-no-window"] if headless else []))
        result = self.probe_run("emulator-arguments", 5680, "false", "none")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.split(), expected[:-2])

    def test_launcher_confirmations_accept_case_insensitive_yes_no(self):
        for prompt in ("confirm-sdk", "confirm-adb"):
            for answer, approved in (("y", True), (" Y ", True), ("yes", True),
                                     (" YES ", True), ("n", False), (" N ", False),
                                     ("no", False), (" NO ", False)):
                with self.subTest(prompt=prompt, answer=answer):
                    result = subprocess.run(
                        [str(self.probe), str(self.launcher), prompt],
                        input=answer + "\n", capture_output=True, text=True, timeout=30,
                        creationflags=subprocess.CREATE_NO_WINDOW,
                    )
                    self.assertEqual(result.returncode == 0, approved, result.stderr)
                    self.assertIn(" [y/n]: ", result.stdout)
                    self.assertEqual("approved\n" in result.stdout, approved)
            for answer, approved in (("invalid\nY\n", True), ("invalid\nN\n", False),
                                     ("invalid\n", False), ("", False)):
                with self.subTest(prompt=prompt, answer=answer):
                    result = subprocess.run(
                        [str(self.probe), str(self.launcher), prompt],
                        input=answer, capture_output=True, text=True, timeout=30,
                        creationflags=subprocess.CREATE_NO_WINDOW,
                    )
                    self.assertEqual(result.returncode == 0, approved, result.stderr)
                    self.assertEqual("approved\n" in result.stdout, approved)
                    if answer.startswith("invalid"):
                        self.assertIn("Please enter y or n.", result.stdout)
                        self.assertEqual(result.stdout.count(" [y/n]: "), 2)

    def test_one_sdk_approval_covers_multiple_license_prompts(self):
        sdk = self.output / "fake-sdk"
        sdk.mkdir()
        java = self.output / "fake-java"
        (java / "bin").mkdir(parents=True)
        (java / "bin" / "java.exe").write_bytes(b"fixture")
        installed = self.output / "fake-sdk-installed"
        sdk_manager = self.output / "fake-sdkmanager.cmd"
        sdk_manager.write_text(
            '@echo off\n'
            'if "%~2"=="--licenses" (\n'
            f'  "{self.child}" licenses\n'
            ') else (\n'
            f'  echo installed > "{installed}"\n'
            ')\n',
            encoding="ascii",
        )
        command = [str(self.probe), str(self.launcher), "sdk-setup",
                   str(sdk), str(java), str(sdk_manager)]
        for answer in ("n\n", " N \n", "", "invalid\n"):
            with self.subTest(answer=answer):
                result = subprocess.run(
                    command, input=answer, capture_output=True, text=True, timeout=30,
                    creationflags=subprocess.CREATE_NO_WINDOW,
                )
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("no SDK tools downloaded or licenses accepted", result.stderr)
                self.assertNotIn("License (y/N)", result.stdout)
                self.assertFalse(installed.exists())
        for answer in ("y\n", " Y \n"):
            with self.subTest(answer=answer):
                result = subprocess.run(
                    command, input=answer, capture_output=True, text=True, timeout=30,
                    creationflags=subprocess.CREATE_NO_WINDOW,
                )
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertEqual(result.stdout.count(" [y/n]: "), 1)
                self.assertIn("all Android SDK tool and package licenses", result.stdout)
                self.assertEqual(result.stdout.count("response=y"), 3)
                self.assertTrue(installed.exists())
                installed.unlink()

        missing_manager = self.output / "missing-sdkmanager.cmd"
        incomplete_java = self.output / "incomplete-java"
        incomplete_java.mkdir()
        for answer in ("n\n", ""):
            with self.subTest(missing_manager=True, answer=answer):
                result = subprocess.run(
                    [str(self.probe), str(self.launcher), "sdk-setup",
                     str(sdk), str(incomplete_java), str(missing_manager)],
                    input=answer, capture_output=True, text=True, timeout=30,
                    creationflags=subprocess.CREATE_NO_WINDOW,
                )
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("no SDK tools downloaded or licenses accepted", result.stderr)
                self.assertFalse(missing_manager.exists())
                self.assertFalse(installed.exists())

        sdk_manager.write_text(
            '@echo off\n'
            'if "%~2"=="--licenses" (exit /b 17)\n'
            f'echo installed > "{installed}"\n',
            encoding="ascii",
        )
        result = subprocess.run(
            command, input="y\n", capture_output=True, text=True, timeout=30,
            creationflags=subprocess.CREATE_NO_WINDOW,
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("SDK license review failed", result.stderr)
        self.assertFalse(installed.exists())

        for path in (Path("platform-tools") / "adb.exe", Path("emulator") / "emulator.exe",
                     Path("build-tools") / "35.0.0" / "aapt.exe",
                     Path("build-tools") / "35.0.0" / "apksigner.bat",
                     Path("system-images") / "android-35-ext15" / "android-wear" / "x86_64" / "system.img"):
            required = sdk / path
            required.parent.mkdir(parents=True, exist_ok=True)
            required.write_bytes(b"fixture")
        result = subprocess.run(
            command, input="", capture_output=True, text=True, timeout=30,
            creationflags=subprocess.CREATE_NO_WINDOW,
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertNotIn(" [y/n]: ", result.stdout)
        self.assertFalse(installed.exists())

    def test_child_processes_do_not_open_windows_and_keep_prompt_io(self):
        result = self.probe_run("child", self.child)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("console-window=False", result.stdout)
        batch = self.output / "interactive test.cmd"
        batch.write_text('@echo off\n"%~1" %~2\n', encoding="ascii")
        for marker in ("interactive", "no-default", "bracket"):
            for answer, normalized in (("y", "y"), (" Y ", "y"), ("yes", "y"),
                                       ("n", "n"), (" N ", "n"), ("NO", "n"),
                                       ("invalid\nY", "y"), ("invalid\nN", "n")):
                with self.subTest(marker=marker, answer=answer):
                    result = subprocess.run(
                        [str(self.probe), str(self.launcher), "interactive", str(batch), str(self.child), marker],
                        input=answer + "\n", capture_output=True, text=True, timeout=30,
                        creationflags=subprocess.CREATE_NO_WINDOW,
                    )
                    self.assertEqual(result.returncode, 0, result.stderr)
                    self.assertIn("console-window=False", result.stdout)
                    self.assertIn(" [y/n]: ", result.stdout)
                    self.assertIn("response=" + normalized, result.stdout)
                    if "\n" in answer:
                        self.assertIn("Please enter y or n.", result.stdout)
            for answer in ("", "invalid\n"):
                with self.subTest(marker=marker, answer=answer):
                    result = subprocess.run(
                        [str(self.probe), str(self.launcher), "interactive", str(batch), str(self.child), marker],
                        input=answer, capture_output=True, text=True, timeout=30,
                        creationflags=subprocess.CREATE_NO_WINDOW,
                    )
                    self.assertNotEqual(result.returncode, 0)
                    self.assertIn("Interactive SDK input ended", result.stderr)

    def test_invalid_output_and_missing_compiler_fail_without_writes(self):
        result = self.run_builder(".")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("existing absolute directory", result.stderr)
        with tempfile.TemporaryDirectory(prefix="weartak no compiler ") as directory:
            env = os.environ.copy()
            env["WINDIR"] = str(Path(directory) / "missing-windows")
            result = self.run_builder(directory, env)
            self.assertNotEqual(result.returncode, 0)
            self.assertIn("C# compiler not found", result.stderr)
            self.assertEqual(list(Path(directory).iterdir()), [])


if __name__ == "__main__":
    unittest.main()
