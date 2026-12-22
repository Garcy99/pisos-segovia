"""Lee las alertas de los portales (Idealista, Fotocasa, pisos.com, Habitaclia...) desde una
etiqueta de Gmail y extrae los anuncios que contienen.

Acceso a Gmail, en este orden (variables de entorno / secretos de GitHub):
  1. API de Gmail, solo lectura: GMAIL_CLIENT_ID, GMAIL_CLIENT_SECRET, GMAIL_REFRESH_TOKEN
  2. IMAP con contraseña de aplicación: GMAIL_USER, GMAIL_APP_PASSWORD
GMAIL_LABEL: etiqueta donde un filtro de Gmail deja las alertas (por defecto "Pisos").

El repositorio es público y sus logs también: aquí nunca se imprime nada del contenido de los
correos (ni asuntos, ni remitentes, ni direcciones); solo recuentos."""
from __future__ import annotations

import base64
import datetime as dt
import email
import email.policy
import imaplib
import os
import re
from email.utils import parsedate_to_datetime
from urllib.parse import parse_qs, unquote, urlparse

import requests
from bs4 import BeautifulSoup

from .extract import classify_type, first_price, is_rental, parse_area
from .net import UA

PORTALS = {
    # id: (regex que captura el id del anuncio, nombre, plantilla de URL canónica o None para usar la encontrada)
    "idealista": (r"idealista\.com/(?:[a-z]{2}/)?inmueble/(\d{5,})", "Idealista", "https://www.idealista.com/inmueble/{id}/"),
    "fotocasa": (r"fotocasa\.es/(?:es|en|ca)/comprar/[^\s\"'?#<>]*?/(\d{6,})/d", "Fotocasa", None),
    "pisoscom": (r"pisos\.com/comprar/[^\s\"'?#<>]*?-(\d+_\d+)/?", "pisos.com", None),
    "habitaclia": (r"habitaclia\.com/[^\s\"'?#<>]*?-i(\d{9,})\.htm", "Habitaclia", None),
    "yaencontre": (r"yaencontre\.com/venta/[^\s\"'?#<>]*?/inmueble-([\w-]+)", "yaencontre", None),
    "indomio": (r"indomio\.es/(?:[a-z]{2}/)?anuncios/(\d{5,})", "Indomio", "https://www.indomio.es/anuncios/{id}/"),
    "milanuncios": (r"milanuncios\.com/[^\s\"'?#<>]*?-(\d{6,})\.htm", "Milanuncios", None),
    "boe": (r"subastas\.boe\.es/(?:reg/)?detalleSubasta\.php\?idSub=([A-Z]{3}-[A-Z]{2}-[\w-]+)", "Subastas BOE",
            "https://subastas.boe.es/detalleSubasta.php?idSub={id}"),
}
PORTAL_RX = {k: re.compile(v[0], re.I) for k, v in PORTALS.items()}
PORTAL_DOMAINS = ("idealista.com", "fotocasa.es", "pisos.com", "habitaclia.com", "yaencontre.com", "indomio.es",
                  "milanuncios.com", "subastas.boe.es")


# ---------------------------------------------------------------- acceso a Gmail

def _gmail_api(label: str, days: int) -> list[bytes]:
    tok = requests.post("https://oauth2.googleapis.com/token", data={
        "client_id": os.environ["GMAIL_CLIENT_ID"], "client_secret": os.environ["GMAIL_CLIENT_SECRET"],
        "refresh_token": os.environ["GMAIL_REFRESH_TOKEN"], "grant_type": "refresh_token"}, timeout=30)
    if tok.status_code != 200:
        raise RuntimeError(f"Google rechazó el token ({tok.status_code}); vuelve a ejecutar tools/gmail_auth.py")
    h = {"Authorization": "Bearer " + tok.json()["access_token"]}
    q = f'label:"{label}" newer_than:{days}d'
    ids, page = [], None
    while True:
        r = requests.get("https://gmail.googleapis.com/gmail/v1/users/me/messages", headers=h, timeout=30,
                         params={"q": q, "maxResults": 100, **({"pageToken": page} if page else {})})
        r.raise_for_status()
        d = r.json()
        ids += [m["id"] for m in d.get("messages", [])]
        page = d.get("nextPageToken")
        if not page or len(ids) >= 500:
            break
    raws = []
    for mid in ids:
        r = requests.get(f"https://gmail.googleapis.com/gmail/v1/users/me/messages/{mid}", headers=h,
                         params={"format": "raw"}, timeout=30)
        if r.status_code == 200:
            raws.append(base64.urlsafe_b64decode(r.json()["raw"] + "=="))
    return raws


def _imap(label: str, days: int) -> list[bytes]:
    m = imaplib.IMAP4_SSL("imap.gmail.com")
    m.login(os.environ["GMAIL_USER"], os.environ["GMAIL_APP_PASSWORD"])
    try:
        typ, _ = m.select(f'"{label}"', readonly=True)
        if typ != "OK":
            raise RuntimeError("la etiqueta de Gmail no existe")
        since = (dt.date.today() - dt.timedelta(days=days)).strftime("%d-%b-%Y")
        typ, data = m.search(None, "SINCE", since)
        raws = []
        for num in (data[0].split() if data and data[0] else [])[-500:]:
            typ, msg = m.fetch(num, "(BODY.PEEK[])")
            if typ == "OK" and msg and isinstance(msg[0], tuple):
                raws.append(msg[0][1])
        return raws
    finally:
        try:
            m.logout()
        except Exception:
            pass


def fetch_raw_emails(days: int = 4) -> list[bytes]:
    label = os.environ.get("GMAIL_LABEL", "Pisos")
    if os.environ.get("GMAIL_REFRESH_TOKEN"):
        return _gmail_api(label, days)
    if os.environ.get("GMAIL_APP_PASSWORD"):
        return _imap(label, days)
    raise RuntimeError("Gmail no configurado (faltan secretos)")


def gmail_configured() -> bool:
    return bool(os.environ.get("GMAIL_REFRESH_TOKEN") or os.environ.get("GMAIL_APP_PASSWORD"))


# ---------------------------------------------------------------- análisis de un correo

class LinkResolver:
    """Los enlaces de las alertas pasan por dominios de seguimiento. Se resuelven leyendo solo la
    cabecera Location de cada salto; nunca se descarga la página del portal."""

    def __init__(self):
        self.s = requests.Session()
        self.s.headers["User-Agent"] = UA
        self.cache: dict[str, str | None] = {}
        self.budget = 400  # peticiones máximas por ejecución

    @staticmethod
    def match(url: str) -> tuple[str, str] | None:
        for pid, rx in PORTAL_RX.items():
            m = rx.search(url)
            if m:
                return pid, m.group(1)
        return None

    def resolve(self, url: str) -> tuple[str, str, str] | None:
        url = url.strip()
        hit = self.match(unquote(unquote(url)))
        if hit:
            return hit[0], hit[1], self._canonical(hit[0], hit[1], unquote(unquote(url)))
        # parámetros que suelen llevar el destino
        for vals in parse_qs(urlparse(url).query).values():
            for v in vals:
                if "http" in v:
                    hit = self.match(unquote(v))
                    if hit:
                        return hit[0], hit[1], self._canonical(hit[0], hit[1], unquote(v))
        if url in self.cache:
            dest = self.cache[url]
        else:
            dest = self._follow(url)
            self.cache[url] = dest
        if dest:
            hit = self.match(dest)
            if hit:
                return hit[0], hit[1], self._canonical(hit[0], hit[1], dest)
        return None

    def _follow(self, url: str) -> str | None:
        cur = url
        for _ in range(6):
            if self.budget <= 0:
                return None
            host = urlparse(cur).netloc.lower()
            if any(host.endswith(d) for d in PORTAL_DOMAINS) and self.match(cur):
                return cur
            self.budget -= 1
            try:
                r = self.s.head(cur, allow_redirects=False, timeout=15)
                if r.status_code in (405, 403) or (r.status_code == 200 and not r.headers.get("location")):
                    r = self.s.get(cur, allow_redirects=False, timeout=15, stream=True)
                    r.close()
            except requests.RequestException:
                return None
            loc = r.headers.get("location")
            if not loc:
                return cur
            cur = requests.compat.urljoin(cur, loc)
            if self.match(cur):
                return cur
        return cur

    @staticmethod
    def _canonical(pid: str, lid: str, found: str) -> str:
        tpl = PORTALS[pid][2]
        if tpl:
            return tpl.format(id=lid)
        m = PORTAL_RX[pid].search(found)
        u = found[: m.end()] if m else found
        return u if u.startswith("http") else "https://" + u.lstrip("/")


def _html_of(msg: email.message.Message) -> str | None:
    html, text = None, None
    for part in msg.walk():
        ct = part.get_content_type()
        if ct == "text/html" and html is None:
            html = part.get_content()
        elif ct == "text/plain" and text is None:
            text = part.get_content()
    if html:
        return html
    if text:  # convertir texto plano en HTML mínimo con enlaces
        esc = text.replace("&", "&amp;").replace("<", "&lt;")
        return "<pre>" + re.sub(r"(https?://\S+)", r'<a href="\1">\1</a>', esc) + "</pre>"
    return None


ROOMS_RX = re.compile(r"(\d{1,2})\s*(?:hab\.?|habs\.?|habitaci[oó]n(?:es)?|dormitorios?|dorm\.?)\b", re.I)
BATHS_RX = re.compile(r"(\d{1,2})\s*ba[ñn]os?\b", re.I)
AREA_RX = re.compile(r"(\d{2,4}(?:[.,]\d{1,2})?)\s*(?:m²|m2|m\s2|metros)", re.I)
FLOOR_RX = re.compile(r"(planta\s*\d{1,2}ª?|\d{1,2}ª\s*planta|bajo|entreplanta)", re.I)


def _container(a, all_ids: set[str], my_id: str):
    """Sube desde el enlace hasta el bloque del anuncio: tiene precio y no incluye otros anuncios."""
    best = None
    node = a
    for _ in range(12):
        node = node.parent
        if node is None or node.name in ("body", "html", "[document]"):
            break
        t = node.get_text(" ")
        if len(t) > 1500:
            break
        others = [i for i in all_ids if i != my_id and i in str(node)]
        if others:
            break
        best = node
        if first_price(t, lo=10_000):
            # seguir subiendo un poco por si la foto está en una celda hermana
            continue
    return best


def parse_email(raw: bytes, resolver: LinkResolver) -> list[dict]:
    msg = email.message_from_bytes(raw, policy=email.policy.default)
    try:
        when = parsedate_to_datetime(msg["Date"]).date().isoformat()
    except Exception:
        when = dt.date.today().isoformat()
    subject = str(msg["Subject"] or "")
    html = _html_of(msg)
    if not html:
        return []
    soup = BeautifulSoup(html, "html.parser")
    rental_mail = is_rental(subject)
    drop_mail = bool(re.search(r"baj[aó]|rebaj|nuevo precio|ha cambiado de precio", subject, re.I))
    found: dict[str, dict] = {}
    anchors = []
    for a in soup.find_all("a", href=True):
        href = a["href"]
        if not href.startswith("http"):
            continue
        res = resolver.resolve(href)
        if res:
            anchors.append((a, res))
    raw_ids = {res[1] for _, res in anchors}
    # marcar los enlaces con su id para poder detectar bloques con varios anuncios
    for a, res in anchors:
        a["data-lid"] = res[1]
    for a, (pid, lid, url) in anchors:
        key = f"{pid}:{lid}"
        cont = _container(a, {f'data-lid="{i}"' for i in raw_ids}, f'data-lid="{lid}"')
        text = re.sub(r"\s+", " ", (cont or a).get_text(" ")).strip()
        title_cands = [re.sub(r"\s+", " ", x.get_text(" ")).strip() for x in (cont or a).find_all("a")]
        title_cands = [t for t in title_cands if 12 <= len(t) <= 160 and not re.fullmatch(r"[\d.\s€]+", t)
                       and not re.search(r"ver (anuncio|inmueble|m[aá]s)|contactar|guardar|descartar", t, re.I)]
        title = max(title_cands, key=lambda t: (bool(classify_type(t)), len(t)), default=None)
        prices = []
        for m in re.finditer(r"(\d{1,3}(?:\.\d{3})+)\s?€", text):
            v = int(m.group(1).replace(".", ""))
            if 10_000 <= v <= 20_000_000:
                prices.append(v)
        price = (min(prices) if drop_mail else prices[0]) if prices else None
        img = None
        for im in (cont or a).find_all("img"):
            src = im.get("src") or ""
            w = im.get("width")
            if src.startswith("http") and not re.search(r"logo|icon|pixel|track|open|spacer|blank|\.gif", src, re.I) \
                    and not (w and str(w).isdigit() and int(w) < 60):
                img = src
                break
        rec = found.get(key) or {"src": pid, "srcName": PORTALS[pid][1], "key": lid, "url": url, "_seen": when}
        rec["title"] = rec.get("title") or title
        rec["price"] = rec.get("price") or price
        rec["text"] = rec.get("text") or text[:600]
        if img and not rec.get("photos"):
            rec["photos"] = [img]
        found[key] = rec
    out = []
    for rec in found.values():
        t = rec.pop("text", "") or ""
        if rental_mail or is_rental(rec.get("title"), t if "€/mes" in t or "/mes" in t else None):
            continue
        m = ROOMS_RX.search(t)
        rec["rooms"] = int(m.group(1)) if m else None
        m = BATHS_RX.search(t)
        rec["baths"] = int(m.group(1)) if m else None
        m = AREA_RX.search(t)
        rec["area"] = parse_area(m.group(1)) if m else None
        m = FLOOR_RX.search(t)
        rec["floor"] = m.group(1).lower() if m else None
        rec["snippet"] = t
        out.append(rec)
    return out


def scan_emails(days: int = 4) -> tuple[list[dict], dict]:
    raws = fetch_raw_emails(days)
    resolver = LinkResolver()
    recs, empty = [], 0
    for raw in raws:
        try:
            r = parse_email(raw, resolver)
        except Exception:
            r = []
        if not r:
            empty += 1
        recs += r
    return recs, {"emails": len(raws), "emailsSinAnuncios": empty}
