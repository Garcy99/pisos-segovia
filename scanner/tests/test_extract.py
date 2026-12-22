"""Pruebas del escáner con textos sintéticos que imitan cada formato de web.
Cada caso corresponde a un fallo real ya corregido: si vuelve a aparecer, la prueba lo detecta.

    cd scanner && python -m pytest -q"""
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

import pytest  # noqa: E402

from pisos import main as M  # noqa: E402
from pisos.catalog import group_duplicates, merge  # noqa: E402
from pisos.extract import classify_type, extract_detail, first_price, is_rental, price_candidates  # noqa: E402
from pisos.geo import Gazetteer  # noqa: E402
from pisos.geocode import find_street  # noqa: E402


@pytest.fixture(scope="module", autouse=True)
def gaz():
    M.GAZ = Gazetteer()
    return M.GAZ


# ---------------------------------------------------------------- precios

def test_espacio_no_separa_miles():
    # Compratucasa: los iconos de baños/dormitorios van justo antes del precio
    assert first_price("🛁3 🛏5 318.990 € Rebajado 425.000 € - 25 %") == 318990


def test_precio_tachado_con_descuento_se_ignora():
    assert price_candidates("Rebajado 425.000 € - 25 % 318.990 €") == [318990]


def test_precio_anterior_se_ignora():
    assert first_price("antes 250.000 € ahora 229.000 €") == 229000


def test_precio_por_m2_no_es_precio():
    assert first_price("2.150 €/m² · 185.000 €") == 185000


def test_alquiler_no_cuenta_como_precio_de_venta():
    assert first_price("650 €/mes") is None


def _page(body, og_title="", og_desc=""):
    return (f'<html><head><meta property="og:title" content="{og_title}">'
            f'<meta property="og:description" content="{og_desc}"></head><body>{body}</body></html>')


def test_ficha_inmovirtual():
    html = _page("<h1>Venta Chalet en Huertos (Los)</h1><p>239.000 € 216m² 4 3 Ref.: SGV5429</p>"
                 "<p>Distribución Habitaciones: 4 Armarios Emp.: 5 Baños: 3 Superficie M² útil: 180 "
                 "M² Construido: 216 M² parcela: 175 m²</p>",
                 og_title="Venta Chalet  Huertos (Los), Huertos (Los). 239.000 €")
    d = extract_detail(html, "https://x/", "prefix")
    assert (d["price"], d["rooms"], d["baths"], d["area"], d["areaUseful"], d["plot"]) == (239000, 4, 3, 216, 180, 175)


def test_valor_delante_de_etiqueta():
    # Innova House: "4 Habitaciones 2 Baños 140"
    d = extract_detail(_page("<h1>Piso en venta en Segovia de 140 m2</h1><p>373.000€ Piso 4 Habitaciones 2 Baños "
                             "140 Tamaño de área</p>"), "https://x/")
    assert (d["price"], d["rooms"], d["baths"], d["area"]) == (373000, 4, 2, 140)


def test_etiqueta_delante_de_valor_sin_dos_puntos():
    # Alrealty: "Dormitorios 2 Baños 1"
    d = extract_detail(_page("<h1>Casa de Pueblo en venta en Pedraza</h1><p>Precio 259.000 € Características "
                             "Superficie construida 118 m² Superficie útil 103 m² Dormitorios 2 Baños 1</p>"), "https://x/")
    assert (d["price"], d["rooms"], d["baths"], d["area"], d["areaUseful"]) == (259000, 2, 1, 118, 103)


def test_precio_a_consultar_sin_precio():
    d = extract_detail(_page("<h1>Venta Piso en San Lorenzo, Segovia</h1><p>Consultar 89m² 3 1</p>",
                             og_title="Venta Piso  San Lorenzo, Segovia. Precio a consultar"), "https://x/")
    assert d["price"] is None
    assert M.ASK_PRICE.search(d["og_title"])


def test_head_mal_cerrado_no_vacia_la_ficha():
    # Domalia: el <head> "contiene" todo el cuerpo
    html = ('<html><head><meta property="og:title" content="Venta Piso en Casco Antiguo, Segovia. 395.000 €">'
            '<h1>Venta Piso en Casco Antiguo, Segovia</h1><p>Habitaciones: 5 Baños:2 M² Construido: 166 m²</p>')
    d = extract_detail(html, "https://x/")
    assert (d["price"], d["rooms"], d["baths"], d["area"]) == (395000, 5, 2, 166)


# ---------------------------------------------------------------- tipos

@pytest.mark.parametrize("title,expected", [
    ("Local en venta en La Lastrilla", "excluido"),
    ("Venta de 8 Suelos Urbanos Residenciales", "excluido"),
    ("Garaje en edificio de viviendas", "excluido"),
    ("Piso con plaza de garaje y trastero", "piso"),
    ("Chalet adosado en Parque Robledo", "chalet"),
    ("Caserón en venta en Torre Val de San Pedro", "casa"),
    ("Ático con terraza", "atico"),
])
def test_tipos(title, expected):
    assert classify_type(title) == expected


def test_alquiler():
    assert is_rental("ALQUILER TEMPORAL CASA UNIFAMILIAR")
    assert not is_rental("Piso en venta en Segovia")


# ---------------------------------------------------------------- ubicación

@pytest.mark.parametrize("title,place", [
    ("Chalet adosado en Parque Robledo, Palazuelos de Eresma", "Parque Robledo"),
    ("Venta Piso en Conde Sepúlveda, Segovia", "Segovia"),          # calle, no el pueblo de Sepúlveda
    ("CASA DE PUEBLO EN VENTA EN TABANERA LA LUENGA, SEGOVIA", "Tabanera la Luenga"),  # Segovia = provincia
    ("Ático en venta en La Granja", "Real Sitio de San Ildefonso"),
    ("Piso en Nueva Segovia, Segovia", "Nueva Segovia"),
])
def test_ubicacion(title, place):
    loc = M.locate(M.title_names(title), [title])
    assert loc and loc["place"] == place


def test_segovia_esta_en_la_plaza_mayor():
    loc = M.locate(["Segovia"], [])
    assert loc["km"] < 1


def test_fuera_de_provincia():
    assert M.GAZ.other_province("Piso en Collado Villalba (Madrid)")


@pytest.mark.parametrize("text,street", [
    ("Piso en calle Real, Centro, Segovia", "calle Real"),
    ("PISO EN AVENIDA FERNÁNDEZ LADREDA 12", "avenida Fernández Ladreda"),
    ("Ático en C/ San Agustín nº 4", "calle San Agustín"),
    ("piso luminoso en una calle tranquila", None),
])
def test_calles(text, street):
    assert find_street(text) == street


# ---------------------------------------------------------------- catálogo

def _l(id_, src, price, **kw):
    base = {"id": id_, "src": src, "srcKind": "agencia", "price": price, "rooms": 3, "baths": 2, "area": 100,
            "lat": 40.948, "lon": -4.118, "type": "piso", "active": True}
    base.update(kw)
    return base


def test_historial_descarta_lecturas_absurdas():
    prev = {"listings": [dict(_l("a:1", "a", 5318990), firstSeen="2026-12-20", lastSeen="2026-12-20",
                              prices=[["2026-12-20", 5318990]])]}
    out = merge(prev, [_l("a:1", "a", 318990)], {"a"}, "2026-12-21")
    assert out[0]["prices"] == [["2026-12-21", 318990]]


def test_precio_no_se_hereda_en_inmobiliarias():
    prev = {"listings": [dict(_l("a:1", "a", 179000), firstSeen="2026-12-20", lastSeen="2026-12-20",
                              prices=[["2026-12-20", 179000]])]}
    out = merge(prev, [_l("a:1", "a", None)], {"a"}, "2026-12-21")
    assert out[0]["price"] is None and out[0]["prices"] == []


def test_retirado_solo_si_la_fuente_funciona():
    prev = {"listings": [dict(_l("a:1", "a", 100000), firstSeen="2026-12-20", lastSeen="2026-12-20", prices=[])]}
    assert merge(prev, [], {"a"}, "2026-12-21")[0]["active"] is False
    assert merge(prev, [], set(), "2026-12-21")[0].get("active", True) is True


def test_duplicados_sin_cadenas():
    # A~B y B~C por poco, pero A y C son pisos distintos: no deben acabar juntos
    ls = [_l("a:1", "a", 360000), _l("b:1", "b", 375000), _l("c:1", "c", 392000)]
    group_duplicates(ls)
    groups = {l.get("group") for l in ls}
    assert not (ls[0].get("group") and ls[0].get("group") == ls[2].get("group"))
    assert len(groups) >= 2


def test_mismo_piso_en_dos_webs():
    ls = [_l("a:1", "a", 373000, area=140, rooms=4), _l("b:9", "b", 373000, area=140, rooms=4)]
    group_duplicates(ls)
    assert ls[0].get("group") and ls[0]["group"] == ls[1]["group"]


# ---------------------------------------------------------------- ubicaciones que no son del piso

@pytest.mark.parametrize("desc", [
    "Vivienda reformada a 5 minutos de la Plaza Mayor y del Acueducto",
    "Llámanos o visita nuestra oficina en Calle Escultor Marinas, 10",
    "Piso junto al Paseo del Salón, con vistas",
])
def test_referencia_cercana_no_es_la_direccion(desc):
    assert find_street("Piso en Segovia", desc) is None


def test_direccion_en_la_descripcion():
    assert find_street("Casa en Cuéllar", "Casa situada en la calle Cogeces, con patio") == "calle Cogeces"


def _geo(id_, src, lat, lon, place, geo="exacta"):
    return _l(id_, src, 100000, lat=lat, lon=lon, place=place, geo=geo)


def test_oficina_de_la_inmobiliaria_no_es_la_ubicacion():
    # Compratucasa: todas las fichas llevan en el mapa las coordenadas de su oficina
    ls = [_geo("c:1", "compratucasa", 40.94465, -4.11979, "Parque Robledo")]
    assert M.fix_locations(ls, {"segohouse"}) == 1
    assert ls[0]["geo"] == "lugar" and ls[0]["km"] > 5


def test_punto_repetido_se_descarta_aunque_la_web_sea_fiable():
    ls = [_geo(f"s:{i}", "segohouse", 40.94, -4.11, "Encinillas") for i in range(3)]
    ls.append(_geo("s:9", "segohouse", 40.93657, -4.11311, "Segovia"))
    assert M.fix_locations(ls, {"segohouse"}) == 3
    assert ls[3]["geo"] == "aprox" and ls[3]["lat"] == 40.93657


def test_alrededores():
    from pisos.around import Around
    a = Around({"super": [[40.95, -4.12, "Súper"], [41.2, -4.0, "Lejos"]]},
               {"dest": ["segovia", "madrid"], "min": {"40.95,-4.12": [3, 65]}})
    l = _geo("x:1", "x", 40.951, -4.12, "Segovia", "lugar")
    a.add(l)
    assert l["near"]["super"] == [0.1, "Súper"] and l["drive"] == {"segovia": 3, "madrid": 65}
    lejos = _geo("x:2", "x", 41.3, -3.5, "Riaza", "lugar")
    a.add(lejos)
    assert lejos["drive"] == {}


def test_subasta_del_boe_por_email():
    from pisos.emails import LinkResolver
    assert LinkResolver.match("https://subastas.boe.es/detalleSubasta.php?idSub=SUB-JA-2026-251234") == ("boe", "SUB-JA-2026-251234")


def test_repesca_solo_de_las_webs_que_fallaron():
    prev = {"sources": [{"id": "a", "ok": True, "kind": "agencia"}, {"id": "b", "ok": False, "kind": "agencia"},
                        {"id": "email", "ok": False, "kind": "portal"}]}
    assert M.failed_sources(prev) == {"b"}
