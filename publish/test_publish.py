import struct
import tempfile
import unittest
import zipfile
from pathlib import Path

import publish

TOML = """
id = "com.aiyu.tasker"
name = "Tasker"
tagline = "Project manager"
category = "productivity"
[files]
android = ["Tasker-*.apk"]
"""

BADGING = """package: name='com.aiyu.tasker' versionCode='6' versionName='0.0.1-alpha.6' platformBuildVersionName='17'
minSdkVersion:'26'
targetSdkVersion:'36'
native-code: 'arm64-v8a' 'armeabi-v7a' 'x86_64'
"""


def asset(name):
    return {"name": name, "browser_download_url": f"https://github.com/x/y/releases/download/v1/{name}"}


class Folder(unittest.TestCase):
    def folder(self, toml=TOML, names=("description.md", "icon.png")):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        root = Path(temp.name)
        (root / "store.toml").write_text(toml)
        for name in names:
            (root / name).write_text("text")
        return root

    def test_reads_a_complete_folder(self):
        root = self.folder()
        for name in ("desktop/02.png", "desktop/01.png", "android/01.png", "desktop/notes.txt"):
            path = root / "screenshots" / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text("x")
        info, description, _, shots = publish.read_folder(root)
        self.assertEqual((info["name"], description), ("Tasker", "text"))
        self.assertEqual([f"{s.parent.name}/{s.name}" for s in shots], ["android/01.png", "desktop/01.png", "desktop/02.png"])

    def test_a_web_app_needs_no_files(self):
        info, *_ = publish.read_folder(self.folder(TOML.split("[files]")[0] + 'web = "https://tasker.test/"'))
        self.assertEqual((info["web"], info["files"]), ("https://tasker.test/", {}))

    def test_says_what_is_missing(self):
        cases = [
            (self.folder(names=("description.md",)), "icon.png is missing"),
            (self.folder(TOML.replace('tagline = "Project manager"', "")), "needs tagline"),
            (self.folder(TOML.replace("android", "ios")), r"\[files\]"),
            (self.folder(TOML.split("[files]")[0]), r"\[files\]"),
            (self.folder(TOML.replace("category", "categroy")), "needs category"),
            (self.folder("id = "), "store.toml"),
            (Path("/nowhere"), "store.toml is missing"),
        ]
        for root, message in cases:
            with self.subTest(message), self.assertRaisesRegex(publish.Problem, message):
                publish.read_folder(root)


class Check(Folder):
    def test_finds_what_the_store_refuses(self):
        def icon(root, width, height):
            (root / "icon.png").write_bytes(b"\x89PNG\r\n\x1a\n" + bytes(8) + struct.pack(">II", width, height))
            return root

        self.assertEqual(publish.check(icon(self.folder(), 512, 512))[0], [])
        toml = TOML.replace('"productivity"', '"Smart Home"').replace('[files]', 'video = "https://youtu.be/x"\nwebsite = "http://x.test"\n[files]')
        wrong = " ".join(publish.check(icon(self.folder(toml), 512, 300))[0])
        for part in ("category", "video", "website", "square"):
            self.assertIn(part, wrong)

    def test_notes_of_one_version(self):
        root = self.folder()
        self.assertEqual(publish.written_notes(root, "1.0.0"), "")
        (root / "changelog.md").write_text("# Changelog\n\n## [1.1.0] - 2026-12-01\n\n- New\n\n## 5 things\n\n## v1.0.0\n\n## Fixed\n\nOld\n")
        self.assertEqual(publish.written_notes(root, "1.1.0"), "- New\n\n## 5 things")
        self.assertEqual(publish.written_notes(root, "1.0.0"), "## Fixed\n\nOld")
        self.assertEqual(publish.written_notes(root, "1.2.0"), "")


class Files(unittest.TestCase):
    def test_takes_only_what_the_patterns_name(self):
        assets = [asset(n) for n in ("Rewire-1.1.4.apk", "Rewire-Lite-1.1.4.apk", "Rewire-Play-1.1.4.aab")]
        picked = publish.pick_assets({"android": ["Rewire-[0-9]*.apk"]}, assets)
        self.assertEqual([(p, k, a["name"]) for p, k, a in picked], [("android", "apk", "Rewire-1.1.4.apk")])

    def test_refuses_files_that_cannot_be_installed(self):
        with self.assertRaisesRegex(publish.Problem, "cannot be installed on android"):
            publish.pick_assets({"android": ["*.aab"]}, [asset("App.aab")])
        with self.assertRaisesRegex(publish.Problem, "no file"):
            publish.pick_assets({"linux": ["*.AppImage"]}, [asset("App.exe")])

    def test_processor_of_desktop_files(self):
        self.assertEqual(publish.desktop_arch("Unpack_0.0.1_arm64.deb"), "aarch64")
        self.assertEqual(publish.desktop_arch("Tasker-1.0.AppImage"), "x86_64")


class Extension(unittest.TestCase):
    def zip(self, name, text):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        path = Path(temp.name, "app.zip")
        with zipfile.ZipFile(path, "w") as archive:
            archive.writestr(name, text)
        return path

    def test_needs_a_manifest_that_chrome_loads(self):
        good = '{"manifest_version": 3, "version": "1.2.0"}'
        publish.check_extension(self.zip("manifest.json", good), "1.2.0")
        publish.check_extension(self.zip("manifest.json", good), "1.2.0-beta.1")
        cases = [("app/manifest.json", good, "at the top"), ("manifest.json", "{", "at the top"),
                 ("manifest.json", good.replace("3", "2", 1), "manifest_version 3"), ("manifest.json", good.replace("1.2.0", "1.1.0"), "says version 1.1.0")]
        for name, text, message in cases:
            with self.subTest(message), self.assertRaisesRegex(publish.Problem, message):
                publish.check_extension(self.zip(name, text), "1.2.0")


class History(unittest.TestCase):
    def test_keeps_published_versions(self):
        def release(tag, draft=False):
            return {"tag_name": tag, "draft": draft, "body": None, "published_at": "2026-12-01T10:00:00Z"}

        tags = ["v1.0.0", "1.1.0-beta.1", "nightly", "v1.2", "v1.0.01", "v1.0.0-01"]
        found = publish.history([*map(release, tags), release("v3.0.0", draft=True)])
        self.assertEqual([f["version"] for f in found], ["1.0.0", "1.1.0-beta.1"])


class Apk(unittest.TestCase):
    def test_badging(self):
        facts = publish.parse_badging(BADGING)
        self.assertEqual(facts, {"package": "com.aiyu.tasker", "version_code": 6, "min_sdk": 26, "arch": "universal"})
        self.assertEqual(publish.parse_badging(BADGING.replace(" 'armeabi-v7a' 'x86_64'", ""))["arch"], "arm64-v8a")
        self.assertEqual(publish.parse_badging(BADGING.split("native")[0])["arch"], "universal")

    def test_certificate(self):
        line = "Signer #1 certificate SHA-256 digest: "
        self.assertEqual(publish.parse_certificate(f"{line}{'a' * 64}\n{line}{'b' * 64}\n"), "b" * 64)
        with self.assertRaisesRegex(publish.Problem, "not signed"):
            publish.parse_certificate("DOES NOT VERIFY")


if __name__ == "__main__":
    unittest.main()
