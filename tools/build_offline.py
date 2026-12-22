"""Offline pack: downloads every map tile, map point list and icon the app uses into
android/offline-assets/net/<sha1(url)>, which the app reads before going to the network
(Net.open). Not committed to git (~100-300 MB). Run: python3 tools/build_offline.py
"""
import concurrent.futures
import hashlib
import io
import json
import os
import sys
import time
import urllib.error
import urllib.request

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "android", "offline-assets", "net")
API = "https://sg-public-api-static.hoyolab.com/common/map_user/ys_obc/v1/map/"
TILE = "https://act-webstatic.hoyoverse.com/map_manage/map/"
MAP_IDS = [2, 7, 9, 34, 36, 37, 40]  # keep in step with MapData.MAP_IDS
UA = {"User-Agent": "GachaWikiTool/1.0 (offline pack builder)"}


def path_for(url):
    return os.path.join(OUT, hashlib.sha1(url.encode("utf-8")).hexdigest())  # same key as Net.assetKey


def shrink(png):
    """Splash art: 2048x1024 PNG (~1 MB) -> centre 1024x1024 WebP (~100 KB), which is all the app shows."""
    im = Image.open(io.BytesIO(png)).convert("RGBA")
    w, h = im.size
    out = io.BytesIO()
    im.crop(((w - h) // 2, 0, (w + h) // 2, h)).save(out, "WEBP", quality=82)
    return out.getvalue()


def fetch(url):
    """Download url once; returns bytes, or None for a 404 (tiles past the map edge)."""
    p = path_for(url)
    if os.path.exists(p):
        with open(p, "rb") as f:
            return f.read()
    for attempt in range(5):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=60) as r:
                body = r.read()
            break
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return None
            if attempt == 4:
                raise
        except (urllib.error.URLError, OSError):  # flaky connection: back off and retry
            if attempt == 4:
                raise
        time.sleep(2 ** attempt)
    if "UI_Gacha_AvatarImg_" in url:
        body = shrink(body)
    with open(p + ".part", "wb") as f:
        f.write(body)
    os.replace(p + ".part", p)  # no half-written files if interrupted
    return body


def api_url(endpoint, map_id):
    return API + endpoint + "?map_id=%d&app_sn=ys_obc&lang=vi-vn" % map_id  # exactly as MapData builds it


def api(endpoint, map_id):
    url = api_url(endpoint, map_id)
    body = json.loads(fetch(url))
    if body.get("retcode") != 0:
        os.remove(path_for(url))
        raise RuntimeError("%s: %s" % (url, body.get("message")))
    return body["data"]


def main():
    os.makedirs(OUT, exist_ok=True)
    urls = []
    for map_id in MAP_IDS:
        info = api("info", map_id)["info"]
        v2 = info["detail_v2"]
        tree = api("label/tree", map_id)["tree"]
        api("point/list", map_id)
        urls += [c["icon"] for g in tree for c in g["children"] if c["icon"]]
        w, h = v2["total_size"]
        for z in range(v2["min_zoom"], v2["max_zoom"] + 1):
            span = 256 / 2 ** z  # map pixels per tile
            for y in range(int(-(-h // span))):
                for x in range(int(-(-w // span))):
                    urls.append("%s%d/%s/%d_%d_%s%d.webp" % (TILE, info["id"], v2["map_version"], x, y, "N" if z < 0 else "P", abs(z)))
    wiki = json.load(open(os.path.join(HERE, "..", "android", "src", "main", "assets", "wiki.json"), encoding="utf-8"))
    urls += [o["i"] for kind in ("characters", "weapons", "artifacts") for o in wiki[kind]]
    urls += wiki["matIcon"].values()
    urls += [o["i"].replace("_4.png", "_%d.png" % n) for o in wiki["artifacts"] for n in (1, 2, 3, 5)]  # the other pieces, for "Của tôi"
    splash = [o["i"].replace("UI_AvatarIcon_", "UI_Gacha_AvatarImg_") for o in wiki["characters"]]  # as WikiPage.splash()
    urls = list(dict.fromkeys(urls + splash))

    def safe(url):
        try:
            return fetch(url)
        except Exception as e:  # rerunning resumes; only the failed files are fetched again
            print("failed: %s (%s)" % (url, e), flush=True)
            return e

    done = missing = failed = 0
    with concurrent.futures.ThreadPoolExecutor(16) as pool:
        for body in pool.map(safe, urls):
            done += 1
            missing += body is None
            failed += isinstance(body, Exception)
            if done % 2000 == 0:
                print("%d/%d" % (done, len(urls)), flush=True)
    keep = {path_for(u) for u in urls} | {path_for(api_url(e, i)) for i in MAP_IDS for e in ("info", "label/tree", "point/list")}
    for f in os.listdir(OUT):  # drop files left over from older data, so the APK does not grow forever
        if os.path.join(OUT, f) not in keep:
            os.remove(os.path.join(OUT, f))
    size = sum(os.path.getsize(os.path.join(OUT, f)) for f in os.listdir(OUT))
    print("%d files (%d not on server, %d failed), %.0f MB in %s" % (done - missing - failed, missing, failed, size / 1e6, OUT))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
