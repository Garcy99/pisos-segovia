"""Ubicación por calle: si el anuncio nombra la calle, se busca en Nominatim (OpenStreetMap).

Respeta la política de uso de Nominatim: identificación propia, 1 petición/segundo como máximo,
pocas búsquedas nuevas por día y caché de resultados (también de los fallidos)."""
from __future__ import annotations

import re
import time

import requests

from .geo import SEGOVIA, Gazetteer, haversine_km, norm

URL = "https://nominatim.openstreetmap.org/search"
UA = "pisos-segovia/1.0 (+https://github.com/Garcy99/pisos-segovia)"
MAX_NEW = 80          # búsquedas nuevas por ejecución
RETRY_DAYS = 45       # volver a probar una calle no encontrada pasado este tiempo
MAX_KM = 4.0          # el resultado debe estar a menos de esto del pueblo/barrio del anuncio

STREET = re.compile(
    r"\b(calle|c/|c\.|avda\.?|avenida|paseo|pso\.?|plaza|plazuela|pza\.?|traves[ií]a|camino|carretera|ctra\.?|"
    r"ronda|glorieta|callej[óo]n|cuesta|bajada|subida)\s+"
    r"((?:del?\s+|la\s+|las\s+|los\s+|el\s+)*[A-ZÁÉÍÓÚÑ0-9][\wáéíóúñü.'ºª-]*(?:\s+(?:de|del|la|las|los|el|y|San|Santa)?\s*"
    r"[A-ZÁÉÍÓÚÑ0-9][\wáéíóúñü.'ºª-]*){0,4})", re.I)
STREET_TYPES = {"c/": "calle", "c.": "calle", "avda": "avenida", "avda.": "avenida", "pso": "paseo", "pso.": "paseo",
                "pza": "plaza", "pza.": "plaza", "ctra": "carretera", "ctra.": "carretera"}
BAD_NAMES = re.compile(r"^(principal|mayor del pueblo|tranquila|sin salida|peatonal|privada|cerrada|comercial|"
                       r"muy|con|en|para|de)$", re.I)


# "a 5 minutos de la Plaza Mayor", "junto al Paseo Nuevo": es una referencia, no la dirección
NEARBY = re.compile(r"(cerca|cercan|minuto|\bmin\b|junto|pr[óo]xim|metros|pasos|al lado|vistas|frente|acceso|"
                    r"salida|visitar|ll[áa]manos|oficina|inmobiliaria|entre|hasta|zona)", re.I)
ADDRESS = re.compile(r"\b(?:en|sit[ao]|situad[oa] en|ubicad[oa] en)\s+(?:la\s+|el\s+)?$", re.I)
LANDMARK = re.compile(r"^(?:plaza (?:mayor|de toros|oriental)|carretera\b|avenida (?:del )?acueducto$)", re.I)


def find_street(title: str | None, desc: str | None = None) -> str | None:
    """Calle del anuncio. En el título vale cualquiera; en la descripción solo si se presenta como
    dirección ("situado en la calle X") y no como referencia de cercanía."""
    for t, strict in ((title, False), (desc, True)):
        if not t:
            continue
        for m in STREET.finditer(t):
            if strict:
                before = t[max(0, m.start() - 60): m.start()]
                if not ADDRESS.search(before) or NEARBY.search(before):
                    continue
            kind = STREET_TYPES.get(m.group(1).lower(), m.group(1).lower())
            name = re.sub(r"\s+", " ", m.group(2)).strip(" .,")
            core = re.sub(r"^(?:(?:del?|la|las|los|el)\s+)+", "", name, flags=re.I)
            if not core or not (core[0].isupper() or core[0].isdigit()):
                continue  # "una calle tranquila": no es un nombre propio
            name = re.split(r"\s+(?:n[ºo°]|num|número|\d{1,3}\b)", name)[0].strip()
            if len(name) < 3 or BAD_NAMES.match(name):
                continue
            # cortar donde acaba el nombre propio: "Padre Claret a dos minutos" -> "Padre Claret"
            words = []
            for w in name.split():
                if re.fullmatch(r"n[ºo°.]*", w, re.I) or (w[0].islower() and w not in ("de", "del", "la", "las", "los", "el", "y")):
                    break
                words.append(w)
            while words and words[-1].lower() in ("de", "del", "la", "las", "los", "el", "y"):
                words.pop()
            name = " ".join(words)
            if len(name) < 3:
                continue
            if name.isupper():
                name = name.title()
            if LANDMARK.match(f"{kind} {name}"):
                continue
            return f"{kind} {name}"
    return None


class Geocoder:
    def __init__(self, gaz: Gazetteer, cache: dict, today: str):
        self.gaz, self.cache, self.today = gaz, cache, today
        self.s = requests.Session()
        self.s.headers.update({"User-Agent": UA, "Accept-Language": "es"})
        self.new = 0
        self.last = 0.0

    def _query(self, q: str, center: tuple[float, float]):
        """Busca q solo dentro del recuadro de ~4 km alrededor del pueblo: hay calles homónimas en toda
        la provincia. Solo valen vías (highway), no parajes ni comercios con ese nombre."""
        key = f"geo2:{norm(q)}"
        hit = self.cache.get(key)
        if hit is not None:
            if hit.get("lat") is not None:
                return hit["lat"], hit["lon"]
            from .main import days_between
            if days_between(hit.get("checked", self.today), self.today) < RETRY_DAYS:
                return None
        if self.new >= MAX_NEW:
            return None
        wait = 1.1 - (time.time() - self.last)
        if wait > 0:
            time.sleep(wait)
        self.last = time.time()
        self.new += 1
        try:
            r = self.s.get(URL, params={
                "q": q, "format": "jsonv2", "limit": 3, "countrycodes": "es", "bounded": 1,
                "viewbox": f"{center[1] - .048},{center[0] + .036},{center[1] + .048},{center[0] - .036}"}, timeout=20)
            if r.status_code != 200:
                return None  # sin guardar: se reintentará otro día
            res = [x for x in r.json() if x.get("category") == "highway"]
        except Exception:
            return None  # sin guardar: se reintentará otro día
        if res:
            lat, lon = round(float(res[0]["lat"]), 5), round(float(res[0]["lon"]), 5)
            self.cache[key] = {"checked": self.today, "lat": lat, "lon": lon}
            return lat, lon
        self.cache[key] = {"checked": self.today, "lat": None}
        return None

    def refine(self, l: dict) -> bool:
        """Si el anuncio nombra su calle y se encuentra cerca de su pueblo/barrio, usa ese punto."""
        if l.get("geo") in ("aprox", "calle") or l.get("lat") is None or not l.get("place"):
            return False
        street = find_street(l.get("title"), (l.get("desc") or "")[:600])
        if not street:
            return False
        town = l.get("municipio") or l.get("place")
        here = (l["lat"], l["lon"])
        pt = self._query(f"{street}, {town}", here)
        short = re.sub(r"\b(?:del?|la|las|los|el)\s+", "", street)
        if not pt and short != street:  # "avenida del Padre Claret" -> "avenida Padre Claret"
            pt = self._query(f"{short}, {town}", here)
        if not pt:
            return False
        if haversine_km(pt, (l["lat"], l["lon"])) > MAX_KM or not self.gaz.inside(*pt):
            return False
        l["lat"], l["lon"], l["geo"], l["street"] = pt[0], pt[1], "calle", street
        l["km"] = round(haversine_km(pt, SEGOVIA), 1)
        return True
