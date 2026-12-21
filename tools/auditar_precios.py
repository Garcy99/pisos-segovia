"""Audita los precios del catálogo contra las fichas originales.

Uso:  python tools/auditar_precios.py data/catalog.json [--fuente segohouse]

Para cada anuncio de inmobiliaria vuelve a abrir la ficha y marca:
  DISTINTO   el precio del catálogo no es el primer precio de venta que muestra la ficha
  AMBIGUO    la cabecera de la ficha tiene varios precios de venta distintos
  €/M2       precio por metro fuera de 300-6.000 €/m² (suele indicar precio o metros mal leídos)
  SIN-PAG    el precio no aparece escrito en la página
"""
import json
import os
import re
import sys
from concurrent.futures import ThreadPoolExecutor

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "scanner"))
from pisos.extract import extract_detail, price_candidates  # noqa: E402
from pisos.net import Net  # noqa: E402


def fmt(v):
    return f"{v:,}".replace(",", ".")


def check(src_listings, rule_by_src, title_by_src):
    net = Net(delay=1.0)
    out = []
    for l in src_listings:
        flags = []
        if l.get("area") and l.get("price"):
            ppm = l["price"] / l["area"]
            if not 300 <= ppm <= 6000:
                flags.append(f"€/M2={int(ppm)}")
        r = net.get(l["url"])
        if r is None or r.status_code != 200:
            out.append((l, flags + [f"HTTP {r.status_code if r is not None else '—'}"], []))
            continue
        d = extract_detail(r.text, r.url, rule_by_src.get(l["src"], "gallery"), title_by_src.get(l["src"], "h1"))
        cands = list(dict.fromkeys(price_candidates(d["main"][:2500])))
        if d["price"] and l["price"] != d["price"]:
            flags.append(f"DISTINTO(ficha={fmt(d['price'])})")
        if len(cands) > 1:
            flags.append("AMBIGUO")
        if l["price"] and fmt(l["price"]) not in r.text and str(l["price"]) not in r.text:
            flags.append("SIN-PAG")
        out.append((l, flags, cands))
    return out


def main():
    path = sys.argv[1]
    only = sys.argv[sys.argv.index("--fuente") + 1] if "--fuente" in sys.argv else None
    cat = json.load(open(path, encoding="utf-8"))
    srcs = json.load(open(os.path.join(os.path.dirname(__file__), "..", "scanner", "sources.json"), encoding="utf-8"))
    rule = {s["id"]: s.get("photos", "gallery") for s in srcs}
    title = {s["id"]: s.get("title", "h1") for s in srcs}
    # Segopuzzle no deja abrir sus fichas (error 500 en su web): sus datos salen de la tarjeta del listado
    ls = [l for l in cat["listings"] if l.get("srcKind") == "agencia" and l.get("active", True)
          and l["src"] != "segopuzzle" and (only is None or l["src"] == only)]
    by_src = {}
    for l in ls:
        by_src.setdefault(l["src"], []).append(l)
    with ThreadPoolExecutor(8) as ex:
        results = [r for part in ex.map(lambda v: check(v, rule, title), by_src.values()) for r in part]
    bad = [(l, f, c) for l, f, c in results if f]
    for l, f, c in sorted(bad, key=lambda x: x[0]["src"]):
        print(f"{l['src']:12} {fmt(l['price'] or 0):>11} € {' '.join(f):40} cand={[fmt(x) for x in c[:4]]} {l['url']}")
    print(f"\n{len(results)} revisados, {len(bad)} con avisos")


if __name__ == "__main__":
    main()
