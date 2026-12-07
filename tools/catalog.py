#!/usr/bin/env python3
"""Secreto TV Store catalog tool.

Builds, validates and signs the catalog that the app trusts. Everything the app checks
before installing (sha256, size, package, versionCode, signing certificate, minSdk, ABIs)
is read from the real APK files here, never typed by hand.

Owner workflow (see docs/CATALOG.md):
  check     SOURCE                               list allowlisted GitHub apps with a newer stable release
  propose   SOURCE OWNER/REPO [TAG]              print a draft entry for a release of an allowlisted repo
  bump      SOURCE ID TAG                        point an entry at a newer release of the same repo
  fetch     SOURCE APK_DIR                       download every APK listed in source.json (https only)
  build     SOURCE APK_DIR OUT [--days N] [--previous OLD_CATALOG] [--allow-cert-change ID]...
                                                 source.json + local APKs -> catalog.json (unsigned);
                                                 with --previous: refuse package or certificate changes
                                                 and versionCode downgrades
  validate  CATALOG                              apply the same rules the app applies (CatalogRules)
  sign      CATALOG KEY.pem KEY_ID               write CATALOG.sig ("<keyId> <hex DER ECDSA P-256 signature>")
  verify    CATALOG TRUSTED_KEYS                 check CATALOG.sig against "id=hexDerSpki;..." (trusted-keys.txt)
  site      CATALOG OUT_DIR                      lay out catalog.json, catalog.sig and version.json for GitHub Pages
  inspect   APK...                               print what the app will check for each APK
  play      PACKAGE...                           confirm a public Google Play listing exists (no APK is touched)

Requires the Android SDK build-tools (aapt2, apksigner) and openssl. Never commit a private
key: the production catalog key stays offline with the owner (docs/SIGNING.md).
"""
import datetime as dt
import glob
import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile
import urllib.error
import urllib.request
from urllib.parse import urlparse

FORMAT = "secreto-tv-store-catalog/1"
COLLECTIONS = {"official", "recommended", "opensource"}
DISTRIBUTIONS = {"GITHUB_APK", "GOOGLE_PLAY"}
ABIS = {"arm64-v8a", "armeabi-v7a", "x86", "x86_64", "universal"}
ID = re.compile(r"^[a-z0-9][a-z0-9-]{0,63}$")
PACKAGE = re.compile(r"^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$")
HEX64 = re.compile(r"^[0-9a-f]{64}$")
REPO = re.compile(r"^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
SKIP_ASSET = re.compile(r"debug|unsigned|nightly|beta|alpha|(^|[-_.])rc\d*([-_.]|$)|\.aab$|\.apks$", re.I)
UA = "SecretoTVStore-catalog-tool"


def fail(msg):
    sys.exit("catalog: " + msg)


def build_tool(name):
    sdk = os.environ.get("ANDROID_HOME") or os.path.expanduser("~/Library/Android/sdk")
    found = sorted(glob.glob(os.path.join(sdk, "build-tools", "*", name)))
    if not found:
        fail(f"{name} not found under {sdk}/build-tools (set ANDROID_HOME)")
    return found[-1]


def run(*cmd):
    return subprocess.run(cmd, check=True, capture_output=True, text=True).stdout


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def inspect_apk(path):
    badging = run(build_tool("aapt2"), "dump", "badging", path)
    m = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']*)'", badging)
    if not m:
        fail(f"{path}: can't read package")
    sdk = re.search(r"(?:minSdkVersion|sdkVersion):'(\d+)'", badging)
    native = re.search(r"native-code: (.*)", badging)
    abis = re.findall(r"'([^']+)'", native.group(1)) if native else []
    certs = run(build_tool("apksigner"), "verify", "--print-certs", path)
    signers = re.findall(r"(?<!Source Stamp )Signer(?: #\d+)?: certificate SHA-256 digest: ([0-9a-f]{64})", certs)
    if len(set(signers)) != 1:
        fail(f"{path}: expected exactly one signer, found {len(set(signers))}")
    return {
        "package": m.group(1), "versionCode": int(m.group(2)), "versionName": m.group(3),
        "minSdk": int(sdk.group(1)) if sdk else None, "nativeAbis": abis,
        "certSha256": signers[0], "sha256": sha256_file(path), "size": os.path.getsize(path),
        "leanback": "leanback-launchable-activity" in badging,
    }


def https(url):
    if not isinstance(url, str) or any(c.isspace() for c in url):
        return False
    u = urlparse(url)
    return u.scheme == "https" and bool(u.hostname) and u.username is None and u.password is None


# ---------------------------------------------------------------- allowlist

def load_allowlist(source):
    """allowlist.json next to source.json: the only repositories and official download hosts entries may use."""
    path = os.path.join(os.path.dirname(os.path.abspath(source)), "allowlist.json")
    if not os.path.isfile(path):
        fail(f"{path} missing: every catalog needs a reviewed repository allowlist")
    al = json.load(open(path, encoding="utf-8"))
    repos = {r["repo"].lower(): r for r in al.get("repos", [])}
    return repos, set(al.get("play", []))


def allowlist_problems(entry, repos, play):
    out = []
    eid = entry.get("id", "?")
    if entry.get("distribution", "GITHUB_APK") == "GOOGLE_PLAY":
        if entry.get("package") not in play:
            out.append(f"{eid}: Google Play package {entry.get('package')} is not in the allowlist")
        return out
    repo = str(entry.get("repo", "")).lower()
    rule = repos.get(repo)
    if not rule:
        return [f"{eid}: repository {entry.get('repo')} is not in the allowlist"]
    prefixes = [f"https://github.com/{rule['repo']}/releases/download/"] + rule.get("hosts", [])
    for a in entry.get("apks", []):
        url = a.get("url", "")
        if not any(url.lower().startswith(p.lower()) for p in prefixes):
            out.append(f"{eid}: {url} is not an official release URL of {rule['repo']}")
    if rule.get("package") and entry.get("package") not in (None, rule["package"]):
        out.append(f"{eid}: package differs from the allowlisted {rule['package']}")
    return out


# ---------------------------------------------------------------- rules (mirror app CatalogRules)

# Same rule as CatalogRules.IPTV in the app: IPTV players, live-TV channel apps and stream aggregators are never listed.
IPTV = re.compile(r"iptv|\bm3u8?\b|xtream|debrid|torbox|torrserv|stremio|cloudstream|live ?tv\b|电视直播|直播源|tvbox", re.I)


def iptv_text(app):
    loc = [v for k in ("ar", "fr") for v in (app.get(k) or {}).values() if isinstance(v, str)]
    return " ".join([str(app.get(k) or "") for k in ("name", "note", "desc", "repo", "package")] + loc + [json.dumps(app.get("topics") or [])])


def problems(app):
    out = []
    def need(ok, msg):
        if not ok:
            out.append(f"{app.get('id', '?')}: {msg}")
    need(not IPTV.search(iptv_text(app)), "IPTV and stream-aggregator apps are not allowed")
    dist = app.get("distribution", "GITHUB_APK")
    need(dist in DISTRIBUTIONS, f"unknown distribution {dist}")
    need(ID.match(str(app.get("id", ""))), "bad id")
    need(PACKAGE.match(str(app.get("package", ""))) and len(app.get("package", "")) <= 255, "bad package")
    need(app.get("collection") in COLLECTIONS, "unknown collection")
    ms = app.get("minSdk")
    need(ms is None or (isinstance(ms, int) and 1 <= ms <= 100), "bad minSdk")
    art = app.get("art") or {}
    for k in ("icon", "banner", "feature"):
        need(art.get(k) is None or https(art[k]), f"art.{k} is not https")
    for s in art.get("shots") or []:
        need(https(s), "art shot is not https")
    for k in ("id", "repo", "name", "room", "note", "maker"):
        need(isinstance(app.get(k), str) and app[k], f"missing {k}")
    for lang in ("ar", "fr"):  # optional localized note/desc
        t = app.get(lang)
        need(t is None or (isinstance(t, dict) and set(t) <= {"note", "desc"} and all(isinstance(v, str) for v in t.values())), f"bad {lang} texts")
    if dist == "GOOGLE_PLAY":
        need(not app.get("apks"), "google play entry must not list apks")
        need("certSha256" not in app, "google play entry must not carry a certificate")
        need(isinstance(app.get("versionCode", 0), int) and app.get("versionCode", 0) >= 0, "bad versionCode")
        return out
    need(isinstance(app.get("versionCode"), int) and app["versionCode"] > 0, "bad versionCode")
    need(HEX64.match(str(app.get("certSha256", ""))), "missing or malformed certSha256")
    for k in ("version", "date"):
        need(isinstance(app.get(k), str) and app[k], f"missing {k}")
    apks = app.get("apks") or []
    need(apks, "no apks")
    for a in apks:
        need(https(a.get("url")), f"apk url is not https: {a.get('url')}")
        need(HEX64.match(str(a.get("sha256", ""))), "missing or malformed apk sha256")
        need(isinstance(a.get("size"), int) and a["size"] > 0, "bad apk size")
        need(a.get("abi") in ABIS, f"unknown apk abi {a.get('abi')}")
    return out


def abi_of(native):
    """The catalog ABI for an APK from its native libraries. "universal" when it has no native code, all four ABIs,
    or both ARM ABIs (every ARM TV can run it; x86 TVs are rare and Android itself refuses a missing ABI at install)."""
    if not native or ABIS - {"universal"} <= set(native) or {"armeabi-v7a", "arm64-v8a"} <= set(native):
        return "universal"
    if len(native) == 1 and native[0] in ABIS:
        return native[0]
    fail(f"APK has native code for {native} only; list it with an explicit abi or use per-ABI APKs")


# ---------------------------------------------------------------- build

def continuity(app, previous, allow):
    """Package, signing certificate and versionCode must not silently change between catalog versions."""
    old = previous.get(app["id"])
    if not old or app.get("distribution", "GITHUB_APK") != "GITHUB_APK":
        return
    if old.get("package") != app["package"]:
        fail(f"{app['id']}: package changed {old.get('package')} -> {app['package']}")
    if old.get("certSha256") and old["certSha256"] != app["certSha256"] and app["id"] not in allow:
        fail(f"{app['id']}: signing certificate changed {old['certSha256']} -> {app['certSha256']}. "
             "Investigate with the developer; pass --allow-cert-change ID only after confirming a legitimate rotation")
    if old.get("versionCode", 0) > app["versionCode"]:
        fail(f"{app['id']}: versionCode went down {old['versionCode']} -> {app['versionCode']}")


def build(source, apk_dir, out, days, previous_path=None, allow=()):
    src = json.load(open(source, encoding="utf-8"))
    repos, play = load_allowlist(source)
    previous = {}
    if previous_path:
        previous = {a["id"]: a for a in json.load(open(previous_path, encoding="utf-8")).get("apps", [])}
    apps, errs = [], []
    for entry in src["apps"]:
        errs += allowlist_problems(entry, repos, play)
        app = {k: v for k, v in entry.items() if k not in ("apks", "review")}
        if entry.get("distribution", "GITHUB_APK") == "GOOGLE_PLAY":
            app.setdefault("version", "")
            app.setdefault("date", "")
            app.setdefault("versionCode", 0)
            app["apks"] = []
            app.setdefault("stars", 0)
            app.setdefault("releases", [])
            apps.append(app)
            continue
        built = []
        for a in entry["apks"]:
            path = os.path.join(apk_dir, a["name"])
            if not os.path.isfile(path):
                fail(f"{entry['id']}: {path} missing (download it from {a['url']})")
            info = inspect_apk(path)
            for k in ("package", "versionCode", "certSha256"):
                expected = entry.get(k)
                if expected is not None and expected != info[k]:
                    fail(f"{entry['id']}: {k} in source ({expected}) differs from the APK ({info[k]})")
            if "package" in app and app["package"] != info["package"]:
                fail(f"{entry['id']}: APKs disagree on package")
            if "versionCode" in app and app["versionCode"] != info["versionCode"]:
                fail(f"{entry['id']}: APKs disagree on versionCode")
            if "certSha256" in app and app["certSha256"] != info["certSha256"]:
                fail(f"{entry['id']}: APKs disagree on signing certificate")
            app.update(package=info["package"], versionCode=info["versionCode"], certSha256=info["certSha256"])
            app.setdefault("versionName", info["versionName"])
            app["minSdk"] = max(app.get("minSdk") or 0, info["minSdk"] or 0) or None
            abi = a.get("abi") or abi_of(info["nativeAbis"])
            if abi != "universal" and info["nativeAbis"] and info["nativeAbis"] != [abi]:
                fail(f"{entry['id']}: {a['name']} declared {abi} but contains {info['nativeAbis']}")
            built.append({"name": a["name"], "abi": abi, "url": a["url"], "size": info["size"], "sha256": info["sha256"]})
        app["apks"] = built
        app.setdefault("distribution", "GITHUB_APK")
        app.setdefault("stars", 0)
        app.setdefault("releases", [{"tag": app["version"], "date": app["date"]}])
        continuity(app, previous, set(allow))
        apps.append(app)
    ids = [a["id"] for a in apps]
    if len(ids) != len(set(ids)):
        errs.append("duplicate ids")
    now = dt.datetime.now(dt.timezone.utc).replace(microsecond=0)
    catalog = {
        "format": FORMAT,
        "generated": now.isoformat().replace("+00:00", "Z"),
        "expires": (now + dt.timedelta(days=days)).isoformat().replace("+00:00", "Z"),
        "apps": apps,
    }
    errs += [p for a in apps for p in problems(a)]
    if errs:
        fail("invalid catalog:\n  " + "\n  ".join(errs))
    with open(out, "w", encoding="utf-8") as f:
        json.dump(catalog, f, ensure_ascii=False, indent=1)
        f.write("\n")
    n_play = sum(1 for a in apps if a.get("distribution") == "GOOGLE_PLAY")
    print(f"wrote {out}: {len(apps)} apps ({n_play} on Google Play), expires {catalog['expires']}")


def validate(path):
    c = json.load(open(path, encoding="utf-8"))
    errs = []
    if c.get("format") != FORMAT:
        errs.append(f"format must be {FORMAT}")
    times = {}
    for k in ("generated", "expires"):
        try:
            times[k] = dt.datetime.fromisoformat(str(c.get(k)).replace("Z", "+00:00"))
        except ValueError:
            errs.append(f"bad {k}")
    if len(times) == 2 and times["expires"] <= times["generated"]:
        errs.append("expires must be after generated")
    ids = [a.get("id") for a in c.get("apps", [])]
    if len(ids) != len(set(ids)):
        errs.append("duplicate ids")
    errs += [p for a in c.get("apps", []) for p in problems(a)]
    if errs:
        fail("invalid catalog:\n  " + "\n  ".join(errs))
    print(f"{path}: OK ({len(ids)} apps)")


# ---------------------------------------------------------------- signing

def sign(path, key, key_id):
    if not re.match(r"^[A-Za-z0-9._-]+$", key_id):
        fail("bad key id")
    validate(path)
    with tempfile.TemporaryDirectory() as tmp:
        sig = os.path.join(tmp, "sig.der")
        run("openssl", "dgst", "-sha256", "-sign", key, "-out", sig, path)
        der = open(sig, "rb").read()
    with open(path.rsplit(".", 1)[0] + ".sig", "w") as f:
        f.write(f"{key_id} {der.hex()}\n")
    print(f"signed {path} with {key_id}")


def verify(path, trusted):
    keys = dict(e.split("=", 1) for e in open(trusted).read().strip().split(";") if "=" in e)
    key_id, hexsig = open(path.rsplit(".", 1)[0] + ".sig").read().split()
    if key_id not in keys:
        fail(f"signed by untrusted key {key_id}")
    with tempfile.TemporaryDirectory() as tmp:
        pub = os.path.join(tmp, "pub.der")
        sig = os.path.join(tmp, "sig.der")
        open(pub, "wb").write(bytes.fromhex(keys[key_id]))
        open(sig, "wb").write(bytes.fromhex(hexsig))
        r = subprocess.run(["openssl", "dgst", "-sha256", "-verify", pub, "-keyform", "DER", "-signature", sig, path],
                           capture_output=True, text=True)
    if r.returncode != 0:
        fail("signature does not verify")
    print(f"{path}: signature OK ({key_id})")


# ---------------------------------------------------------------- network helpers

def get(url, accept=None):
    if not https(url):
        fail(f"refusing non-https {url}")
    req = urllib.request.Request(url, headers={"User-Agent": UA, **({"Accept": accept} if accept else {})})
    token = os.environ.get("GITHUB_TOKEN")
    if token and urlparse(url).hostname == "api.github.com":
        req.add_header("Authorization", f"Bearer {token}")
    return urllib.request.urlopen(req, timeout=60)


def gh(path):
    with get("https://api.github.com/" + path, "application/vnd.github+json") as r:
        return json.load(r)


def release(repo, tag=None):
    rel = gh(f"repos/{repo}/releases/tags/{tag}" if tag else f"repos/{repo}/releases/latest")
    if rel.get("draft") or rel.get("prerelease"):
        fail(f"{repo} {rel.get('tag_name')} is a draft or pre-release")
    return rel


def apk_assets(rel):
    return [a for a in rel.get("assets", []) if a["name"].lower().endswith(".apk") and not SKIP_ASSET.search(a["name"])]


def fetch(source, apk_dir):
    os.makedirs(apk_dir, exist_ok=True)
    repos, play = load_allowlist(source)
    for entry in json.load(open(source, encoding="utf-8"))["apps"]:
        errs = allowlist_problems(entry, repos, play)
        if errs:
            fail("\n  ".join(errs))
        for a in entry.get("apks", []):
            if not https(a["url"]) or "/" in a["name"] or a["name"].startswith("."):
                fail(f"{entry['id']}: refusing {a['name']} from {a['url']}")
            path = os.path.join(apk_dir, a["name"])
            if os.path.isfile(path):
                continue
            with get(a["url"]) as r, open(path + ".part", "wb") as f:
                if urlparse(r.geturl()).scheme != "https":
                    fail(f"{a['url']} redirected to a non-https URL")
                for chunk in iter(lambda: r.read(1 << 20), b""):
                    f.write(chunk)
            os.replace(path + ".part", path)
            print(f"fetched {a['name']}")


# ---------------------------------------------------------------- maintenance workflow

def check(source):
    """Detects newer stable GitHub releases for allowlisted APK entries. Reports only; never changes anything."""
    repos, _ = load_allowlist(source)
    stale = 0
    for e in json.load(open(source, encoding="utf-8"))["apps"]:
        if e.get("distribution", "GITHUB_APK") != "GITHUB_APK":
            continue
        if e["repo"].lower() not in repos:
            print(f"  {e['id']}: NOT ALLOWLISTED ({e['repo']})")
            continue
        if any(not a["url"].startswith("https://github.com/") for a in e["apks"]):
            print(f"  {e['id']}: official host outside GitHub, check {repos[e['repo'].lower()].get('hosts')} by hand")
            continue
        try:
            rel = release(e["repo"])
        except Exception as ex:  # noqa: BLE001 - report and continue
            print(f"  {e['id']}: can't read latest release ({ex})")
            continue
        if rel["tag_name"] != e["version"]:
            stale += 1
            names = ", ".join(a["name"] for a in apk_assets(rel)) or "no APK assets"
            print(f"  {e['id']}: {e['version']} -> {rel['tag_name']} ({rel['published_at'][:10]}): {names}")
    print(f"{stale} update(s) available. Review each, then: catalog.py bump SOURCE ID TAG")


def propose(source, repo, tag=None):
    """Prints a draft entry for an allowlisted repository's release. Texts and collection must be reviewed by hand."""
    repos, _ = load_allowlist(source)
    if not REPO.match(repo) or repo.lower() not in repos:
        fail(f"{repo} is not in the allowlist; add it to allowlist.json by reviewed pull request first")
    rel = release(repo, tag)
    assets = apk_assets(rel)
    if not assets:
        fail(f"{repo} {rel['tag_name']} has no installable APK asset")
    entry = {
        "id": repo.split("/")[1].lower().replace("_", "-").replace(".", "-")[:64],
        "repo": repo, "distribution": "GITHUB_APK", "name": "TODO", "room": "TODO", "collection": "opensource",
        "note": "TODO", "ar": {"note": "TODO"}, "desc": "TODO", "maker": "TODO", "licence": "TODO",
        "version": rel["tag_name"], "date": rel["published_at"][:10], "art": {},
        "apks": [{"name": a["name"], "url": a["browser_download_url"]} for a in assets],
    }
    print(json.dumps(entry, ensure_ascii=False, indent=1))
    print("Remove the APKs that are not for TV / not single APKs, fill the TODOs, add to source.json, then fetch + build.",
          file=sys.stderr)


def bump(source, app_id, tag):
    """Points an entry at another stable release of the same repository, keeping the same asset name pattern."""
    src = json.load(open(source, encoding="utf-8"))
    repos, _ = load_allowlist(source)
    entry = next((e for e in src["apps"] if e["id"] == app_id), None)
    if not entry or entry.get("distribution", "GITHUB_APK") != "GITHUB_APK":
        fail(f"{app_id}: no GitHub APK entry with that id")
    if entry["repo"].lower() not in repos:
        fail(f"{entry['repo']} is not in the allowlist")
    rel = release(entry["repo"], tag)
    assets = apk_assets(rel)
    old_v, new_v = entry["version"].lstrip("v"), rel["tag_name"].lstrip("v")
    new_apks = []
    for a in entry["apks"]:
        want = a["name"].replace(old_v, new_v)
        match = [x for x in assets if x["name"] == want] or [x for x in assets if abi_hint(x["name"]) == abi_hint(a["name"])]
        if len(match) != 1:
            fail(f"{app_id}: can't match {a['name']} in {rel['tag_name']} assets {[x['name'] for x in assets]}; edit by hand")
        new_apks.append({**{k: v for k, v in a.items() if k not in ('name', 'url')},
                         "name": match[0]["name"], "url": match[0]["browser_download_url"]})
    entry.update(version=rel["tag_name"], date=rel["published_at"][:10], apks=new_apks)
    entry.pop("versionName", None)
    with open(source, "w", encoding="utf-8") as f:
        json.dump(src, f, ensure_ascii=False, indent=1)
        f.write("\n")
    print(f"{app_id}: now {rel['tag_name']}. Next: fetch, build --previous <current catalog.json>, review, sign.")


def abi_hint(name):
    n = name.lower()
    for k in ("arm64-v8a", "armeabi-v7a", "x86_64", "x86", "universal", "arm64", "armv7"):
        if k in n:
            return k
    return "any"


def play_check(packages):
    """Confirms that a public Google Play listing exists for each package. Reads the public page only."""
    bad = 0
    for p in packages:
        if not PACKAGE.match(p):
            fail(f"bad package {p}")
        url = f"https://play.google.com/store/apps/details?id={p}&hl=en&gl=US"
        try:
            with get(url) as r:
                title = re.search(r"<title[^>]*>([^<]*)", r.read().decode("utf-8", "replace"))
                print(f"  {p}: listed ({title.group(1) if title else 'no title'})")
        except urllib.error.HTTPError as ex:
            bad += 1
            print(f"  {p}: NOT LISTED (HTTP {ex.code})")
    if bad:
        sys.exit(1)


def site(catalog, out_dir):
    """Lay out what the app downloads from CATALOG_URL: version.json, catalog.json, catalog.sig (GitHub Pages)."""
    import shutil
    c = json.load(open(catalog, encoding="utf-8"))
    os.makedirs(out_dir, exist_ok=True)
    shutil.copyfile(catalog, os.path.join(out_dir, "catalog.json"))
    shutil.copyfile(catalog.rsplit(".", 1)[0] + ".sig", os.path.join(out_dir, "catalog.sig"))
    with open(os.path.join(out_dir, "version.json"), "w") as f:
        json.dump({"generated": c["generated"]}, f)
    open(os.path.join(out_dir, ".nojekyll"), "w").close()
    art = os.path.join(os.path.dirname(os.path.abspath(catalog)), "art")
    if os.path.isdir(art):  # catalog artwork we host ourselves (e.g. official apps without public art)
        shutil.copytree(art, os.path.join(out_dir, "art"), dirs_exist_ok=True)
    print(f"site in {out_dir}")


def main(argv):
    if len(argv) < 2:
        sys.exit(__doc__)
    cmd, args = argv[1], argv[2:]
    def opt(name):
        return [args[i + 1] for i, a in enumerate(args) if a == name and i + 1 < len(args)]
    if cmd == "inspect":
        for a in args:
            print(json.dumps({"file": os.path.basename(a), **inspect_apk(a)}, indent=1))
    elif cmd == "build" and len(args) >= 3:
        days = int((opt("--days") or ["30"])[0])
        prev = (opt("--previous") or [None])[0]
        build(args[0], args[1], args[2], days, prev, opt("--allow-cert-change"))
    elif cmd == "fetch" and len(args) == 2:
        fetch(*args)
    elif cmd == "site" and len(args) == 2:
        site(*args)
    elif cmd == "validate" and len(args) == 1:
        validate(args[0])
    elif cmd == "sign" and len(args) == 3:
        sign(*args)
    elif cmd == "verify" and len(args) == 2:
        verify(*args)
    elif cmd == "check" and len(args) == 1:
        check(args[0])
    elif cmd == "propose" and len(args) in (2, 3):
        propose(*args)
    elif cmd == "bump" and len(args) == 3:
        bump(*args)
    elif cmd == "play" and args:
        play_check(args)
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv)
