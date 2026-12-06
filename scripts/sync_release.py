"""Verify a published Android release and synchronize its public metadata."""
import json
import os
from pathlib import Path
import re
import urllib.request

REPO = "Sumnesoon/shared-diary"
root = Path(__file__).resolve().parents[1]
gradle = (root / "app/build.gradle.kts").read_text(encoding="utf-8")
name = re.search(r'versionName = "([0-9.]+)"', gradle)[1]
code = int(re.search(r"versionCode = (\d+)", gradle)[1])
tag = "v" + name
release_url = f"https://github.com/{REPO}/releases/tag/{tag}"
asset = f"shared-diary-{name}-{code}.apk"
with urllib.request.urlopen(f"https://api.github.com/repos/{REPO}/releases/latest", timeout=20) as res:
    release = json.load(res)
expected = f"https://github.com/{REPO}/releases/download/{tag}/{asset}"
if (release["draft"] or release["prerelease"] or release["html_url"] != release_url
        or release["tag_name"] != tag or not release["body"]
        or not any(a["browser_download_url"] == expected and a["size"] > 0 for a in release["assets"])):
    raise SystemExit("Latest public release, notes or APK do not match this checkout.")
row = dict(platform="android", version_name=name, version_code=code, release_url=release_url,
           changelog=release["body"], published_at=release["published_at"])
base = os.environ["SUPABASE_URL"].rstrip("/")
key = os.environ["SUPABASE_SERVICE_ROLE_KEY"]
if not base.startswith("https://"):
    raise SystemExit("SUPABASE_URL must use HTTPS")
headers = {"Content-Type":"application/json", "apikey":key, "Authorization":"Bearer " + key,
           "Prefer":"resolution=merge-duplicates,return=representation"}
req = urllib.request.Request(base + "/rest/v1/app_releases?on_conflict=platform,version_code",
                             data=json.dumps(row).encode(), headers=headers, method="POST")
with urllib.request.urlopen(req, timeout=20) as res:
    saved = json.load(res)
    if len(saved) != 1 or saved[0]["version_code"] != code or saved[0]["release_url"] != release_url:
        raise SystemExit("Metadata write could not be confirmed")
print(f"Synchronized {tag} ({code})")
