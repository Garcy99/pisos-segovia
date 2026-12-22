"""Fusión del escaneo de hoy con el catálogo anterior: fechas, historial de precios,
anuncios retirados y agrupación de duplicados (mismo piso en varias webs)."""
from __future__ import annotations

import datetime as dt
import re

from .geo import haversine_km

KEEP_REMOVED_DAYS = 30     # días que se mantiene un anuncio retirado (para avisar en favoritos)
PORTAL_STALE_DAYS = 60     # un anuncio de portal sin volver a aparecer en alertas se da por retirado


def _days(a: str, b: str) -> int:
    return (dt.date.fromisoformat(b) - dt.date.fromisoformat(a)).days


def merge(prev: dict | None, fresh: list[dict], ok_sources: set[str], today: str) -> list[dict]:
    prev_by_id = {l["id"]: l for l in (prev or {}).get("listings", [])}
    out: dict[str, dict] = {}
    for f in fresh:
        p = prev_by_id.get(f["id"])
        seen_on = f.pop("_seen", today)  # los portales traen la fecha del email
        if p:
            f["firstSeen"] = p["firstSeen"]
            prices = list(p.get("prices") or [])
            f["lastSeen"] = max(p.get("lastSeen", seen_on), seen_on)
            # conservar datos que hoy no han llegado (p. ej. el email trae menos datos que la ficha)
            # (en inmobiliarias la ficha manda: el precio nunca se hereda; "a consultar" es un dato válido)
            for k, v in p.items():
                if (k == "price" and f.get("srcKind") == "agencia") or k == "priceDoubt":
                    continue
                if f.get(k) in (None, [], "") and v not in (None, [], ""):
                    f[k] = v
        else:
            f["firstSeen"] = seen_on
            prices = []
            f["lastSeen"] = seen_on
        cur = f.get("price")
        if not cur:
            prices = []
        else:
            # puntos absurdos (más del doble o menos de la mitad) son errores de lectura antiguos
            prices = [pt for pt in prices if 0.5 <= pt[1] / cur <= 2.0]
            if not prices or prices[-1][1] != cur:
                prices.append([seen_on, cur])
        f["prices"] = prices[-20:]
        f["active"] = True
        f.pop("removedAt", None)
        if f["id"] in out:  # mismo anuncio visto dos veces hoy (varios emails): quedarse con el más reciente
            if out[f["id"]]["lastSeen"] > f["lastSeen"]:
                continue
        out[f["id"]] = f
    for lid, p in prev_by_id.items():
        if lid in out:
            continue
        p = dict(p)
        if p.get("srcKind") == "agencia":
            if p["src"] in ok_sources and p.get("active", True):
                p["active"] = False
                p["removedAt"] = today
        else:
            if p.get("active", True) and _days(p["lastSeen"], today) > PORTAL_STALE_DAYS:
                p["active"] = False
                p["removedAt"] = today
        if p.get("active", True) or _days(p.get("removedAt", today), today) <= KEEP_REMOVED_DAYS:
            out[lid] = p
    return list(out.values())


# ---------------------------------------------------------------- duplicados

def _close(a, b, tol):
    return a is None or b is None or abs(a - b) <= tol * max(a, b)


def _same_property(a: dict, b: dict) -> bool:
    if a["src"] == b["src"]:
        return False  # una misma web no repite inmueble con dos fichas (y si lo hace, son distintos)
    if not a.get("price") or not b.get("price"):
        return False
    if not _close(a["price"], b["price"], 0.05):
        return False
    if a.get("lat") is None or b.get("lat") is None:
        return False
    # misma localidad: el punto puede ser del núcleo o exacto
    if haversine_km((a["lat"], a["lon"]), (b["lat"], b["lon"])) > 2.5:
        return False
    if a.get("rooms") and b.get("rooms") and a["rooms"] != b["rooms"]:
        return False
    if a.get("baths") and b.get("baths") and a["baths"] != b["baths"]:
        return False
    if a.get("area") and b.get("area"):
        if not _close(a["area"], b["area"], 0.06):
            return False
    elif not (a.get("rooms") and b.get("rooms")):
        return False  # sin metros ni habitaciones no hay base para decir que son el mismo
    ta, tb = a.get("type"), b.get("type")
    house = {"chalet", "adosado", "casa"}
    flat = {"piso", "atico", "duplex", "estudio"}
    if ta and tb and ((ta in house) != (tb in house)) and ((ta in flat) != (tb in flat)):
        return False
    return True


def group_duplicates(listings: list[dict]) -> None:
    """Asigna 'group' (id del grupo) a los anuncios que parecen el mismo inmueble."""
    act = [l for l in listings if l.get("active", True)]
    # Enlace completo: dos grupos solo se unen si TODOS sus anuncios se parecen entre sí y no
    # repiten web (evita cadenas A~B~C que acaban juntando pisos distintos de precio parecido).
    group_of: dict[str, list[dict]] = {l["id"]: [l] for l in act}
    buckets: dict[int, list[dict]] = {}
    for l in act:
        if l.get("price"):
            buckets.setdefault(int(l["price"] // 25_000), []).append(l)
    pairs = []
    for k, items in buckets.items():
        near = items + buckets.get(k + 1, [])
        for i, a in enumerate(items):
            for b in near[i + 1:]:
                if a is not b and _same_property(a, b):
                    pairs.append((abs(a["price"] - b["price"]) / max(a["price"], b["price"]), a, b))
    pairs.sort(key=lambda p: p[0])  # primero las parejas más parecidas
    for _, a, b in pairs:
        ga, gb = group_of[a["id"]], group_of[b["id"]]
        if ga is gb:
            continue
        if {x["src"] for x in ga} & {x["src"] for x in gb}:
            continue
        if all(_same_property(x, y) for x in ga for y in gb):
            ga.extend(gb)
            for x in gb:
                group_of[x["id"]] = ga
    groups: dict[str, list[str]] = {}
    for l in act:
        g = group_of[l["id"]]
        groups.setdefault(str(id(g)), []).append(l["id"])
    for l in listings:
        l.pop("group", None)
    by_id = {l["id"]: l for l in listings}
    for root, ids in groups.items():
        if len(ids) > 1:
            gid = "g" + re.sub(r"[^a-zA-Z0-9]", "", min(ids))[-16:]
            for i in ids:
                by_id[i]["group"] = gid
