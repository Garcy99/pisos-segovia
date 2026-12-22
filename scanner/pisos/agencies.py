"""Adaptadores que obtienen la lista de fichas (URL + pistas) de cada inmobiliaria.

Tipos de adaptador (campo "kind" en sources.json):
  inmovirtual         CRM Inmovirtual moderno: POST /recursos/function.php (opt=1) paginado
  inmovirtual_iframe  CRM Inmovirtual antiguo: buscador.php dentro de un iframe, paginado por formulario
  sitemap             sitemap.xml (Inmovilla, WordPress, Inmoweb...)
  crawl               páginas de listado HTML con paginación /page/N/
"""
from __future__ import annotations

import json
import re
from dataclasses import dataclass, field
from urllib.parse import urljoin, urlparse

from bs4 import BeautifulSoup

from .extract import classify_type
from .net import Net


@dataclass
class Candidate:
    url: str
    key: str
    title: str | None = None       # título de la tarjeta del listado
    price: int | None = None       # precio de la tarjeta (si lo hay)
    names: list[str] = field(default_factory=list)  # pistas de ubicación (zona, municipio)
    type_hint: str | None = None   # texto con el tipo (segmento de URL...)
    card: dict | None = None       # datos de la tarjeta, por si la ficha no se puede abrir
    data: dict | None = None       # anuncio completo ya leído de una API (no hace falta abrir la ficha)


def _price(text: str | None) -> int | None:
    m = re.search(r"(\d{1,3}(?:\.\d{3})+)\s?€", text or "")
    return int(m.group(1).replace(".", "")) if m else None


def _slug_words(s: str) -> str:
    return s.replace("-", " ").strip()


# ---------------------------------------------------------------- Inmovirtual moderno

def inmovirtual(net: Net, src: dict) -> list[Candidate]:
    base, cli = src["base"].rstrip("/"), src["client"]
    data = dict(cod_cliente=cli, opt=1, EstBus=1, cod_tipo="", CodProvincia="0;", cod_zonas="", cod_operacion="0",
                num_referencia="", cod_dormitorios=0, cod_precio="0-0", ascensor=0, piscina=0, jardin=0, terraza=0,
                garaje=0, trastero=0, cod_idioma=1, SoloOfertas=0, SoloDestacados=0, OrdenarPor=0, IdioPag=1,
                TipoLis=1, MuestraLisMap=0, LisMin=0, cod_banios=0, IxF=3, FxP=3, Dormi_Despacho=1, Favorito=0,
                cod_rentabilidad=0)
    out: dict[str, Candidate] = {}
    rx = re.compile(r"/venta-comprar/([^/]+)/[^/]+/([^/]+)/([^/]+)/[^\"']*?-([A-Z]{1,5}\d+)\.html", re.I)
    for page in range(1, 120):
        r = net.post(f"{base}/recursos/function.php", data=dict(data, pag=page),
                     headers={"X-Requested-With": "XMLHttpRequest"})
        if r is None or r.status_code != 200:
            break
        soup = BeautifulSoup(r.text.split("::separador::")[0], "html.parser")
        new = 0
        for a in soup.find_all("a", href=True):
            m = rx.search(a["href"])
            if not m:
                continue
            url = urljoin(base + "/", a["href"])
            key = m.group(4)
            if key in out:
                continue
            # subir hasta la tarjeta de ESTE anuncio: nunca a un bloque que contenga otros anuncios
            card = a
            for _ in range(8):
                parent = card.parent
                if parent is None:
                    break
                keys = {mm.group(4) for x in parent.find_all("a", href=True) if (mm := rx.search(x["href"]))}
                if len(keys) > 1:
                    break
                card = parent
                if "€" in card.get_text() and len(card.get_text()) > 80:
                    break
            text = re.sub(r"\s+", " ", card.get_text(" "))
            out[key] = Candidate(url=url, key=key, title=text[:200], price=_price(text),
                                 names=[_slug_words(m.group(3)), _slug_words(m.group(2))],
                                 type_hint=_slug_words(m.group(1)))
            new += 1
        if new == 0:
            break
    return list(out.values())


# ---------------------------------------------------------------- Inmovirtual antiguo (iframe)

def inmovirtual_iframe(net: Net, src: dict) -> list[Candidate]:
    url = src["url"]
    r = net.get(url)
    if r is None or r.status_code != 200:
        raise RuntimeError(f"buscador no disponible ({r.status_code if r is not None else 'sin respuesta'})")
    soup = BeautifulSoup(r.text, "html.parser")
    form = soup.find("form", id="form_busc")
    if form is None:
        raise RuntimeError("formulario del buscador no encontrado")
    data = {x["name"]: x.get("value", "") for x in form.find_all("input") if x.get("name")}
    for sel in form.find_all("select"):
        o = sel.find("option", selected=True) or sel.find("option")
        if sel.get("name"):
            data[sel["name"]] = o.get("value", "") if o else ""
    base = url.rsplit("/", 1)[0] + "/"
    out: dict[str, Candidate] = {}
    for page in range(1, 60):
        data.update(hd_buscar="S", hd_est_bus="1", hd_PaginaActual=str(page), hd_pagina=str(page))
        r = net.post(url, data=data)
        if r is None or r.status_code != 200:
            break
        new = 0
        page_soup = BeautifulSoup(r.text, "html.parser")
        for a in page_soup.find_all("a", href=re.compile(r"ficha1\.php\?ID=[\w-]+")):
            fid = re.search(r"ficha1\.php\?ID=([\w-]+)", a["href"]).group(1)
            key = fid.rsplit("-", 1)[-1]
            if key in out:
                continue
            slug = fid.rsplit("-", 1)[0]  # piso-venta-segovia-casco-antiguo
            parts = slug.split("-venta-", 1)
            if len(parts) != 2:
                continue  # alquiler u otras operaciones
            li = a.find_parent("li") or a.parent
            text = re.sub(r"\s+", " ", li.get_text(" ")).strip() if li else ""
            card = None
            # "Chalet Venta Roda De Eresma, Roda De Eresma REF.: 975 325.000 € 455m² 1982m² 4 5"
            cm = re.search(r"Venta\s+(.+?)\s+REF\.?:?\s*\S+\s+(\d{1,3}(?:\.\d{3})+)\s*€\s*(.*)$", text)
            if cm:
                nums = cm.group(3)
                areas = [int(x) for x in re.findall(r"(\d+)\s*m²", nums)]
                rest = re.sub(r"\d+\s*m²", " ", nums).split()
                ints = [int(x) for x in rest if x.isdigit()]
                img = next((i.get("src") for i in li.find_all("img") if i.get("src")), None)
                card = {"title": text[: cm.start(2)].split("REF")[0].strip(), "place": cm.group(1),
                        "price": int(cm.group(2).replace(".", "")), "area": areas[0] if areas else None,
                        "plot": areas[1] if len(areas) > 1 else None,
                        "rooms": ints[0] if len(ints) > 0 else None, "baths": ints[1] if len(ints) > 1 else None,
                        "photo": img}
            out[key] = Candidate(url=base + "ficha1.php?ID=" + fid, key=key,
                                 names=[p.strip() for p in (card["place"].split(",") if card else [])]
                                 + [_slug_words(parts[1])],
                                 type_hint=_slug_words(parts[0]), title=card["title"] if card else None,
                                 price=card["price"] if card else None, card=card)
            new += 1
        if new == 0:
            break
    return list(out.values())


# ---------------------------------------------------------------- sitemap

def _sitemap_urls(net: Net, url: str, depth: int = 0) -> list[str]:
    r = net.get(url)
    if r is None or r.status_code != 200:
        if depth == 0:
            raise RuntimeError(f"sitemap no disponible (HTTP {r.status_code if r is not None else 'sin respuesta'})")
        return []
    locs = re.findall(r"<loc>\s*([^<\s]+)\s*</loc>", r.text)
    out = []
    for loc in locs:
        loc = loc.replace("&amp;", "&")
        if depth < 2 and (loc.endswith(".xml") or "sitemap" in loc.rsplit("/", 1)[-1]):
            if re.search(src_skip_sitemaps, loc):
                continue
            out += _sitemap_urls(net, loc, depth + 1)
        else:
            out.append(loc)
    return out


src_skip_sitemaps = r"(post|page|category|tag|author|attachment|elementor|agent|agency|testimonial)[-_]?sitemap|sitemap[-_](post|page|category|tag|author)"


def sitemap(net: Net, src: dict) -> list[Candidate]:
    urls = _sitemap_urls(net, src["sitemap"])
    if not urls:
        raise RuntimeError("la web responde, pero sin la lista de anuncios (posible bloqueo)")
    rx = re.compile(src["detail"])
    names_rx = re.compile(src["names"]) if src.get("names") else None
    out: dict[str, Candidate] = {}
    for u in urls:
        m = rx.search(u)
        if not m:
            continue
        key = m.group(1) if m.groups() else urlparse(u).path.strip("/")
        if key in out:
            continue
        names, type_hint = [], None
        if names_rx:
            n = names_rx.search(u)
            if n:
                gd = n.groupdict()
                type_hint = _slug_words(gd.get("type") or "") or None
                names = [_slug_words(gd[k]) for k in ("zone", "town") if gd.get(k)]
        if type_hint is None:
            type_hint = _slug_words(urlparse(u).path.rsplit("/", 2)[-2] if u.endswith("/") else urlparse(u).path.rsplit("/", 1)[-1])
        out[key] = Candidate(url=u, key=key, names=names, type_hint=type_hint)
    return list(out.values())


# ---------------------------------------------------------------- listados HTML

def crawl(net: Net, src: dict) -> list[Candidate]:
    rx = re.compile(src["detail"])
    out: dict[str, Candidate] = {}
    pages = list(src.get("start", []))
    tpl = src.get("pages")
    n = 2
    while pages:
        url = pages.pop(0)
        r = net.get(url)
        if r is None or r.status_code != 200:
            if not out:
                raise RuntimeError(f"listado no disponible (HTTP {r.status_code if r is not None else 'sin respuesta'})")
            break
        html = r.text
        soup = BeautifulSoup(html, "html.parser")
        new = 0
        for a in soup.find_all("a", href=True):
            u = urljoin(url, a["href"]).split("#")[0]
            m = rx.search(u)
            if not m:
                continue
            key = m.group(1) if m.groups() else urlparse(u).path.strip("/")
            if key in out:
                continue
            out[key] = Candidate(url=u, key=key, title=re.sub(r"\s+", " ", a.get_text(" ")).strip()[:200] or None,
                                 type_hint=_slug_words(urlparse(u).path.strip("/").rsplit("/", 1)[-1]))
            new += 1
        if tpl and new and n <= src.get("max_pages", 40):
            pages.append(tpl.format(n=n))
            n += 1
    if not out:
        raise RuntimeError("no se encontraron fichas en el listado")
    return list(out.values())


# ---------------------------------------------------------------- Witei (API JSON)

WITEI_KINDS = {"piso": "piso", "ático": "atico", "atico": "atico", "dúplex": "duplex", "duplex": "duplex",
               "estudio": "estudio", "apartamento": "estudio", "casa / chalet": "casa", "chalet": "chalet",
               "adosado": "adosado", "pareado": "adosado", "casa": "casa", "casa rústica": "casa"}


def witei(net: Net, src: dict) -> list[Candidate]:
    """CRM Witei: /api/v1/houses/find/?selling=true devuelve los anuncios en JSON."""
    base = src["base"].rstrip("/")
    out: list[Candidate] = []
    url = f"{base}/api/v1/houses/find/?selling=true&page_size=50&page=1"
    for _ in range(40):
        r = net.get(url, headers={"Accept": "application/json"})
        if r is None or r.status_code != 200:
            if not out:
                raise RuntimeError(f"API no disponible (HTTP {r.status_code if r is not None else 'sin respuesta'})")
            break
        d = r.json()
        for h in d.get("results", []):
            if h.get("status") not in (None, "available") or not h.get("readonly_url"):
                continue
            kind = (h.get("kind") or "").lower()
            typ = WITEI_KINDS.get(kind)
            title = (h.get("title") or "").strip()
            price = h.get("selling_cost") if h.get("show_cost", True) else None
            out.append(Candidate(
                url=h["readonly_url"], key=str(h["id"]), title=title, price=price or None,
                type_hint=kind,
                data={"type": typ, "excluded": typ is None, "title": title, "price": price or None,
                      "rooms": h.get("bedrooms") or None, "baths": h.get("bathrooms") or None,
                      "area": h.get("area") or None, "areaUseful": h.get("area_util") or None,
                      "floor": (h.get("floor") or None), "desc": h.get("description") or "",
                      "photos": [p for p in (h.get("pictures") or []) if isinstance(p, str)][:20],
                      "garage": h.get("has_garage_included"), "storage": h.get("has_storage_room_included")}))
        url = (d.get("next") or "").replace("http://", "https://")
        if not url:
            break
    return out


# ---------------------------------------------------------------- Aliseda (inmuebles de bancos)

def aliseda(net: Net, src: dict) -> list[Candidate]:
    """Listado provincial de Aliseda: los anuncios van en un JSON dentro de la propia página. Solo se
    copian los datos de la vivienda (la página incluye también contactos de gestores: se ignoran)."""
    r = net.get(src["url"])
    if r is None or r.status_code != 200:
        raise RuntimeError(f"listado no disponible (HTTP {r.status_code if r is not None else 'sin respuesta'})")
    m = re.search(r'<script id="serverApp-state"[^>]*>(.*?)</script>', r.text, re.S)
    if not m:
        raise RuntimeError("la página ya no incluye los datos del listado")
    out = []
    for h in json.loads(m.group(1)).get("list-feature-state", {}).get("listResults", []):
        price, city = int(h.get("price") or 0), (h.get("address") or {}).get("Ciudad") or ""
        if price < 5000 or not h.get("id"):
            continue
        desc = h.get("Description") or ""
        typ = classify_type(desc[:80])
        out.append(Candidate(
            url=f"https://www.alisedainmobiliaria.com/inmueble/{h['id']}", key=str(h["id"]), names=[city],
            data={"type": typ, "excluded": typ in (None, "excluido"), "title": "", "price": price,
                  "rooms": h.get("Bedrooms") or None, "baths": h.get("Bathrooms") or None,
                  "area": h.get("ConstructedArea") or None, "areaUseful": h.get("UsableArea") or None,
                  "floor": None, "desc": desc,
                  "photos": [i["urlImage"] for i in (h.get("images") or []) if isinstance(i, dict) and i.get("urlImage")][:20]
                  or ([h["Imagen"]] if h.get("Imagen") else [])}))
    return out


ADAPTERS = {"aliseda": aliseda, "inmovirtual": inmovirtual, "inmovirtual_iframe": inmovirtual_iframe, "sitemap": sitemap, "crawl": crawl,
            "witei": witei}
