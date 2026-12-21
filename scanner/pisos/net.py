"""Cliente HTTP educado: una sesión por web, pausa mínima entre peticiones y reintentos."""
from __future__ import annotations

import time
from urllib.parse import urlparse

import requests

UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
      "(KHTML, like Gecko) Chrome/131.0 Safari/537.36")


class Net:
    def __init__(self, delay: float = 1.2, timeout: float = 30):
        self.s = requests.Session()
        self.s.headers.update({"User-Agent": UA, "Accept-Language": "es-ES,es;q=0.9"})
        self.delay = delay
        self.timeout = timeout
        self._last: dict[str, float] = {}
        self.requests = 0

    def _wait(self, url: str) -> None:
        host = urlparse(url).netloc
        dt = time.time() - self._last.get(host, 0)
        if dt < self.delay:
            time.sleep(self.delay - dt)
        self._last[host] = time.time()

    def request(self, method: str, url: str, **kw) -> requests.Response | None:
        kw.setdefault("timeout", self.timeout)
        for attempt in range(3):
            self._wait(url)
            try:
                r = self.s.request(method, url, **kw)
                self.requests += 1
                if r.status_code in (429, 500, 502, 503, 504):
                    time.sleep(3 * (attempt + 1))
                    continue
                if not r.encoding or r.encoding.lower() == "iso-8859-1":
                    # muchas webs no declaran charset; adivinarlo evita mojibake en tildes
                    r.encoding = r.apparent_encoding or "utf-8"
                return r
            except requests.RequestException:
                time.sleep(3 * (attempt + 1))
        return None

    def get(self, url: str, **kw) -> requests.Response | None:
        return self.request("GET", url, **kw)

    def post(self, url: str, **kw) -> requests.Response | None:
        return self.request("POST", url, **kw)

    def html(self, url: str, **kw) -> str | None:
        r = self.get(url, **kw)
        return r.text if r is not None and r.status_code == 200 else None
