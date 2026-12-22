"""Genera los datos de "alrededores" que usa el escáner (se ejecuta a mano, muy de vez en cuando):

  scanner/pisos/geo/pois.json   servicios de la provincia según OpenStreetMap (Overpass)
  scanner/pisos/geo/drive.json  minutos en coche, sin tráfico, desde cada pueblo/barrio (OSRM)

Uso: python tools/build_around.py [pois|drive]"""
import json, os, re, sys, time
import requests

GEO = os.path.join(os.path.dirname(__file__), "..", "scanner", "pisos", "geo")
UA = {"User-Agent": "pisos-segovia/1.0 (+https://github.com/Garcy99/pisos-segovia)"}
OVERPASS = ["https://overpass.private.coffee/api/interpreter", "https://overpass-api.de/api/interpreter",
            "https://maps.mail.ru/osm/tools/overpass/api/interpreter"]
BBOX = "40.60,-4.75,41.62,-3.15"
KINDS = {"super": '["shop"="supermarket"]', "colegio": '["amenity"="school"]',
         "salud": '["amenity"~"^(clinic|hospital|doctors)$"]', "farmacia": '["amenity"="pharmacy"]',
         "bus": '["highway"="bus_stop"]', "tren": '["railway"~"^(station|halt)$"]'}
DEST = {"segovia": (40.9481, -4.1184), "madrid": (40.4340, -3.7190), "ave": (40.91014, -4.09476),
        "hospital": (40.94273, -4.12883)}


def overpass(q):
    for _ in range(3):
        for u in OVERPASS:
            try:
                r = requests.post(u, data={"data": "[out:json][timeout:50];" + q}, headers=UA, timeout=60)
                if r.status_code == 200:
                    return r.json()["elements"]
            except Exception:
                pass
        time.sleep(4)
    return None


# en OSM también van como "school" centros que no son un colegio
NOT_SCHOOL = re.compile(r"adultos|m[úu]sica|idiomas|danza|conducir|autoescuela|\bartes?\b|guarder[íi]a|escuela infantil|C\.?E\.?A\.", re.I)


def kind_of(t):
    if t.get("shop") == "supermarket": return "super"
    if t.get("amenity") == "school" and NOT_SCHOOL.search(t.get("name", "")): return None
    if t.get("railway") in ("station", "halt"): return None if "yes" in (t.get("disused"), t.get("abandoned")) else "tren"
    if t.get("highway") == "bus_stop": return "bus"
    return {"school": "colegio", "clinic": "salud", "hospital": "salud", "doctors": "salud",
            "pharmacy": "farmacia"}.get(t.get("amenity"))


def pois():
    # una sola consulta para todos los servicios: mucho más rápido que una por tipo
    els = overpass("(" + "".join(f"nwr{f}({BBOX});" for f in KINDS.values()) + ");out center tags;")
    if els is None:
        sys.exit("Overpass no responde; se conserva el fichero anterior")
    out = {k: [] for k in KINDS}
    for e in els:
        c, k = e.get("center") or e, kind_of(e.get("tags", {}))
        if k and "lat" in c:
            out[k].append([round(c["lat"], 5), round(c["lon"], 5), e["tags"].get("name", "")[:50]])
    print({k: len(v) for k, v in out.items()}, flush=True)
    out["source"] = "© OpenStreetMap contributors (ODbL)"
    json.dump(out, open(os.path.join(GEO, "pois.json"), "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))


def drive():
    d = json.load(open(os.path.join(GEO, "places.json"), encoding="utf-8"))
    pts = sorted({(p["lat"], p["lon"]) for p in d["places"] + d["municipios"]} | {(40.8987, -4.0043)})
    names, out = list(DEST), {}
    for i in range(0, len(pts), 90):
        ch = pts[i:i + 90]
        co = ";".join(f"{lo},{la}" for la, lo in [DEST[n] for n in names] + ch)
        n = len(names)
        r = requests.get(f"https://router.project-osrm.org/table/v1/driving/{co}", headers=UA, timeout=60, params={
            "sources": ";".join(str(x) for x in range(n, n + len(ch))), "destinations": ";".join(str(x) for x in range(n))})
        r.raise_for_status()
        for p, row in zip(ch, r.json()["durations"]):
            out[f"{p[0]},{p[1]}"] = [None if v is None else round(v / 60) for v in row]
        print("coche", i + len(ch), "/", len(pts), flush=True)
        time.sleep(1.2)
    json.dump({"dest": names, "min": out, "source": "OSRM / © OpenStreetMap contributors"},
              open(os.path.join(GEO, "drive.json"), "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))


if __name__ == "__main__":
    w = sys.argv[1] if len(sys.argv) > 1 else "todo"
    if w in ("pois", "todo"): pois()
    if w in ("drive", "todo"): drive()
