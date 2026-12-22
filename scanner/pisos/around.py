"""Alrededores de cada anuncio: servicios cercanos (OpenStreetMap) y minutos en coche (OSRM, sin
tráfico). Los datos están precalculados en geo/ con tools/build_around.py: aquí no se llama a nadie."""
from __future__ import annotations

import json
import os

from .geo import haversine_km

HERE = os.path.join(os.path.dirname(__file__), "geo")
SERVICES = ("super", "colegio", "salud", "farmacia", "bus", "tren")


def _load(name: str) -> dict:
    try:
        with open(os.path.join(HERE, name), encoding="utf-8") as f:
            return json.load(f)
    except (FileNotFoundError, json.JSONDecodeError):
        return {}


class Around:
    def __init__(self, pois: dict | None = None, drive: dict | None = None):
        self.pois = _load("pois.json") if pois is None else pois
        d = _load("drive.json") if drive is None else drive
        self.dest = d.get("dest", [])
        self.pts = [(tuple(float(x) for x in k.split(",")), v) for k, v in d.get("min", {}).items()]

    def near(self, lat: float, lon: float) -> dict:
        """Distancia en línea recta (km) al servicio más cercano de cada tipo."""
        out = {}
        for k in SERVICES:
            pts = self.pois.get(k) or []
            if pts:
                km, name = min((haversine_km((lat, lon), (p[0], p[1])), p[2]) for p in pts)
                out[k] = [round(km, 1), name]
        return out

    def drive(self, lat: float, lon: float) -> dict:
        """Minutos en coche desde el pueblo o barrio más próximo (solo si está a menos de 3 km)."""
        if not self.pts:
            return {}
        km, mins = min(((haversine_km((lat, lon), p), v) for p, v in self.pts), key=lambda x: x[0])
        return {n: m for n, m in zip(self.dest, mins) if m is not None} if km < 3 else {}

    def add(self, l: dict) -> None:
        l.pop("near", None)
        l.pop("drive", None)
        if l.get("lat") is None:
            return
        l["near"] = self.near(l["lat"], l["lon"])
        l["drive"] = self.drive(l["lat"], l["lon"])
