"""Escaneo diario: inmobiliarias locales + alertas de portales -> data/catalog.json

Uso:  python -m pisos.main --data ../data [--only segohouse,ambito] [--no-email] [--limit 20]"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import re
import sys
import time
import traceback
from concurrent.futures import ThreadPoolExecutor
from urllib.parse import urlparse

from .agencies import ADAPTERS, Candidate
from .catalog import group_duplicates, merge
from .extract import classify_type, extract_detail, is_rental
from .geo import SEGOVIA, Gazetteer, haversine_km
from .net import Net

HERE = os.path.dirname(os.path.abspath(__file__))
SKIP_DAYS = 30        # no volver a mirar fichas descartadas (alquiler, garaje...) durante este tiempo
DETAIL_REFRESH = 6    # con precio en el listado, la ficha completa se relee cada N días
OP_LABEL = re.compile(r"(?:tipo\s*(?:de\s*)?operaci[óo]n|estado de la propiedad|operaci[óo]n)\s*:?\s*"
                      r"(alquiler|alquiler de temporada|traspaso|venta)", re.I)

ASK_PRICE = re.compile(r"(precio\s+)?a\s+consultar|\bconsultar\b|precio a convenir|sin precio", re.I)

GAZ: Gazetteer | None = None


def days_between(a: str, b: str) -> int:
    return (dt.date.fromisoformat(b) - dt.date.fromisoformat(a)).days


def locate(names: list[str], texts: list[str | None], coords: list[tuple[float, float]] | None = None) -> dict | None:
    gaz = GAZ
    found = [(n, gaz.exact(n)) for n in names if n]
    found = [(n, e) for n, e in found if e]
    entry = None
    for i, (_, e) in enumerate(found):
        # una zona solo vale si está cerca del municipio indicado después (evita homónimos);
        # "Segovia" no cuenta como restricción porque muchas veces es la provincia
        if all(haversine_km((e["lat"], e["lon"]), (m["lat"], m["lon"])) < 10
               for _, m in found[i + 1:] if m["name"] != "Segovia"):
            entry = e
            break
    if entry is None:
        entry = gaz.locate([], texts)
    if entry is None:
        return None
    if entry["kind"] == "municipio":
        # si el título nombra un núcleo o barrio de ese municipio, es más preciso
        for t in texts[:2]:
            s = gaz.scan(t)
            if s and s["kind"] != "municipio" and haversine_km((s["lat"], s["lon"]), (entry["lat"], entry["lon"])) < 10:
                entry = s
                break
    lat, lon, geo = entry["lat"], entry["lon"], "lugar"
    near = [c for c in (coords or []) if haversine_km(c, (lat, lon)) < 8 and gaz.inside(*c)]
    if len(near) == 1:
        (lat, lon), geo = near[0], "aprox"
    muni = entry["name"]
    if entry["kind"] != "municipio":
        best = min(((haversine_km((m["lat"], m["lon"]), (entry["lat"], entry["lon"])), m["name"])
                    for m in gaz.by_norm.values() if m["kind"] == "municipio"), default=(99, None))
        muni = best[1] if best[0] < 8 else None
    return {"place": entry["name"], "municipio": muni, "lat": round(lat, 5), "lon": round(lon, 5), "geo": geo,
            "km": round(haversine_km((lat, lon), SEGOVIA), 1)}


def fix_locations(listings: list[dict], coord_sources: set[str]) -> int:
    """Devuelve al centro de su pueblo/barrio los anuncios cuyo punto no es suyo: webs que ponen la
    oficina de la inmobiliaria en el mapa, o un mismo punto repetido en 3 o más anuncios."""
    seen: dict[tuple, int] = {}
    for l in listings:
        if l.get("geo") in ("exacta", "aprox"):
            k = (l["src"], l["lat"], l["lon"])
            seen[k] = seen.get(k, 0) + 1
    fixed = 0
    for l in listings:
        if l.get("geo") == "calle":  # se recalcula en cada escaneo
            l.pop("street", None)
        elif l.get("geo") not in ("exacta", "aprox"):
            continue
        elif l["src"] in coord_sources and seen[(l["src"], l["lat"], l["lon"])] < 3:
            l["geo"] = "aprox"
            continue
        e = GAZ.exact(l.get("place"))
        if e:
            l["lat"], l["lon"], l["geo"] = e["lat"], e["lon"], "lugar"
            l["km"] = round(haversine_km((e["lat"], e["lon"]), SEGOVIA), 1)
            fixed += 1
    return fixed


def _clean_desc(s: str | None) -> str | None:
    if not s:
        return None
    s = re.sub(r"[ \t]+", " ", s).strip()
    return s[:1600] + ("…" if len(s) > 1600 else "")


def scan_agency(src: dict, prev_by_id: dict, cache: dict, today: str, limit: int | None) -> tuple[list[dict], dict]:
    net = Net(delay=src.get("delay", 1.2))
    stat = {"id": src["id"], "name": src["name"], "kind": "agencia", "web": src.get("web"), "ok": False,
            "count": 0, "error": None}
    t0 = time.time()
    cands: list[Candidate] = []
    for attempt in range(2):  # un fallo puntual de la web no debe dejar la fuente sin leer ese día
        try:
            cands = ADAPTERS[src["kind"]](net, src)
            stat["error"] = None
            break
        except Exception as e:
            stat["error"] = f"{type(e).__name__}: {str(e)[:150]}"
            if attempt == 0:
                time.sleep(30)
    if stat["error"]:
        return [], stat
    out, fetched, failed, skipped, outside = [], 0, 0, 0, 0
    redirected: list[dict | None] = []
    for c in cands:
        lid = f"{src['id']}:{c.key}"
        if c.data is not None:  # la API ya trae el anuncio completo
            l = _from_api(src, c, lid)
            if l == "fuera":
                outside += 1
            elif l is None:
                skipped += 1
            else:
                out.append(l)
            continue
        t = classify_type(c.type_hint, c.title)
        if t == "excluido" or is_rental(c.type_hint, c.title):
            skipped += 1
            continue
        ce = cache.get(c.url, {})
        if ce.get("skip") and days_between(ce["checked"], today) < SKIP_DAYS:
            skipped += 1
            continue
        prevl = prev_by_id.get(lid)
        # ahorro: si la tarjeta del listado muestra el mismo precio que ya teníamos, no hace falta releer la
        # ficha cada día. Si el precio de la tarjeta cambia (o no lo hay) se relee la ficha, que es la que manda.
        if (prevl and c.price and c.price == prevl.get("price") and ce.get("detail")
                and days_between(ce["detail"], today) < DETAIL_REFRESH):
            l = {k: v for k, v in prevl.items() if k not in ("firstSeen", "lastSeen", "prices", "active", "removedAt", "group")}
            l["price"] = c.price
            out.append(l)
            continue
        if limit is not None and fetched >= limit:
            if prevl:
                out.append({k: v for k, v in prevl.items() if k not in ("firstSeen", "lastSeen", "prices", "active", "removedAt", "group")})
            continue
        r = net.get(c.url)
        fetched += 1
        if (r is None or r.status_code >= 500) and c.card:
            # la web no deja abrir la ficha: se usa lo que muestra la tarjeta del listado
            out.append(_from_card(src, c, lid))
            cache[c.url] = {"checked": today, "card": today}
            continue
        if r is None or r.status_code >= 500 or r.status_code == 429:
            failed += 1
            if prevl:  # fallo puntual: no darlo por retirado
                out.append({k: v for k, v in prevl.items() if k not in ("firstSeen", "lastSeen", "prices", "active", "removedAt", "group")})
            continue
        if r.status_code != 200:
            continue  # 404/410: retirado
        if r.history and c.key not in (r.url or "") and urlparse(r.url).path.rstrip("/") != urlparse(c.url).path.rstrip("/"):
            # la ficha redirige a otra página (portada, listado): retirado... salvo que la web nos esté
            # bloqueando y redirija TODAS las fichas (se comprueba al final)
            redirected.append(prevl)
            continue
        try:
            d = extract_detail(r.text, r.url or c.url, src.get("photos", "gallery"), src.get("title", "h1"))
        except Exception:
            failed += 1
            continue
        op = OP_LABEL.search(d["main"][:3000])
        typ = classify_type(d["title"], d["og_title"], c.type_hint, c.title)
        if typ == "excluido" or is_rental(d["title"], d["og_title"]) or (op and op.group(1).lower() != "venta"):
            cache[c.url] = {"checked": today, "skip": "no-venta-vivienda"}
            skipped += 1
            continue
        # El precio sale SOLO de la ficha. Si la ficha dice "a consultar", el anuncio se guarda sin precio.
        price = d["price"]
        if not price and not ASK_PRICE.search(d["og_title"] or "") and not ASK_PRICE.search(d["main"][:800]):
            skipped += 1  # no se ha podido leer el precio: mejor no publicar un dato dudoso
            continue
        texts = [d["title"], d["og_title"], c.title, d["description"]]
        loc = locate(title_names(d["title"]) + title_names(d["og_title"]) + c.names + _label_places(d["main"]),
                     texts, d["coords"] if src.get("coords") else None)
        if loc is None or (loc["place"] == "Segovia" and GAZ.other_province(d["title"], d["og_title"])):
            if GAZ.other_province(d["title"], d["og_title"], d["description"]):
                cache[c.url] = {"checked": today, "skip": "fuera-de-provincia"}
                outside += 1
                continue
        cache[c.url] = {"checked": today, "detail": today}
        if src.get("area_rx"):  # superficie en una posición fija propia de esa web
            am = re.search(src["area_rx"], d["main"][:800])
            if am and 15 <= int(am.group(1)) <= 5000:
                d["area"] = int(am.group(1))
        if d["areaUseful"] and d["area"] and d["areaUseful"] > d["area"] * 1.3:
            d["areaUseful"] = None  # útiles muy por encima de construidos: dato mal leído
        l = {
            "id": lid, "src": src["id"], "srcName": src["name"], "srcKind": "agencia", "url": c.url,
            "title": _title(d, typ, loc), "type": typ, "price": price,
            "rooms": d["rooms"], "baths": d["baths"], "area": d["area"], "areaUseful": d["areaUseful"],
            "plot": d["plot"], "floor": d["floor"], "features": d["features"], "condition": d["condition"],
            "photos": d["photos"][:20], "desc": _clean_desc(d["description"]),
        }
        l.update(loc or {"place": None, "municipio": None, "lat": None, "lon": None, "geo": None, "km": None})
        out.append(l)
    stat.update(ok=True, count=len(out), found=len(cands), fetched=fetched, failed=failed, skipped=skipped,
                outside=outside, secs=round(time.time() - t0), requests=net.requests)
    stat["redirected"] = len(redirected)
    if cands and fetched and failed > fetched * 0.5:
        stat["ok"] = False  # demasiados fallos: no marcar como retirados los que no se han podido leer
        stat["error"] = f"{failed} de {fetched} fichas fallaron"
    if fetched and len(redirected) >= max(5, fetched * 0.4):
        # demasiadas fichas redirigidas a la vez: casi seguro un bloqueo temporal, no ventas reales
        stat["ok"] = False
        stat["error"] = f"la web redirigió {len(redirected)} de {fetched} fichas (posible bloqueo temporal)"
        out += [{k: v for k, v in p.items() if k not in ("firstSeen", "lastSeen", "prices", "active", "removedAt", "group")}
                for p in redirected if p]
        stat["count"] = len(out)
    return out, stat


def title_names(t: str | None) -> list[str]:
    """'Venta Piso en Casco Antiguo, Segovia. 395.000 €' -> ['Casco Antiguo', 'Segovia'] (zona, municipio)."""
    if not t:
        return []
    t = re.sub(r"\d{1,3}(?:\.\d{3})+\s*(?:€|&euro;)|\bver mapa\b", " ", t, flags=re.I)
    m = list(re.finditer(r"\ben\s+(?!venta\b)", t, re.I))
    if not m:
        return []
    tail = t[m[-1].end():]
    tail = re.split(r"\s+(?:de|con)\s+\d|\s*[|–]\s*|\s+-\s+", tail)[0]
    parts = [re.sub(r"\(\s*segovia\s*\)|[.,;:]+$", "", p, flags=re.I).strip() for p in re.split(r"[,/]", tail)]
    return [p for p in parts if 2 < len(p) < 50 and not re.fullmatch(r"venta|segovia provincia", p, re.I)]


def _from_api(src: dict, c: Candidate, lid: str):
    """Anuncio que llega ya estructurado (API JSON). Devuelve el anuncio, None si no es vivienda en
    venta o "fuera" si está fuera de la provincia."""
    from .extract import condition as _cond, features as _feats
    d = c.data
    title = d.get("title") or ""
    typ = classify_type(title) or d.get("type")
    if d.get("excluded") and typ == "excluido":
        return None
    if typ in (None, "excluido") and d.get("excluded"):
        return None
    if typ == "excluido" or is_rental(title):
        return None
    desc = d.get("desc") or ""
    if classify_type(desc[:120]) == "excluido":
        return None  # "VENTA DE EDIFICIO…", "Se vende local…": el tipo de la API no basta
    loc = locate(title_names(title) + c.names, [title, desc])
    if loc is None and GAZ.other_province(title, desc):
        return "fuera"
    feats = _feats(desc)
    if d.get("garage") and "garaje" not in feats:
        feats.append("garaje")
    if d.get("storage") and "trastero" not in feats:
        feats.append("trastero")
    t = title if title and not title.isupper() else f"{TYPE_NAMES.get(typ, 'Vivienda')} en {loc['place'] if loc else 'Segovia'}"
    l = {"id": lid, "src": src["id"], "srcName": src["name"], "srcKind": "agencia", "url": c.url,
         "title": t[:120], "type": typ, "price": d.get("price"), "rooms": d.get("rooms"), "baths": d.get("baths"),
         "area": d.get("area"), "areaUseful": d.get("areaUseful"), "plot": None,
         "floor": (str(d["floor"]).lower() if d.get("floor") else None), "features": feats,
         "condition": _cond(title, desc), "photos": d.get("photos") or [], "desc": _clean_desc(desc)}
    l.update(loc or {"place": None, "municipio": None, "lat": None, "lon": None, "geo": None, "km": None})
    return l


def _from_card(src: dict, c: Candidate, lid: str) -> dict:
    cd = c.card
    typ = classify_type(c.type_hint, cd.get("title"))
    loc = locate(c.names, [cd.get("title")])
    photo = cd.get("photo")
    if photo:
        from .extract import _norm_img, _unwrap_img
        photo = _norm_img(_unwrap_img(photo))
    l = {"id": lid, "src": src["id"], "srcName": src["name"], "srcKind": "agencia", "url": c.url,
         "title": f"{TYPE_NAMES.get(typ, 'Vivienda')} en {loc['place'] if loc else 'Segovia'}", "type": typ,
         "price": cd.get("price"), "rooms": cd.get("rooms"), "baths": cd.get("baths"), "area": cd.get("area"),
         "areaUseful": None, "plot": cd.get("plot"), "floor": None, "features": [], "condition": None,
         "photos": [photo] if photo else [], "desc": None}
    l.update(loc or {"place": None, "municipio": None, "lat": None, "lon": None, "geo": None, "km": None})
    return l


PLACE_LABEL = re.compile(r"(?:poblaci[óo]n|localidad|municipio|ciudad)\s*:\s*([A-ZÁÉÍÓÚÑ][\wáéíóúñü' ()-]{2,40}?)"
                         r"(?=\s+(?:[A-ZÁÉÍÓÚ][a-záéíóú]+\s*:|C[óo]digo|Zona|Provincia|Pa[ií]s|$))")


def _label_places(main: str) -> list[str]:
    return [m.group(1).strip() for m in PLACE_LABEL.finditer(main[:4000])][:2]


TYPE_NAMES = {"piso": "Piso", "atico": "Ático", "duplex": "Dúplex", "estudio": "Estudio", "chalet": "Chalet",
              "adosado": "Adosado", "casa": "Casa", None: "Vivienda"}


def _title(d: dict, typ: str | None, loc: dict | None) -> str:
    t = (d["title"] or d["og_title"] or "").strip()
    t = re.sub(r"\s*[|–-]\s*[^|–-]*(inmobiliaria|realty|house|segovia)\s*$", "", t, flags=re.I)
    t = re.sub(r"\s*\bver mapa\b\s*|\s*\.?\s*\d{1,3}(?:\.\d{3})+\s*€\s*$", "", t, flags=re.I)
    t = re.sub(r"\s+", " ", t)
    if not t or len(t) > 90 or t.isupper():
        t = f"{TYPE_NAMES.get(typ, 'Vivienda')} en {loc['place'] if loc else 'Segovia'}"
    return t


def email_listings(recs: list[dict]) -> tuple[list[dict], int]:
    out, outside = [], 0
    for r in recs:
        title = r.get("title")
        typ = classify_type(title, r.get("snippet"))
        if typ == "excluido":
            continue
        loc = locate(title_names(title), [title, r.get("snippet")])
        if loc is None and GAZ.other_province(title, r.get("snippet")):
            outside += 1
            continue
        l = {"id": f"{r['src']}:{r['key']}", "src": r["src"], "srcName": r["srcName"], "srcKind": "portal",
             "url": r["url"], "title": (title or f"{TYPE_NAMES.get(typ, 'Vivienda')} en {loc['place'] if loc else 'Segovia'}")[:120],
             "type": typ, "price": r.get("price"), "rooms": r.get("rooms"), "baths": r.get("baths"),
             "area": r.get("area"), "areaUseful": None, "plot": None, "floor": r.get("floor"),
             "features": [], "condition": None, "photos": r.get("photos") or [], "desc": None, "_seen": r["_seen"]}
        l.update(loc or {"place": None, "municipio": None, "lat": None, "lon": None, "geo": None, "km": None})
        out.append(l)
    return out, outside


def failed_sources(prev: dict) -> set[str]:
    return {s["id"] for s in prev.get("sources", []) if not s.get("ok") and s.get("kind") == "agencia"}


def load_json(path: str, default):
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except (FileNotFoundError, json.JSONDecodeError):
        return default


def main(argv=None):
    global GAZ
    ap = argparse.ArgumentParser()
    ap.add_argument("--data", default=os.path.join(HERE, "..", "..", "data"))
    ap.add_argument("--sources", default=os.path.join(HERE, "..", "sources.json"))
    ap.add_argument("--only", help="ids de fuentes separados por comas")
    ap.add_argument("--no-email", action="store_true")
    ap.add_argument("--limit", type=int, help="máximo de fichas a descargar por fuente (pruebas)")
    ap.add_argument("--today", default=dt.date.today().isoformat())
    ap.add_argument("--only-failed", action="store_true", help="repesca: releer solo las webs que fallaron en el último escaneo")
    ap.add_argument("--no-geocode", action="store_true", help="no buscar calles en Nominatim")
    ap.add_argument("--no-audit", action="store_true", help="no auditar la muestra diaria de precios")
    a = ap.parse_args(argv)
    os.makedirs(a.data, exist_ok=True)
    GAZ = Gazetteer()
    sources = [s for s in load_json(a.sources, []) if s.get("enabled", True)]
    if a.only:
        keep = set(a.only.split(","))
        sources = [s for s in sources if s["id"] in keep]
    cat_path, cache_path = os.path.join(a.data, "catalog.json"), os.path.join(a.data, "cache.json")
    prev = load_json(cat_path, {"listings": []})
    cache = load_json(cache_path, {})
    prev_by_id = {l["id"]: l for l in prev.get("listings", [])}
    if a.only_failed:
        bad = failed_sources(prev)
        sources = [s for s in sources if s["id"] in bad]
        if not sources:
            print("Repesca: todas las webs se leyeron bien, no hay nada que hacer")
            return
        print("Repesca de:", ", ".join(s["name"] for s in sources), flush=True)
        a.only, a.no_email, a.no_audit = ",".join(s["id"] for s in sources), True, True

    fresh, stats = [], []
    with ThreadPoolExecutor(max_workers=6) as ex:
        futs = [ex.submit(scan_agency, s, prev_by_id, cache, a.today, a.limit) for s in sources]
        for f in futs:
            try:
                ls, st = f.result()
            except Exception:
                traceback.print_exc()
                continue
            fresh += ls
            stats.append(st)
            print(f"[{st['id']}] ok={st['ok']} anuncios={st['count']} "
                  + " ".join(f"{k}={st[k]}" for k in ("found", "fetched", "failed", "skipped", "outside", "secs") if k in st)
                  + (f" error={st['error']}" if st.get("error") else ""), flush=True)

    from . import emails
    if not a.no_email and emails.gmail_configured():
        st = {"id": "email", "name": "Alertas de portales", "kind": "portal", "ok": False, "count": 0, "error": None}
        try:
            recs, est = emails.scan_emails()
            ls, outside = email_listings(recs)
            fresh += ls
            st.update(ok=True, count=len(ls), outside=outside, **est)
        except Exception as e:
            st["error"] = f"{type(e).__name__}: {str(e)[:150]}"
        stats.append(st)
        print(f"[email] ok={st['ok']} anuncios={st['count']} " + " ".join(f"{k}={st[k]}" for k in ("emails", "emailsSinAnuncios", "outside") if k in st)
              + (f" error={st['error']}" if st.get("error") else ""), flush=True)
    elif not a.no_email:
        stats.append({"id": "email", "name": "Alertas de portales", "kind": "portal", "ok": False, "count": 0,
                      "error": "Gmail sin configurar"})

    ok_sources = {s["id"] for s in stats if s["ok"]}
    if a.only:  # en pruebas parciales no se tocan las demás fuentes
        fresh += [dict(l) for l in prev.get("listings", []) if l["src"] not in {s["id"] for s in sources}
                  and l.get("srcKind") == "agencia" and l.get("active", True)]
    listings = merge(prev, fresh, ok_sources, a.today)

    moved = fix_locations(listings, {s["id"] for s in load_json(a.sources, []) if s.get("coords")})
    print(f"[ubicación] corregidas={moved}", flush=True)

    # ubicación por calle (Nominatim, con caché), antes de buscar duplicados porque usan la distancia
    if not a.no_geocode:
        from .geocode import Geocoder
        gc = Geocoder(GAZ, cache, a.today)
        refined = sum(gc.refine(l) for l in listings if l.get("active", True))
        print(f"[geocodificación] con calle={sum(1 for l in listings if l.get('geo') == 'calle')} "
              f"nuevas_hoy={refined} consultas={gc.new}", flush=True)

    from .around import Around
    ar = Around()
    for l in listings:
        ar.add(l)

    group_duplicates(listings)
    listings.sort(key=lambda l: (l.get("firstSeen", ""), l.get("price") or 0), reverse=True)
    # fuentes que no han corrido hoy: conservar su último estado
    seen_ids = {s["id"] for s in stats}
    for s in prev.get("sources", []):
        if s["id"] not in seen_ids:
            stats.append(s)

    from .quality import audit, health
    history, alerts = health(stats, prev, a.today)
    for al in alerts:
        print(f"[aviso] {al['name']}: {al['msg']}", flush=True)
    audit_info = prev.get("audit")
    if not a.no_audit:
        audit_info = audit([l for l in listings if l["src"] in ok_sources], a.today)
        print(f"[auditoría] revisadas={audit_info['checked']} dudosas={len(audit_info['doubtful'])}", flush=True)
        for d in audit_info["doubtful"]:
            print(f"   dudosa {d['id']}: {d['msg']}", flush=True)
    catalog = {"version": 1, "generated": dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds"),
               "today": a.today, "sources": stats, "alerts": alerts, "sourceHistory": history,
               "audit": audit_info, "listings": listings}
    with open(cat_path, "w", encoding="utf-8") as f:
        json.dump(catalog, f, ensure_ascii=False, separators=(",", ":"))
    # caché: olvidar entradas viejas
    cache = {u: v for u, v in cache.items() if days_between(v.get("checked", a.today), a.today) < 60}
    with open(cache_path, "w", encoding="utf-8") as f:
        json.dump(cache, f, ensure_ascii=False, separators=(",", ":"))
    act = [l for l in listings if l.get("active", True)]
    new = [l for l in act if l.get("firstSeen") == a.today]
    print(f"TOTAL activos={len(act)} nuevos_hoy={len(new)} retirados={len(listings) - len(act)} "
          f"grupos_duplicados={len({l['group'] for l in act if l.get('group')})} "
          f"sin_ubicacion={sum(1 for l in act if l.get('lat') is None)} "
          f"tamaño={os.path.getsize(cat_path) // 1024} KB")
    if not any(s["ok"] for s in stats) and not a.only_failed:
        sys.exit("Ninguna fuente ha funcionado")


if __name__ == "__main__":
    main()
