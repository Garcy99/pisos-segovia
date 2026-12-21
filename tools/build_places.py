"""Genera scanner/pisos/geo/places.json con los lugares habitados de la provincia de
Segovia (municipios y núcleos/barrios) y su contorno, a partir de OpenStreetMap (Overpass).
Se ejecuta una sola vez (o cuando se quiera refrescar); el resultado se versiona."""
import json, os, sys, time, requests

OUT = os.path.join(os.path.dirname(__file__), "..", "scanner", "pisos", "geo", "places.json")
URLS = ["https://maps.mail.ru/osm/tools/overpass/api/interpreter", "https://overpass-api.de/api/interpreter"]
UA = {"User-Agent": "pisos-segovia-gazetteer/1.0"}

def overpass(q):
    for _ in range(3):
        for url in URLS:
            try:
                r = requests.post(url, data={"data": "[out:json][timeout:170];" + q}, headers=UA, timeout=200)
                r.raise_for_status()
                return r.json()["elements"]
            except Exception as e:
                print("fallo", url, str(e)[:80]); time.sleep(5)
    sys.exit("Overpass no disponible")

def main():
    prov = overpass('rel["boundary"="administrative"]["admin_level"="6"]["name"="Segovia"];out ids;')[0]["id"]
    area = 3600000000 + prov
    munis = [{"name": e["tags"]["name"], "lat": round(e["center"]["lat"], 5), "lon": round(e["center"]["lon"], 5), "kind": "municipio"}
             for e in overpass(f'area({area})->.a;rel(area.a)["boundary"="administrative"]["admin_level"="8"];out tags center;')
             if "center" in e]
    places = [{"name": e["tags"]["name"], "lat": round(e["lat"], 5), "lon": round(e["lon"], 5), "kind": e["tags"]["place"]}
              for e in overpass(f'area({area})->.a;node(area.a)["place"~"^(city|town|village|hamlet|suburb|neighbourhood|quarter)$"]["name"];out;')]
    border = overpass(f'rel({prov});out geom;')[0]
    ways = [m for m in border.get("members", []) if m.get("role") == "outer" and m.get("geometry")]
    segs = [[(p["lat"], p["lon"]) for p in w["geometry"]] for w in ways]
    rings = []
    while segs:
        ring = segs.pop(0)
        changed = True
        while changed and ring[0] != ring[-1]:
            changed = False
            for i, s in enumerate(segs):
                if s[0] == ring[-1]: ring += s[1:]; segs.pop(i); changed = True; break
                if s[-1] == ring[-1]: ring += s[::-1][1:]; segs.pop(i); changed = True; break
        rings.append([[round(a, 4), round(b, 4)] for a, b in ring[::3]])
    data = {"source": "© OpenStreetMap contributors (ODbL)", "generated": time.strftime("%Y-%m-%d"),
            "municipios": sorted(munis, key=lambda x: x["name"]), "places": sorted(places, key=lambda x: x["name"]),
            "border": rings}
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, separators=(",", ":"))
    print(len(munis), "municipios", len(places), "lugares", len(rings), "anillos", sum(len(r) for r in rings), "puntos")

if __name__ == "__main__":
    main()
