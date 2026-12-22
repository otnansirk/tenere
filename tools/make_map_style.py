#!/usr/bin/env python3
"""Membuat app/src/main/assets/map_style.json. Jalankan ulang setelah mengubah warna atau ukuran."""
import json, pathlib

NAME = ["coalesce", ["get", "name:latin"], ["get", "name"]]
REG, BOLD, ITAL = ["Noto Sans Regular"], ["Noto Sans Bold"], ["Noto Sans Italic"]
layers = []

def zoom(*stops, base=1.4):
    return ["interpolate", ["exponential", base], ["zoom"], *stops]
def isin(key, *values):
    return ["match", ["get", key], list(values), True, False]
def add(id, type, source_layer=None, filter=None, paint=None, layout=None, **kw):
    l = {"id": id, "type": type}
    if source_layer: l.update({"source": "openmaptiles", "source-layer": source_layer})
    if filter: l["filter"] = filter
    if paint: l["paint"] = paint
    if layout: l["layout"] = layout
    layers.append({**l, **kw})

# --- dasar
add("background", "background", paint={"background-color": "#f4f5f7"})
add("wood", "fill", "landcover", isin("class", "wood", "grass", "wetland"), {"fill-color": "#d3f0dc", "fill-opacity": 0.75, "fill-antialias": False})
add("sand", "fill", "landcover", isin("class", "sand"), {"fill-color": "#f8efd2"})
add("ice", "fill", "landcover", isin("class", "ice"), {"fill-color": "#ffffff"})
add("commercial", "fill", "landuse", isin("class", "commercial", "retail"), {"fill-color": "#fcf5e5"}, minzoom=12)
add("industrial", "fill", "landuse", isin("class", "industrial", "railway"), {"fill-color": "#eceef2"}, minzoom=12)
add("school", "fill", "landuse", isin("class", "school", "university", "college", "kindergarten"), {"fill-color": "#e9eef8"}, minzoom=12)
add("hospital", "fill", "landuse", isin("class", "hospital"), {"fill-color": "#fce8e8"}, minzoom=12)
add("park", "fill", "park", ["==", ["geometry-type"], "Polygon"], {"fill-color": "#c6ecd0", "fill-opacity": 0.8})
add("pitch", "fill", "landuse", isin("class", "pitch", "stadium", "cemetery", "playground"), {"fill-color": "#c6ecd0"}, minzoom=12)
add("waterway", "line", "waterway", None, {"line-color": "#8fd6ec", "line-width": zoom(9, 0.6, 14, 2, 18, 9)}, {"line-cap": "round"})
add("water", "fill", "water", ["!=", ["get", "brunnel"], "tunnel"], {"fill-color": "#8fd6ec"})
add("aero_area", "fill", "aeroway", ["==", ["geometry-type"], "Polygon"], {"fill-color": "#e3e6ee"}, minzoom=10)
add("aero_line", "line", "aeroway", ["==", ["geometry-type"], "LineString"], {"line-color": "#ffffff", "line-width": zoom(11, 1.5, 16, 24)}, minzoom=10)
add("building", "fill", "building", None, {"fill-color": "#e4e7ec", "fill-outline-color": "#cfd4db", "fill-opacity": zoom(14.5, 0, 15.5, 1, base=1)}, minzoom=14)

# --- jalan: (id, kelas, warna, tepi, zoom awal, lebar per zoom)
YELLOW, YEDGE, WHITE, WEDGE = "#fbd774", "#e5a82b", "#ffffff", "#c9ced6"
ROADS = [
    ("service", ["service", "track"], WHITE, WEDGE, 14.5, [14.5, 0.8, 16, 3, 18, 9, 20, 22]),
    ("minor", ["minor"], WHITE, WEDGE, 12.5, [12.5, 0.6, 14, 2.4, 16, 7, 18, 18, 20, 44]),
    ("tertiary", ["tertiary"], WHITE, WEDGE, 11, [11, 0.8, 14, 4, 16, 10, 18, 24, 20, 56]),
    ("secondary", ["secondary"], WHITE, WEDGE, 9, [9, 0.8, 12, 2.6, 14, 5.5, 16, 13, 18, 28, 20, 64]),
    ("primary", ["primary"], "#fdebb3", "#e3bd5c", 7, [7, 0.7, 12, 3.4, 14, 6.5, 16, 14, 18, 30, 20, 68]),
    ("trunk", ["trunk"], YELLOW, YEDGE, 6, [6, 0.7, 12, 3.8, 14, 7, 16, 15, 18, 32, 20, 70]),
    ("motorway", ["motorway"], YELLOW, YEDGE, 5, [5, 0.7, 10, 2.6, 12, 4.4, 14, 7.5, 16, 16, 18, 34, 20, 74]),
]
LEVELS = [("tunnel", ["==", ["get", "brunnel"], "tunnel"]),
          ("road", ["!", isin("brunnel", "tunnel", "bridge")]),
          ("bridge", ["==", ["get", "brunnel"], "bridge"])]
def scaled(widths, extra=0.0):
    out = []
    for z, w in zip(widths[::2], widths[1::2]):
        ramp = w * 0.55
        out += [z, ["case", ["==", ["get", "ramp"], 1], ramp + extra, w + extra]]
    return zoom(*out)
for level, cond in LEVELS:
    fade = 0.55 if level == "tunnel" else 1
    cap = {"line-cap": "butt" if level != "road" else "round", "line-join": "round"}
    add(f"{level}_path", "line", "transportation", ["all", cond, isin("class", "path", "pedestrian")],
        {"line-color": "#b9c0ca", "line-width": zoom(15, 1, 18, 3), "line-dasharray": [2, 1.2]}, minzoom=15)
    for id, cls, color, edge, start, widths in ROADS:
        add(f"{level}_{id}_edge", "line", "transportation", ["all", cond, isin("class", *cls)],
            {"line-color": edge, "line-opacity": fade, "line-width": scaled(widths, 1.6)}, cap, minzoom=max(start, 11 if edge == WEDGE else 9))
    for id, cls, color, edge, start, widths in ROADS:
        add(f"{level}_{id}", "line", "transportation", ["all", cond, isin("class", *cls)],
            {"line-color": color if fade == 1 else "#f3f4f6", "line-width": scaled(widths)}, cap, minzoom=start)
    add(f"{level}_rail", "line", "transportation", ["all", cond, isin("class", "rail", "transit")],
        {"line-color": "#a7aeb9", "line-opacity": fade, "line-width": zoom(11, 0.6, 16, 2.2)}, minzoom=11)
    add(f"{level}_rail_ties", "line", "transportation", ["all", cond, isin("class", "rail")],
        {"line-color": "#a7aeb9", "line-opacity": fade, "line-width": zoom(14, 2.5, 18, 8), "line-dasharray": [0.25, 2.5]}, minzoom=14)
add("border_region", "line", "boundary", ["all", ["==", ["get", "admin_level"], 4], ["!=", ["get", "maritime"], 1]],
    {"line-color": "#a3a9b3", "line-width": 1, "line-dasharray": [3, 2]}, minzoom=5)
add("border_country", "line", "boundary", ["all", ["==", ["get", "admin_level"], 2], ["!=", ["get", "maritime"], 1]],
    {"line-color": "#7d838d", "line-width": zoom(2, 0.8, 8, 2)})

# --- label
def halo(color, width=1.6):
    return {"text-color": color, "text-halo-color": "#ffffff", "text-halo-width": width}
LINE = {"symbol-placement": "line", "text-field": NAME, "text-rotation-alignment": "map"}
add("name_waterway", "symbol", "waterway", None, halo("#2a7f9e", 1), {**LINE, "text-font": ITAL, "text-size": 12}, minzoom=13)
add("name_minor", "symbol", "transportation_name", isin("class", "minor", "service", "tertiary"), halo("#4d5359"),
    {**LINE, "text-font": REG, "text-size": zoom(14, 11.5, 17, 14.5, base=1)}, minzoom=14)
add("name_major", "symbol", "transportation_name", isin("class", "secondary", "primary", "trunk", "motorway"), halo("#3c4043"),
    {**LINE, "text-font": REG, "text-size": zoom(12, 12, 17, 16, base=1)}, minzoom=12)
add("shield", "symbol", "transportation_name", ["all", ["has", "ref"], ["<=", ["get", "ref_length"], 6]], {"text-color": "#3c4043"},
    {"icon-image": ["concat", "road_", ["get", "ref_length"]], "icon-rotation-alignment": "viewport",
     "symbol-placement": ["step", ["zoom"], "point", 11, "line"], "symbol-spacing": 400, "text-field": ["get", "ref"],
     "text-font": REG, "text-rotation-alignment": "viewport", "text-size": 10}, minzoom=9)

# Kelompok tempat; gambar bulatnya (poi_*) dibuat oleh aplikasi.
GROUPS = [
    ("food", "#d9650b", ["restaurant", "fast_food", "cafe", "bar", "beer", "bakery", "ice_cream"]),
    ("shop", "#2f6fdb", ["shop", "grocery", "clothing_store", "alcohol_shop", "gift", "hairdresser", "laundry", "butcher", "car", "fuel"]),
    ("health", "#d93a3a", ["hospital", "pharmacy", "doctors", "dentist", "veterinary"]),
    ("park", "#1d8a45", ["park", "garden", "golf", "stadium", "pitch", "playground", "zoo", "campsite", "picnic_site", "swimming"]),
    ("sight", "#0f8a96", ["attraction", "museum", "monument", "castle", "art_gallery", "theatre", "cinema", "amusement_park", "aquarium"]),
    ("lodging", "#c2378a", ["lodging"]),
    ("transit", "#3f63b5", ["bus", "railway", "airport", "ferry", "harbor", "rail"]),
]
OTHER = "#667085"
color, icon = ["match", ["get", "class"]], ["match", ["get", "class"]]
for name, c, classes in GROUPS:
    color += [classes, c]; icon += [classes, f"poi_{name}"]
color.append(OTHER); icon.append("poi_other")
NOISE = ["!", isin("class", "parking", "bicycle_parking", "waste_basket", "toilets", "entrance", "gate", "bollard", "drinking_water", "information", "shelter", "bicycle_rental")]
for id, start, rank in [("poi_far", 14, ["all", ["<", ["get", "rank"], 5], ["!", isin("class", "bus")]]),
                        ("poi_mid", 15.5, ["all", [">=", ["get", "rank"], 5], ["<", ["get", "rank"], 18], ["!", isin("class", "bus")]]),
                        ("poi_near", 16.5, ["any", [">=", ["get", "rank"], 18], isin("class", "bus")])]:
    add(id, "symbol", "poi", ["all", ["has", "name"], NOISE, rank],
        {"text-color": color, "text-halo-color": "#ffffff", "text-halo-width": 1.6},
        {"icon-image": icon, "text-field": NAME, "text-font": REG, "text-size": 12.5, "text-anchor": "top",
         "text-offset": [0, 0.8], "text-max-width": 8, "text-padding": 4, "symbol-sort-key": ["get", "rank"]}, minzoom=start)
add("airport", "symbol", "aerodrome_label", ["has", "iata"], halo("#3f63b5"),
    {"icon-image": "poi_transit", "text-field": NAME, "text-font": REG, "text-size": 13, "text-anchor": "top",
     "text-offset": [0, 0.8], "text-max-width": 9}, minzoom=9)
add("name_water", "symbol", "water_name", None, halo("#2a7f9e", 1), {"text-field": NAME, "text-font": ITAL, "text-size": 13, "text-max-width": 6})

def place(id, classes, size, color, font=REG, lo=0, hi=24, extra=None):
    add(id, "symbol", "place", ["all", isin("class", *classes)] + ([extra] if extra else []), halo(color, 1.8),
        {"text-field": NAME, "text-font": font, "text-size": size, "text-max-width": 8, "symbol-sort-key": ["coalesce", ["get", "rank"], 99]},
        minzoom=lo, maxzoom=hi)
place("place_area", ["neighbourhood", "quarter", "hamlet", "isolated_dwelling"], zoom(13, 12, 16, 15, base=1), "#5f6368", lo=13.5, hi=17)
place("place_suburb", ["suburb", "village"], zoom(10, 11.5, 15, 17, base=1), "#4a4f55", lo=10.5, hi=16.5)
place("place_town", ["town"], zoom(7, 12, 14, 20, base=1), "#33373b", lo=7, hi=15)
place("place_region", ["state", "province"], zoom(4, 11, 8, 15, base=1), "#6b7178", lo=4.5, hi=9)
place("place_city", ["city"], zoom(3, 12, 7, 16, 13, 26, base=1), "#202124", BOLD, lo=3, hi=14)
place("place_country", ["country"], zoom(1, 11, 6, 19, base=1), "#202124", BOLD, lo=1, hi=8)

style = {"version": 8, "name": "Tenere",
         "sources": {"openmaptiles": {"type": "vector", "url": "https://tiles.openfreemap.org/planet"}},
         "sprite": "https://tiles.openfreemap.org/sprites/ofm_f384/ofm",
         "glyphs": "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf", "layers": layers}
root = pathlib.Path(__file__).resolve().parent.parent
(root / "app/src/main/assets/map_style.json").write_text(json.dumps(style, separators=(",", ":")))
print(len(layers), "layers;", {f"poi_{n}": c for n, c, _ in GROUPS} | {"poi_other": OTHER})
