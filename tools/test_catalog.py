#!/usr/bin/env python3
"""Tests for tools/catalog.py rules: allowlist, distribution types, certificate continuity.

Run: python3 -I tools/test_catalog.py
"""
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import catalog  # noqa: E402

H = "e" * 64
REPOS = {"mohamedlalah/secretotvlauncher": {"repo": "mohamedlalah/SecretoTVLauncher", "package": "com.secreto.tvlauncher"},
         "videolan/vlc-android": {"repo": "videolan/vlc-android", "hosts": ["https://get.videolan.org/vlc-android/"]}}
PLAY = {"com.secreto.tvshortcuts"}


def apk_app(**kw):
    a = {"id": "secreto-tv-launcher", "repo": "mohamedlalah/SecretoTVLauncher", "distribution": "GITHUB_APK", "name": "L",
         "room": "Launchers", "collection": "official", "note": "n", "maker": "SecretoTools", "version": "v1.3.3",
         "date": "2026-11-19", "package": "com.secreto.tvlauncher", "versionCode": 11, "certSha256": "0" * 64,
         "apks": [{"name": "l.apk", "abi": "universal", "size": 1, "sha256": H,
                   "url": "https://github.com/mohamedlalah/SecretoTVLauncher/releases/download/v1.3.3/l.apk"}]}
    a.update(kw)
    return a


def play_app(**kw):
    a = {"id": "secreto-tv-shortcuts", "repo": "play:com.secreto.tvshortcuts", "distribution": "GOOGLE_PLAY",
         "name": "S", "room": "Tools", "collection": "official", "note": "n", "maker": "SecretoTools",
         "package": "com.secreto.tvshortcuts", "apks": []}
    a.update(kw)
    return a


class Rules(unittest.TestCase):
    def test_valid_entries(self):
        self.assertEqual([], catalog.problems(apk_app()))
        self.assertEqual([], catalog.problems(play_app()))

    def test_iptv_apps_refused(self):
        for note in ("IPTV player", "Open your M3U8 playlist", "Live TV channels", "Real-Debrid and Stremio addons"):
            self.assertTrue(any("IPTV" in p for p in catalog.problems(apk_app(note=note))), note)
        self.assertTrue(any("IPTV" in p for p in catalog.problems(play_app(ar={"note": "مشغل IPTV"}))))
        for note in ("Full media center for your local and network media.", "Stream PC games to your TV with a gamepad."):
            self.assertEqual([], catalog.problems(apk_app(note=note)), note)

    def test_unknown_distribution(self):
        self.assertTrue(any("unknown distribution" in p for p in catalog.problems(apk_app(distribution="DIRECT"))))

    def test_play_entries_carry_no_apk(self):
        self.assertTrue(catalog.problems(play_app(apks=apk_app()["apks"])))
        self.assertTrue(catalog.problems(play_app(certSha256="0" * 64)))
        self.assertTrue(catalog.problems(play_app(package="com.x&id=evil")))

    def test_apk_entries_need_integrity_fields(self):
        self.assertTrue(catalog.problems(apk_app(certSha256=None)))
        self.assertTrue(catalog.problems(apk_app(apks=[])))
        bad = apk_app()
        bad["apks"][0]["url"] = "http://github.com/x.apk"
        self.assertTrue(catalog.problems(bad))


class Allowlist(unittest.TestCase):
    def test_allowlisted_repo_and_release_url(self):
        self.assertEqual([], catalog.allowlist_problems(apk_app(), REPOS, PLAY))

    def test_unknown_repo_refused(self):
        self.assertTrue(catalog.allowlist_problems(apk_app(repo="someone/fork"), REPOS, PLAY))

    def test_url_outside_official_release_refused(self):
        for url in ("https://github.com/someone/SecretoTVLauncher/releases/download/v1/l.apk",
                    "https://evil.example/l.apk",
                    "https://github.com/mohamedlalah/SecretoTVLauncher/raw/main/l.apk"):
            a = apk_app()
            a["apks"][0]["url"] = url
            self.assertTrue(catalog.allowlist_problems(a, REPOS, PLAY), url)

    def test_official_vendor_host(self):
        a = apk_app(id="vlc", repo="videolan/vlc-android", package="org.videolan.vlc")
        a["apks"][0]["url"] = "https://get.videolan.org/vlc-android/3.6.5/VLC-Android-3.6.5-armeabi-v7a.apk"
        self.assertEqual([], catalog.allowlist_problems(a, REPOS, PLAY))

    def test_package_pinned(self):
        self.assertTrue(catalog.allowlist_problems(apk_app(package="com.evil.launcher"), REPOS, PLAY))

    def test_play_package_must_be_allowlisted(self):
        self.assertEqual([], catalog.allowlist_problems(play_app(), REPOS, PLAY))
        self.assertTrue(catalog.allowlist_problems(play_app(package="com.other.app"), REPOS, PLAY))


class Continuity(unittest.TestCase):
    def test_same_cert_ok(self):
        catalog.continuity(apk_app(versionCode=12), {"secreto-tv-launcher": apk_app()}, set())

    def test_cert_change_refused(self):
        with self.assertRaises(SystemExit):
            catalog.continuity(apk_app(certSha256="1" * 64), {"secreto-tv-launcher": apk_app()}, set())

    def test_cert_change_allowed_explicitly(self):
        catalog.continuity(apk_app(certSha256="1" * 64), {"secreto-tv-launcher": apk_app()}, {"secreto-tv-launcher"})

    def test_package_change_and_downgrade_refused(self):
        with self.assertRaises(SystemExit):
            catalog.continuity(apk_app(package="com.other"), {"secreto-tv-launcher": apk_app()}, set())
        with self.assertRaises(SystemExit):
            catalog.continuity(apk_app(versionCode=10), {"secreto-tv-launcher": apk_app()}, set())


if __name__ == "__main__":
    unittest.main(verbosity=1)
