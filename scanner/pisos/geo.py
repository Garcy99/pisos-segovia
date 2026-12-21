"""Nomenclátor de la provincia de Segovia: reconoce municipios/núcleos en textos de anuncios,
les da coordenadas y descarta lo que esté fuera de la provincia."""
from __future__ import annotations

import json
import math
import os
import re
import unicodedata

SEGOVIA = (40.9481, -4.1184)  # Plaza Mayor / Acueducto

# Nombres comerciales que no coinciden con OSM
ALIASES = {
    "la granja": "Real Sitio de San Ildefonso",
    "la granja de san ildefonso": "Real Sitio de San Ildefonso",
    "san ildefonso": "Real Sitio de San Ildefonso",
    "san ildefonso la granja": "Real Sitio de San Ildefonso",
    "real sitio": "Real Sitio de San Ildefonso",
    "segovia capital": "Segovia",
    "los angeles de san rafael": "Los Ángeles de San Rafael",
    "angeles de san rafael": "Los Ángeles de San Rafael",
    "el espinar san rafael": "San Rafael",
    "palazuelos": "Palazuelos de Eresma",
    "san cristobal": "San Cristóbal de Segovia",
    "tabanera": "Tabanera del Monte",
    "carbonero": "Carbonero el Mayor",
    "nava de la asuncion": "Nava de la Asunción",
}

# Municipios cuyo núcleo principal tiene otro nombre en OSM
MUNI_POINT = {
    "Real Sitio de San Ildefonso": (40.8987, -4.0043),  # La Granja
}

# Si aparecen y no hay ningún lugar segoviano, el anuncio es de otra provincia
OTHER_PROVINCES = re.compile(
    r"\b(madrid|avila|valladolid|soria|burgos|guadalajara|toledo|collado villalba|"
    r"guadarrama|cercedilla|navacerrada|galapagar|torrelodones|las rozas|majadahonda|"
    r"pozuelo|alcobendas|el escorial|villalba|arevalo|las navas del marques)\b")

# Palabras de 1-2 letras y genéricas que no sirven por sí solas para buscar nombres
_STOP = {"centro", "casco antiguo", "pueblo", "zona", "segovia provincia", "castilla y leon", "provincia"}
# Nombres de núcleos que también son palabras corrientes en descripciones: solo valen como
# coincidencia exacta de un campo estructurado, nunca buscándolos en texto libre
_NO_SCAN = {"la fuente", "la cuesta", "huerta", "solana", "prados", "urbanos", "la pista", "la mata",
            "la nava", "barrio alto", "barrio bajo", "erial extrarradio", "comunidad de ciudad y tierra",
            "plaza de toros", "santa cruz", "san pedro", "san martin", "san jose", "el salvador",
            "la estacion", "la alameda", "la atalaya", "la albuera", "la higuera", "el olmo", "el villar",
            "rebollar", "revilla", "francos", "tejares", "umbria", "villarejo", "torrecilla", "la veguilla",
            "puente de hierro", "recinto amurallado", "barrio de la iglesia", "barrio de arriba",
            "las fuentecillas", "la fuentecilla", "santo tomas", "san esteban", "san justo", "san frutos",
            "san marcos", "el campillo", "molino del bosque", "carrascal", "castillejo", "becerril",
            "santa eulalia", "el carmen", "san lorenzo", "san millan", "aldehuela", "la judería", "la juderia",
            "el arrabal", "la serna", "la velilla", "matamala", "villaseca", "santovenia", "berrocal"}


def norm(s: str | None) -> str:
    if not s:
        return ""
    s = unicodedata.normalize("NFKD", s)
    s = "".join(c for c in s if not unicodedata.combining(c)).lower()
    s = s.replace("-", " ").replace("_", " ").replace("/", " ")
    # "Lastrilla (La)" -> "la lastrilla"
    m = re.match(r"^\s*(.*?)\s*\((el|la|los|las)\)\s*$", s)
    if m:
        s = f"{m.group(2)} {m.group(1)}"
    s = re.sub(r"[^a-z0-9ñ ]+", " ", s)
    return re.sub(r"\s+", " ", s).strip()


def haversine_km(a: tuple[float, float], b: tuple[float, float]) -> float:
    la1, lo1, la2, lo2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    h = math.sin((la2 - la1) / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin((lo2 - lo1) / 2) ** 2
    return 2 * 6371 * math.asin(math.sqrt(h))


class Gazetteer:
    def __init__(self, path: str | None = None):
        path = path or os.path.join(os.path.dirname(__file__), "geo", "places.json")
        with open(path, encoding="utf-8") as f:
            d = json.load(f)
        self.border = [[tuple(p) for p in ring] for ring in d["border"]]
        self.by_norm: dict[str, dict] = {}
        # Los municipios ganan a núcleos homónimos; dentro de núcleos, el de mayor rango
        rank = {"municipio": 0, "city": 1, "town": 2, "village": 3, "suburb": 4, "quarter": 5,
                "neighbourhood": 6, "hamlet": 7}
        # El centro de un término municipal puede caer lejos del pueblo (Segovia: 7 km, en el monte).
        # Si hay un núcleo con el mismo nombre cerca, se usa su punto.
        nodes = {}
        for p in d["places"]:
            nodes.setdefault(norm(p["name"]), []).append(p)
        munis = []
        for m in d["municipios"]:
            m = dict(m)
            same = [p for p in nodes.get(norm(m["name"]), [])
                    if haversine_km((p["lat"], p["lon"]), (m["lat"], m["lon"])) < 15]
            if same:
                m["lat"], m["lon"] = same[0]["lat"], same[0]["lon"]
            if m["name"] in MUNI_POINT:
                m["lat"], m["lon"] = MUNI_POINT[m["name"]]
            munis.append(m)
        entries = munis + d["places"]
        entries.sort(key=lambda e: rank.get(e["kind"], 9))
        for e in entries:
            k = norm(e["name"])
            if k and k not in self.by_norm and self.inside(e["lat"], e["lon"]):
                self.by_norm[k] = e
        for alias, target in ALIASES.items():  # los alias mandan sobre núcleos homónimos pequeños
            t = self.by_norm.get(norm(target))
            if t:
                self.by_norm[alias] = t
        # Para búsqueda dentro de textos libres: nombres largos primero
        self._scan = sorted((k for k in self.by_norm if len(k) >= 5 and k not in _STOP and k not in _NO_SCAN),
                            key=len, reverse=True)
        self._scan_re = [(k, re.compile(r"\b" + re.escape(k) + r"\b")) for k in self._scan]

    def inside(self, lat: float, lon: float) -> bool:
        """Punto en polígono (ray casting) sobre el contorno provincial."""
        hit = False
        for ring in self.border:
            n = len(ring)
            j = n - 1
            for i in range(n):
                yi, xi = ring[i]
                yj, xj = ring[j]
                if (yi > lat) != (yj > lat) and lon < (xj - xi) * (lat - yi) / (yj - yi + 1e-12) + xi:
                    hit = not hit
                j = i
        return hit

    def exact(self, name: str | None) -> dict | None:
        k = norm(name)
        if not k or k in _STOP:
            return None
        return self.by_norm.get(k)

    def scan(self, text: str | None) -> dict | None:
        t = norm(text)
        if not t:
            return None
        fallback = None
        for k, rx in self._scan_re:
            if k in t and rx.search(t):
                if k == "segovia":  # casi todo menciona "Segovia": solo vale si no hay nada más concreto
                    fallback = self.by_norm[k]
                    continue
                return self.by_norm[k]
        return fallback

    def locate(self, names: list[str | None], texts: list[str | None]) -> dict | None:
        """names: candidatos estructurados (municipio, zona...), por orden de preferencia.
        texts: textos libres (título, descripción) donde buscar un lugar."""
        for n in names:
            e = self.exact(n)
            if e:
                return e
        for t in texts:
            e = self.scan(t)
            if e:
                return e
        return None

    def other_province(self, *texts: str | None) -> bool:
        return any(OTHER_PROVINCES.search(norm(t)) for t in texts if t)
