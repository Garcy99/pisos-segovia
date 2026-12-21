"""Extracción de datos de la ficha de un inmueble a partir de su HTML.

Las webs de inmobiliarias usan pocas plataformas y casi todas muestran los datos con
etiqueta ("Habitaciones: 3", "M² Construido: 120"), así que se buscan esas etiquetas en el
texto principal de la ficha (desde el título hasta los "inmuebles similares")."""
from __future__ import annotations

import html as htmllib
import json
import os
import re
from urllib.parse import parse_qs, unquote, urljoin, urlparse

from bs4 import BeautifulSoup

# ---------------------------------------------------------------- tipos y operación

EXCLUDED_TYPES = re.compile(
    r"\b(garajes?|parking|aparcamiento|cochera|trasteros?|local(?:es)?|nave|naves|oficinas?|solar|solares|"
    r"parcelas?|terrenos?|finca r[uú]stica|fincas r[uú]sticas|edificios?|hotel|negocio|bar|restaurante|"
    r"almac[eé]n|traspaso|suelos?|r[uú]stica|cafeter[ií]a|nave industrial|local comercial|inmueble singular)\b",
    re.I)

TYPE_RULES = [  # (tipo, regex) por orden de prioridad
    ("atico", r"\b[áa]tico"),
    ("duplex", r"\bd[úu]plex|\btr[ií]plex"),
    ("estudio", r"\bestudio\b|\bloft\b|\bapartamento"),
    ("adosado", r"\badosad[oa]|\bpareado|\bunifamiliar adosad|\bcasa tipo d[úu]plex"),
    ("chalet", r"\bchalet|\bvilla\b|\bunifamiliar|\bcasa independiente|\bcasa/chalet"),
    ("casa", r"\bcasa\b|\bcasas\b|\bcaser[ií]o|\bcaser[óo]n|\bcasona|\bcasa de pueblo|\bcasa r[uú]stica|\bcasa rural|\bcortijo|\bmas[ií]a"),
    ("piso", r"\bpiso\b|\bpisos\b|\bplanta baja|\bbajo\b|\bvivienda"),
]


def classify_type(*texts: str | None) -> str | None:
    """Devuelve el tipo de vivienda, "excluido" si no es vivienda (garaje, local...) o None.
    Gana la palabra que aparece antes: "Piso con garaje" es piso, "Garaje en edificio de viviendas" no."""
    for t in texts:
        if not t:
            continue
        t = t.replace("-", " ").replace("_", " ")
        best = None
        for name, rx in TYPE_RULES:
            m = re.search(rx, t, re.I)
            if m and (best is None or m.start() < best[0]):
                best = (m.start(), name)
        m = EXCLUDED_TYPES.search(t)
        if m and (best is None or m.start() < best[0]):
            best = (m.start(), "excluido")
        if best:
            return best[1]
    return None


RENTAL = re.compile(r"\balquiler|\balquila|€\s*/\s*mes|\beur/mes|\bal mes\b|alquiler de temporada|\bopci[óo]n a compra",
                    re.I)


def is_rental(*texts: str | None) -> bool:
    return any(t and RENTAL.search(t) for t in texts)


# ---------------------------------------------------------------- números

# Solo el punto vale como separador de miles: con espacios, "5 hab. 318.990 €" se leía 5.318.990 €
PRICE_RX = re.compile(r"(?<![\d.,])(\d{1,3}(?:\.\d{3})+|\d{4,7})(?:,\d{2})?\s?(?:€|eur\b|euros)(?!\s*/\s*m)", re.I)
PRICE_RX2 = re.compile(r"€\s?(\d{1,3}(?:\.\d{3})+|\d{4,7})(?![\d.])")
# Precio anterior tachado: "Rebajado 425.000 € - 25 %" o "antes 425.000 €"
OLD_PRICE = re.compile(r"^\s*-\s*\d{1,2}\s*%")
OLD_PRICE_BEFORE = re.compile(r"(antes|precio anterior|precio original|era de)\s*:?\s*$", re.I)


def price_candidates(text: str | None, lo: int = 10_000, hi: int = 20_000_000) -> list[int]:
    """Precios de venta que aparecen en el texto, en orden, sin los precios anteriores tachados."""
    out = []
    if not text:
        return out
    for rx in (PRICE_RX, PRICE_RX2):
        for m in rx.finditer(text):
            v = parse_int(m.group(1))
            if not v or not lo <= v <= hi:
                continue
            if OLD_PRICE.match(text[m.end(): m.end() + 12]) or OLD_PRICE_BEFORE.search(text[max(0, m.start() - 25): m.start()]):
                continue
            out.append((m.start(), v))
    return [v for _, v in sorted(out)]


def parse_int(s: str | None) -> int | None:
    if s is None:
        return None
    d = re.sub(r"[^\d]", "", str(s))
    return int(d) if d else None


def first_price(text: str | None, lo: int = 10_000, hi: int = 20_000_000) -> int | None:
    c = price_candidates(text, lo, hi)
    return c[0] if c else None


def parse_area(s: str | None) -> int | None:
    if not s:
        return None
    s = s.strip().replace(" ", "")
    # 1.250 -> 1250 ; 58.98 -> 59 ; 58,98 -> 59
    if re.fullmatch(r"\d{1,3}\.\d{3}", s):
        v = float(s.replace(".", ""))
    else:
        v = float(s.replace(",", "."))
    v = int(round(v))
    return v if 8 <= v <= 20000 else None


def _first(patterns: list[str], text: str, conv=lambda x: x):
    for p in patterns:
        for m in re.finditer(p, text, re.I):
            v = conv(m.group(1))
            if v is not None:
                return v
    return None


def _small(x: str) -> int | None:
    v = parse_int(x)
    return v if v is not None and 0 <= v <= 30 else None


# "4 Habitaciones 2 Baños" (valor delante de la etiqueta, en cadena)
CHAIN = re.compile(r"(?<![\d.,])(\d{1,2})\s*(?:habitaciones|dormitorios|hab\.?)\s+(\d{1,2})\s*ba[ñn]os?\b", re.I)
ROOMS = [r"\b(?:habitaciones|dormitorios|n[ºo°]\s*de\s*habitaciones)\s*:?\s*(\d{1,2})\b",
         r"(?<![\d.])(\d{1,2})\s*(?:habitaciones|dormitorios|habs?\b\.?|dorm\b\.?|hab\.)"]
BATHS = [r"\bba[ñn]os\s*:?\s*(\d{1,2})\b", r"(?<![\d.])(\d{1,2})\s*ba[ñn]os?\b"]
BUILT = [r"(?:m²|m2|m\s2)\s*construid[oa]s?\s*:?\s*(\d{1,3}(?:\.\d{3})?(?:[.,]\d{1,2})?)",
         r"(?:superficie|sup\.)\s*construida\s*:?\s*(\d{1,3}(?:\.\d{3})?(?:[.,]\d{1,2})?)",
         r"tama[ñn]o de (?:la )?propiedad\s*:?\s*(\d{1,3}(?:\.\d{3})?(?:[.,]\d{1,2})?)",
         r"(\d{2,4}(?:[.,]\d{1,2})?)\s*(?:m²|m2|m\s2|metros(?: cuadrados)?)\s*construid",
         r"\bsuperficie\s*:?\s*(\d{2,4}(?:[.,]\d{1,2})?)\s*(?:m²|m2|m\s2|mts|metros)"]
USEFUL = [r"(?:m²|m2|m\s2)\s*[úu]til(?:es)?\s*:?\s*(\d{1,4}(?:[.,]\d{1,2})?)",
          r"(?:superficie|sup\.)\s*[úu]til\s*:?\s*(\d{1,4}(?:[.,]\d{1,2})?)",
          r"(\d{2,4}(?:[.,]\d{1,2})?)\s*(?:m²|m2|m\s2)\s*[úu]tiles?"]
ANY_AREA = [r"(?<![\d.,])(\d{2,4}(?:[.,]\d{1,2})?)\s*(?:m²|m2|m\s2|mts\b|metros cuadrados)"]
PLOT = [r"(?:m²|m2)\s*parcela\s*:?\s*(\d{1,3}(?:\.\d{3})?(?:[.,]\d{1,2})?)",
        r"\bparcela(?: de)?\s*:?\s*(\d{1,3}(?:\.\d{3})?)\s*(?:m²|m2|m\s2|metros)"]
FLOOR = [r"(?:n\.\s*planta|n[ºo°]\s*planta|\bplanta)\s*:\s*(\d{1,2}ª?|baj[oa]|entresuelo|principal|[áa]tico|semis[óo]tano|s[óo]tano)",
         r"(?<!\d)(\d{1,2})ª\s*planta"]

CONDITION = [
    ("obra_nueva", r"obra nueva|a estrenar|nueva construcci[óo]n|de nueva planta|promoci[óo]n nueva"),
    ("a_reformar", r"a reformar|para reformar|necesita reforma|para rehabilitar|a rehabilitar|para actualizar|necesita actualizaci|reforma integral"),
    ("buen_estado", r"buen estado|reformad[oa]|como nuevo|excelente estado|perfecto estado|segunda mano|muy buen estado"),
]

FEATURES = {
    "ascensor": (r"\bascensor", r"sin ascensor|ascensor\s*:\s*(?:no|0)\b|no tiene ascensor"),
    "garaje": (r"\bgaraje|plaza de aparcamiento|\bparking|\bcochera|plaza de garaje", r"sin garaje|garaje\s*:\s*(?:no|0)\b"),
    "terraza": (r"\bterraza", r"sin terraza|terraza\s*:\s*(?:no|0)\b"),
    "jardin": (r"\bjard[íi]n|\bjardines", r"sin jard[íi]n|jard[íi]n\s*:\s*(?:no|0)\b"),
    "trastero": (r"\btrastero", r"sin trastero|trasteros?\s*:\s*(?:no|0)\b"),
    "piscina": (r"\bpiscina", r"sin piscina|piscina\s*:\s*(?:no|0)\b"),
    "calefaccion": (r"calefacci[óo]n|suelo radiante|aerotermia|bomba de calor|caldera", r"sin calefacci[óo]n|calefacci[óo]n\s*:\s*(?:no|0)\b"),
    "aire": (r"aire acondicionado|climatizaci[óo]n|\bsplits?\b", r"sin aire acondicionado"),
    "chimenea": (r"\bchimenea", r"sin chimenea"),
    "balcon": (r"\bbalc[óo]n|\bbalcones", r""),
    "exterior": (r"\bexterior\b", r"\binterior\s*:\s*s[íi]"),
}

SIMILAR_MARKERS = re.compile(
    r"(inmuebles similares|anuncios similares|propiedades similares|tambi[ée]n te puede interesar|"
    r"este inmueble te puede interesar|otros inmuebles|similares\b|[úu]ltimos inmuebles|"
    r"inmuebles destacados|propiedades relacionadas|te puede interesar)", re.I)

SEGOVIA_BBOX = (40.65, 41.65, -4.75, -3.15)


def _clean_text(soup: BeautifulSoup) -> str:
    # ojo: no quitar <head> entero; hay webs con el head mal cerrado que "contiene" todo el cuerpo
    for x in soup(["title", "script", "style", "noscript", "nav", "header", "footer", "select", "form",
                   "svg", "iframe"]):
        x.decompose()
    return re.sub(r"\s+", " ", soup.get_text(" ")).strip()


def _meta(soup: BeautifulSoup, key: str) -> str | None:
    m = soup.find("meta", attrs={"property": key}) or soup.find("meta", attrs={"name": key})
    if m and m.get("content"):
        return htmllib.unescape(m["content"]).strip()
    return None


def _ldjson_listing(soup: BeautifulSoup) -> dict:
    out = {}
    for sc in soup.find_all("script", type="application/ld+json"):
        try:
            d = json.loads(sc.string or "")
        except Exception:
            continue
        items = d if isinstance(d, list) else d.get("@graph", [d]) if isinstance(d, dict) else []
        for it in items:
            if not isinstance(it, dict):
                continue
            typ = it.get("@type")
            typ = " ".join(typ) if isinstance(typ, list) else str(typ)
            if any(k in typ for k in ("RealEstateListing", "Product", "Residence", "House", "Apartment", "SingleFamilyResidence", "Offer")):
                out.update({k: v for k, v in it.items() if k not in out})
    return out


def _ld_price(ld: dict) -> int | None:
    offers = ld.get("offers")
    if isinstance(offers, list):
        offers = offers[0] if offers else None
    for v in ((offers or {}).get("price") if isinstance(offers, dict) else None, ld.get("price")):
        p = parse_int(v) if v is not None else None
        if p and 10_000 <= p <= 20_000_000:
            return p
    return None


IMG_RX = re.compile(r"https?:[^\s\"'<>()]+?\.(?:jpe?g|webp|png)(?:\?[^\s\"'<>)]*)?", re.I)
BAD_IMG = re.compile(r"logo|icon|marker|whatsapp|flag|banner|sprite|avatar|placeholder|blank|loading|"
                     r"certificad|etiqueta|energ|qr|favicon|cookie|watermark|/flags?/|sello", re.I)


def _unwrap_img(u: str) -> str:
    u = htmllib.unescape(u)
    q = parse_qs(urlparse(u).query)
    if "image" in q and q["image"][0].startswith("http"):  # image2.php?image=...
        u = q["image"][0]
    return u


def _norm_img(u: str) -> str:
    u = re.sub(r"-\d{2,4}x\d{2,4}(?=\.\w+$)", "", u.split("?")[0])  # tamaños de WordPress
    u = re.sub(r"/thumb/\d+_\d+/", "/", u)  # miniaturas de Inmoweb
    u = re.sub(r"(/\d+-\d+)s(\.jpe?g)$", r"\1\2", u)  # miniaturas de Inmovilla (35-1s.jpg)
    return u.replace("://www.forocasas.com/", "://www.directopiso.com/")


def photos(html: str, soup: BeautifulSoup, base_url: str, og_image: str | None, rule: str) -> list[str]:
    seen, out = set(), []

    def add(u: str):
        u = _norm_img(_unwrap_img(urljoin(base_url, u)))
        if u in seen or BAD_IMG.search(os.path.basename(urlparse(u).path)):
            return
        seen.add(u)
        out.append(u)

    cands = [_unwrap_img(m.group(0).replace("\\/", "/")) for m in IMG_RX.finditer(html)]
    if og_image:
        og = _norm_img(_unwrap_img(urljoin(base_url, og_image)))
        p = urlparse(og).path
        if rule == "prefix":  # Inmovirtual: 7982815429_170.jpg -> prefijo "7982815429_"
            key = os.path.basename(p).split("_")[0] + "_"
            add(og)
            for c in cands:
                if os.path.basename(urlparse(c).path).startswith(key) and "/fotos/inmuebles/" in c:
                    add(c)
            return out[:30]
        if rule == "dir":  # la carpeta de la foto principal es exclusiva del inmueble
            d = os.path.dirname(p)
            if IMG_RX.match(og):
                add(og)
            for c in cands:
                if os.path.dirname(urlparse(_norm_img(c)).path) == d:
                    add(c)
            if len(out) > 1:
                return out[:30]
    # galería: imágenes dentro de contenedores típicos de sliders
    for el in soup.select("[class*=galer], [class*=gallery], [class*=slider], [class*=carousel], [class*=swiper], "
                          "[class*=fotorama], [class*=lightbox], [id*=gallery], [id*=slider], [class*=foto]"):
        for tag in el.find_all(["img", "a", "source"]):
            for attr in ("data-src", "data-lazy-src", "data-original", "src", "href", "data-full", "data-large_image"):
                v = tag.get(attr)
                if v and IMG_RX.match(urljoin(base_url, v)):
                    add(v)
                    break
    if og_image and not out:
        add(og_image)
    return out[:30]


def _coords(html: str) -> list[tuple[float, float]]:
    out = []
    for a, b in re.findall(r"(4[01]\.\d{4,})\s*[,'\"\]\s]+\s*(-[34]\.\d{4,})", html):
        la, lo = float(a), float(b)
        if SEGOVIA_BBOX[0] <= la <= SEGOVIA_BBOX[1] and SEGOVIA_BBOX[2] <= lo <= SEGOVIA_BBOX[3]:
            if all(abs(la - x) > 1e-4 or abs(lo - y) > 1e-4 for x, y in out):
                out.append((la, lo))
    return out


def _main_text(text: str, title: str | None) -> str:
    start = 0
    if title:
        key = re.sub(r"\s+", " ", title)[:40]
        i = text.find(key)
        if i < 0:
            i = text.lower().find(key.lower())
        if i >= 0:
            start = i
    m = SIMILAR_MARKERS.search(text, start + 400)
    end = m.start() if m else len(text)
    return text[start:end]


def features(text: str) -> list[str]:
    out = []
    for k, (pos, neg) in FEATURES.items():
        if re.search(pos, text, re.I) and not (neg and re.search(neg, text, re.I)):
            out.append(k)
    return out


def condition(*texts: str | None) -> str | None:
    for key, rx in CONDITION:
        for t in texts:
            if t and re.search(rx, t, re.I):
                return key
    return None


COND_LABEL = re.compile(
    r"(?:est\.?\s*general|estado(?: de conservaci[óo]n| del inmueble)?|conservaci[óo]n|situaci[óo]n|tipo de obra)"
    r"\s*:?\s*(obra nueva|a estrenar|nuev[oa]\b|buen estado|muy buen estado|excelente|reformad[oa]|a reformar|"
    r"para reformar|a rehabilitar|para rehabilitar|segunda mano|2da\.? mano|regular|ruina)", re.I)


def labeled_condition(text: str) -> str | None:
    m = COND_LABEL.search(text)
    if not m:
        return None
    v = m.group(1).lower()
    if v in ("obra nueva", "a estrenar") or v.startswith("nuev"):
        return "obra_nueva"
    if "reformar" in v or "rehabilitar" in v or v in ("regular", "ruina"):
        return "a_reformar"
    return "buen_estado"


def extract_detail(html: str, url: str, photo_rule: str = "gallery", title_pref: str = "h1") -> dict:
    soup = BeautifulSoup(html, "html.parser")
    og_title = _meta(soup, "og:title")
    og_desc = _meta(soup, "og:description") or _meta(soup, "description")
    og_image = _meta(soup, "og:image:secure_url") or _meta(soup, "og:image")
    ld = _ldjson_listing(soup)
    h1s = [re.sub(r"\s+", " ", h.get_text(" ")).strip() for h in soup.find_all("h1")]
    h1s = [h for h in h1s if len(h) > 8 and not re.fullmatch(r"(contacto|inicio|menu)", h, re.I)]
    h1 = next((h for h in h1s if classify_type(h) or re.search(r"venta|vende", h, re.I)), h1s[0] if h1s else None)
    if title_pref == "og" and og_title:  # webs con un h1 de reclamo igual en todas las fichas
        h1 = og_title
    pics = photos(html, soup, url, og_image, photo_rule)
    coords = _coords(html)
    text = _clean_text(soup)
    main = _main_text(text, h1 or og_title)
    head = main[:1500]  # bloque de cabecera/ficha técnica

    price = (_ld_price(ld) or first_price(og_title)
             or _first([r"precio\s*(?:de venta)?\s*:?\s*(\d{1,3}(?:\.\d{3})+|\d{4,7})\s?€"], main,
                       lambda x: (lambda v: v if v and 10_000 <= v <= 20_000_000 else None)(parse_int(x)))
             or first_price(head) or first_price(og_desc))
    # primero "Etiqueta: valor" en toda la ficha; luego "valor etiqueta" en la cabecera
    chain = CHAIN.search(head)
    if chain:
        rooms, baths = _small(chain.group(1)), _small(chain.group(2))
    else:
        rooms = (_first(ROOMS[:1], main, _small) or _first(ROOMS[1:], head, _small)
                 or _first(ROOMS, og_desc or "", _small) or _first(ROOMS[1:], main, _small))
        baths = (_first(BATHS[:1], main, _small) or _first(BATHS[1:], head, _small)
                 or _first(BATHS, og_desc or "", _small) or _first(BATHS[1:], main, _small))
    built = _first(BUILT, main, parse_area)
    useful = _first(USEFUL, main, parse_area)
    area = built or useful or _first(ANY_AREA, head, parse_area) or _first(ANY_AREA, og_desc or "", parse_area)
    plot = _first(PLOT, main, parse_area)
    floor = _first(FLOOR, head, lambda x: x.strip().lower())
    desc = og_desc or ""
    # la meta descripción suele venir truncada: si en el texto hay un bloque que empieza igual, usarlo entero
    key = re.sub(r"\s+", " ", desc)[:40]
    i = main.find(key) if len(key) >= 25 else -1
    if i >= 0:
        j = SIMILAR_MARKERS.search(main, i + len(key))
        desc = main[i: min(j.start() if j else len(main), i + 2500)]
    elif len(desc) < 80:  # sin meta descripción útil: el texto que sigue al título
        desc = main[len(h1 or og_title or ""):][:2500].strip()
    return {
        "title": h1 or og_title,
        "og_title": og_title,
        "description": desc[:2500] if desc else None,
        "price": price,
        "rooms": rooms,
        "baths": baths,
        "area": area,
        "areaUseful": useful,
        "plot": plot,
        "floor": floor,
        "features": features(main),
        "condition": labeled_condition(main) or condition(h1, og_title, desc),
        "photos": pics,
        "coords": coords,
        "main": main,
    }
