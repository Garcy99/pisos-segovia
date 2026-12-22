"""Control de calidad del catálogo: estado de cada fuente día a día y auditoría de precios.

- health(): guarda el histórico de anuncios por fuente y genera avisos cuando una web falla
  varios días, se queda sin anuncios o pierde de golpe muchos (suele ser un cambio de diseño).
- audit(): cada día vuelve a abrir una muestra de fichas y comprueba que el precio publicado
  aparece tal cual en la página y que el €/m² es razonable. Los dudosos quedan marcados."""
from __future__ import annotations

import random
import re
from concurrent.futures import ThreadPoolExecutor

from .net import Net

HISTORY_DAYS = 21
AUDIT_SAMPLE = 30


def health(stats: list[dict], prev: dict, today: str) -> tuple[dict, list[dict]]:
    hist = {k: [p for p in v if p[0] != today] for k, v in (prev.get("sourceHistory") or {}).items()}
    for s in stats:
        hist.setdefault(s["id"], []).append([today, s.get("count", 0), bool(s.get("ok"))])
        hist[s["id"]] = hist[s["id"]][-HISTORY_DAYS:]
    alerts = []
    for s in stats:
        h = hist.get(s["id"], [])
        if s["id"] == "email" and s.get("error") == "Gmail sin configurar":
            continue
        if not s.get("ok"):
            fails = 0
            for _, _, ok in reversed(h):
                if ok:
                    break
                fails += 1
            msg = s.get("error") or "no se pudo leer"
            if fails >= 2:
                msg = f"lleva {fails} días sin poder leerse ({msg})"
            alerts.append({"source": s["id"], "name": s["name"], "level": "error" if fails >= 2 else "aviso", "msg": msg})
            continue
        if s.get("found") == 0:
            alerts.append({"source": s["id"], "name": s["name"], "level": "error",
                           "msg": "la web no muestra ningún anuncio (¿ha cambiado de diseño?)"})
            continue
        prev_counts = [c for _, c, ok in h[:-1] if ok]
        if prev_counts:
            ref = max(prev_counts[-3:])
            if ref >= 10 and s.get("count", 0) < ref * 0.5:
                alerts.append({"source": s["id"], "name": s["name"], "level": "aviso",
                               "msg": f"ha bajado de {ref} a {s.get('count', 0)} anuncios en un día (¿ha cambiado la web?)"})
    return hist, alerts


def _fmt(v: int) -> str:
    return f"{v:,}".replace(",", ".")


def _check(group: list[dict]) -> list[tuple[str, str]]:
    net = Net(delay=1.2)
    out = []
    for l in group:
        r = net.get(l["url"])
        if r is None or r.status_code != 200:
            continue
        key = l["id"].split(":", 1)[-1]
        if r.history and key not in (r.url or ""):
            continue  # la web redirige (límite de peticiones o retirado): no se puede comprobar hoy
        text = re.sub(r"<[^>]+>", " ", r.text)
        p = l["price"]
        found = re.search(r"(?<![\d.])(" + re.escape(_fmt(p)) + "|" + str(p) + r")(?![\d.])", text)
        if not found:
            out.append((l["id"], f"el precio {_fmt(p)} € no aparece en la ficha"))
        elif l.get("area") and not 100 <= p / l["area"] <= 8000:  # casas de pueblo pueden ir a 150 €/m²
            out.append((l["id"], f"precio por m² raro ({int(p / l['area'])} €/m²)"))
        else:
            out.append((l["id"], "ok"))
    return out


def audit(listings: list[dict], today: str, sample: int = AUDIT_SAMPLE) -> dict:
    pool = [l for l in listings if l.get("active", True) and l.get("srcKind") == "agencia" and l.get("price")
            and l["src"] != "segopuzzle"]
    rnd = random.Random(today)
    chosen = rnd.sample(pool, min(sample, len(pool)))
    by_src: dict[str, list[dict]] = {}
    for l in chosen:
        by_src.setdefault(l["src"], []).append(l)
    with ThreadPoolExecutor(6) as ex:
        results = [r for part in ex.map(_check, by_src.values()) for r in part]
    by_id = {l["id"]: l for l in listings}
    doubtful = []
    for lid, verdict in results:
        l = by_id.get(lid)
        if l is None:
            continue
        if verdict == "ok":
            l.pop("priceDoubt", None)
        else:
            l["priceDoubt"] = verdict
            doubtful.append({"id": lid, "src": l["src"], "msg": verdict})
    return {"date": today, "checked": len(results), "doubtful": doubtful}
