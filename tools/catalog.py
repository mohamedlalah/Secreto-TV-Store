#!/usr/bin/env python3
"""Secreto TV Store catalog tool.

Builds, validates and signs the catalog that the app trusts. Everything the app checks
before installing (sha256, size, package, versionCode, signing certificate, minSdk, ABIs)
is read from the real APK files here, never typed by hand.

  inspect  APK...                         print what the app will check for each APK
  fetch    SOURCE APK_DIR                 download every APK listed in source.json (https only)
  build    SOURCE APK_DIR OUT [--days N]  source.json + local APKs -> catalog.json (unsigned)
  validate CATALOG                        apply the same rules the app applies (CatalogRules)
  sign     CATALOG KEY.pem KEY_ID         write CATALOG.sig  ("<keyId> <hex DER ECDSA P-256 signature>")
  site     CATALOG OUT_DIR                copy catalog.json, catalog.sig and version.json for hosting
  verify   CATALOG TRUSTED_KEYS           check CATALOG.sig against "id=hexDerSpki;..." (trusted-keys.txt)

Requires the Android SDK build-tools (aapt2, apksigner) and openssl. Never commit a production
private key; production signing runs only in the reviewed release workflow (docs/CATALOG.md).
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
from urllib.parse import urlparse

FORMAT = "secreto-tv-store-catalog/1"
COLLECTIONS = {"official", "recommended", "opensource"}
ABIS = {"arm64-v8a", "armeabi-v7a", "x86", "x86_64", "universal"}
ID = re.compile(r"^[a-z0-9][a-z0-9-]{0,63}$")
PACKAGE = re.compile(r"^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$")
HEX64 = re.compile(r"^[0-9a-f]{64}$")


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
    signers = re.findall(r"Signer(?: #\d+)?: certificate SHA-256 digest: ([0-9a-f]{64})", certs)
    if len(set(signers)) != 1:
        fail(f"{path}: expected exactly one signer, found {len(set(signers))}")
    return {
        "package": m.group(1), "versionCode": int(m.group(2)), "versionName": m.group(3),
        "minSdk": int(sdk.group(1)) if sdk else None, "nativeAbis": abis,
        "certSha256": signers[0], "sha256": sha256_file(path), "size": os.path.getsize(path),
    }


def https(url):
    if not isinstance(url, str) or any(c.isspace() for c in url):
        return False
    u = urlparse(url)
    return u.scheme == "https" and bool(u.hostname) and u.username is None and u.password is None


def problems(app):
    out = []
    def need(ok, msg):
        if not ok:
            out.append(f"{app.get('id', '?')}: {msg}")
    need(ID.match(str(app.get("id", ""))), "bad id")
    need(PACKAGE.match(str(app.get("package", ""))), "bad package")
    need(isinstance(app.get("versionCode"), int) and app["versionCode"] > 0, "bad versionCode")
    need(HEX64.match(str(app.get("certSha256", ""))), "missing or malformed certSha256")
    need(app.get("collection") in COLLECTIONS, "unknown collection")
    ms = app.get("minSdk")
    need(ms is None or (isinstance(ms, int) and 1 <= ms <= 100), "bad minSdk")
    apks = app.get("apks") or []
    need(apks, "no apks")
    for a in apks:
        need(https(a.get("url")), f"apk url is not https: {a.get('url')}")
        need(HEX64.match(str(a.get("sha256", ""))), "missing or malformed apk sha256")
        need(isinstance(a.get("size"), int) and a["size"] > 0, "bad apk size")
        need(a.get("abi") in ABIS, f"unknown apk abi {a.get('abi')}")
    art = app.get("art") or {}
    for k in ("icon", "banner", "feature"):
        need(art.get(k) is None or https(art[k]), f"art.{k} is not https")
    for s in art.get("shots") or []:
        need(https(s), "art shot is not https")
    for k in ("id", "repo", "name", "room", "note", "maker", "version", "date"):
        need(isinstance(app.get(k), str) and app[k], f"missing {k}")
    return out


def abi_of(native):
    """The catalog ABI for an APK from its native libraries. "universal" only when it has no native code or all four ABIs."""
    if not native or ABIS - {"universal"} <= set(native):
        return "universal"
    if len(native) == 1 and native[0] in ABIS:
        return native[0]
    fail(f"APK has native code for {native} only; list it with an explicit abi or use per-ABI APKs")


def build(source, apk_dir, out, days):
    src = json.load(open(source, encoding="utf-8"))
    apps = []
    for entry in src["apps"]:
        app = {k: v for k, v in entry.items() if k != "apks"}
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
        app.setdefault("stars", 0)
        app.setdefault("releases", [{"tag": app["version"], "date": app["date"]}])
        apps.append(app)
    now = dt.datetime.now(dt.timezone.utc).replace(microsecond=0)
    catalog = {
        "format": FORMAT,
        "generated": now.isoformat().replace("+00:00", "Z"),
        "expires": (now + dt.timedelta(days=days)).isoformat().replace("+00:00", "Z"),
        "apps": apps,
    }
    errs = [p for a in apps for p in problems(a)]
    if errs:
        fail("invalid catalog:\n  " + "\n  ".join(errs))
    with open(out, "w", encoding="utf-8") as f:
        json.dump(catalog, f, ensure_ascii=False, indent=1)
        f.write("\n")
    print(f"wrote {out}: {len(apps)} apps, expires {catalog['expires']}")


def validate(path):
    c = json.load(open(path, encoding="utf-8"))
    errs = []
    if c.get("format") != FORMAT:
        errs.append(f"format must be {FORMAT}")
    for k in ("generated", "expires"):
        try:
            dt.datetime.fromisoformat(str(c.get(k)).replace("Z", "+00:00"))
        except ValueError:
            errs.append(f"bad {k}")
    ids = [a.get("id") for a in c.get("apps", [])]
    if len(ids) != len(set(ids)):
        errs.append("duplicate ids")
    errs += [p for a in c.get("apps", []) for p in problems(a)]
    if errs:
        fail("invalid catalog:\n  " + "\n  ".join(errs))
    print(f"{path}: OK ({len(ids)} apps)")


def sign(path, key, key_id):
    if not re.match(r"^[A-Za-z0-9._-]+$", key_id):
        fail("bad key id")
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


def fetch(source, apk_dir):
    import urllib.request
    os.makedirs(apk_dir, exist_ok=True)
    for entry in json.load(open(source, encoding="utf-8"))["apps"]:
        for a in entry["apks"]:
            if not https(a["url"]) or "/" in a["name"] or a["name"].startswith("."):
                fail(f"{entry['id']}: refusing {a['name']} from {a['url']}")
            path = os.path.join(apk_dir, a["name"])
            if os.path.isfile(path):
                continue
            with urllib.request.urlopen(a["url"], timeout=120) as r, open(path + ".part", "wb") as f:
                if urlparse(r.geturl()).scheme != "https":
                    fail(f"{a['url']} redirected to a non-https URL")
                for chunk in iter(lambda: r.read(1 << 20), b""):
                    f.write(chunk)
            os.replace(path + ".part", path)
            print(f"fetched {a['name']}")


def site(catalog, out_dir):
    """Lay out what the app downloads from CATALOG_URL: version.json, catalog.json, catalog.sig."""
    import shutil
    c = json.load(open(catalog, encoding="utf-8"))
    os.makedirs(out_dir, exist_ok=True)
    shutil.copyfile(catalog, os.path.join(out_dir, "catalog.json"))
    shutil.copyfile(catalog.rsplit(".", 1)[0] + ".sig", os.path.join(out_dir, "catalog.sig"))
    with open(os.path.join(out_dir, "version.json"), "w") as f:
        json.dump({"generated": c["generated"]}, f)
    print(f"site in {out_dir}")


def main(argv):
    if len(argv) < 2:
        sys.exit(__doc__)
    cmd, args = argv[1], argv[2:]
    if cmd == "inspect":
        for a in args:
            print(json.dumps({"file": os.path.basename(a), **inspect_apk(a)}, indent=1))
    elif cmd == "build" and len(args) >= 3:
        days = int(args[args.index("--days") + 1]) if "--days" in args else 30
        build(args[0], args[1], args[2], days)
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
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv)
