"""Genshin map tool: serves index.html and proxies the public HoYoLAB map API (it sends no CORS headers).

Run: python3 server.py  -> open http://localhost:8000
"""
import http.server
import urllib.parse
import urllib.request

API = "https://sg-public-api-static.hoyolab.com/common/map_user/ys_obc/v1/map/"
ALLOWED = {"label/tree", "point/list", "info"}  # only proxy what the page uses
cache = {}  # shortcut: in-memory, never expires; restart the server to get newly added points


class Handler(http.server.SimpleHTTPRequestHandler):
    def do_GET(self):
        url = urllib.parse.urlsplit(self.path)
        if url.path in ("/", "/index.html"):  # serve only the page, never .git or other files
            self.path = "/index.html"
            return super().do_GET()
        if not url.path.startswith("/api/"):
            return self.send_error(404)
        endpoint = url.path[len("/api/"):]
        if endpoint not in ALLOWED:
            return self.send_error(404)
        q = urllib.parse.parse_qs(url.query)
        lang = q.get("lang", ["vi-vn"])[0]
        if not lang.replace("-", "").isalpha() or len(lang) > 10:
            return self.send_error(400)
        upstream = API + endpoint + "?" + urllib.parse.urlencode({"map_id": 2, "app_sn": "ys_obc", "lang": lang})
        if upstream not in cache:
            try:
                with urllib.request.urlopen(upstream, timeout=60) as r:
                    cache[upstream] = r.read()
            except Exception as e:
                return self.send_error(502, str(e))
        body = cache[upstream]
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


if __name__ == "__main__":
    import os
    os.chdir(os.path.join(os.path.dirname(os.path.abspath(__file__)), "web"))
    print("Mở http://localhost:8000")
    http.server.ThreadingHTTPServer(("", 8000), Handler).serve_forever()
