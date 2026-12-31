"""Generate fixed Android landscape vectors and catalog from Nora's audited shared build inputs."""
from pathlib import Path
import json
import math
import re
import sys
import shutil
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
DESIGN = ROOT / "design" / "nora-dynamic-themes"
NS = "http://schemas.android.com/apk/res/android"
ROLES = {"far": "#526792B7", "mid": "#7D264970", "near": "#AA102945", "glow": "#9DECC579"}
SLUG = re.compile(r"[a-z][a-z0-9]*(?:-[a-z0-9]+)*")

def _read(name):
    return json.loads((DESIGN / name).read_text(encoding="utf-8"))

def _slug(value):
    if not isinstance(value, str) or not SLUG.fullmatch(value) or len(value) > 48:
        raise ValueError("Invalid shared catalog slug")
    return value

def _country(value):
    if not isinstance(value, str) or not re.fullmatch(r"[A-Z]{2}", value) or value == "ZZ":
        raise ValueError("Invalid shared catalog country")
    return value

def _number(value, low, high):
    if type(value) not in (int, float) or not math.isfinite(value) or not low <= value <= high:
        raise ValueError("Invalid shared catalog number")
    return repr(float(value))

def prepare_nora_theme_geography(src):
    src = Path(src)
    catalog = _read("location-catalog.json")
    artwork = _read("scenes.json")
    if catalog["schemaVersion"] != 1 or artwork["schema"] != 1 or artwork["viewBox"] != [0, 0, 320, 180]:
        raise ValueError("Unsupported Nora location or artwork schema")
    cities, regions = catalog["cities"], catalog["regions"]
    if not 1 <= len(cities) <= 64 or not 1 <= len(regions) <= 64:
        raise ValueError("Unexpected shared location size")
    city_ids = [_slug(r["id"]) for r in cities]
    pairs = [(_country(r["country"]), _slug(r["region"])) for r in regions]
    if len(set(city_ids)) != len(city_ids) or len(set(pairs)) != len(pairs):
        raise ValueError("Duplicate shared location")
    scene_ids = sorted(set(city_ids + [_slug(r["sceneId"]) for r in regions]))
    if "nora" in scene_ids or any(s not in artwork["scenes"] for s in scene_ids):
        raise ValueError("Unknown geographic artwork")
    package = src / "java/com/v2ray/ang/ui/main"
    package.mkdir(parents=True, exist_ok=True)
    lines = ["package com.v2ray.ang.ui.main", "", "// Generated from the attributed shared catalog.",
             "internal object NoraAndroidThemeCatalog {", "    val cities = listOf("]
    for city in cities:
        lat = _number(city["latitude"], -90, 90)
        lon = _number(city["longitude"], -180, 180)
        radius = _number(city["radiusKm"], .1, 50)
        lines.append(f'        NoraThemeCity("{_slug(city["id"])}", "{_country(city["country"])}", '
                     f'"{_slug(city["region"])}", {lat}, {lon}, {radius}),')
    lines.extend(["    )", "    val regionScenes = mapOf("])
    for region in regions:
        lines.append(f'        ("{_country(region["country"])}" to "{_slug(region["region"])}") to '
                     f'"{_slug(region["sceneId"])}",')
    lines.extend(["    )", "}", ""])
    (package / "NoraAndroidThemeCatalog.kt").write_text("\n".join(lines), encoding="utf-8")
    atmosphere_ids = "snow rain fog spring autumn new_year sun winter_clear dust yalda night nowruz".split()
    atmosphere_drawable = src / "res/drawable-nodpi"
    atmosphere_drawable.mkdir(parents=True, exist_ok=True)
    globe = DESIGN / "globe" / "nora_globe.png"
    if not globe.is_file() or globe.stat().st_size > 650 * 1024:
        raise ValueError("Missing or oversized Nora globe")
    shutil.copyfile(globe, atmosphere_drawable / "nora_globe.png")
    spin = DESIGN / "globe" / "nora_globe_spin.jpg"
    if not spin.is_file() or spin.stat().st_size > 1900 * 1024:
        raise ValueError("Missing or oversized Nora globe rotation atlas")
    shutil.copyfile(spin, atmosphere_drawable / "nora_globe_spin.jpg")
    for i in range(3):
        hd = DESIGN / "globe" / f"nora_globe_hd_{i}.jpg"
        if not hd.is_file() or hd.stat().st_size > 1800 * 1024:
            raise ValueError(f"Missing or oversized Nora high-detail globe atlas: {i}")
        shutil.copyfile(hd, atmosphere_drawable / hd.name)
    for key in atmosphere_ids:
        image = DESIGN / "atmospheres" / f"{key}.jpg"
        if not image.is_file() or image.stat().st_size > 96 * 1024:
            raise ValueError(f"Missing or oversized atmosphere: {key}")
        shutil.copyfile(image, atmosphere_drawable / f"nora_atmosphere_{key}.jpg")
    (package / "NoraAndroidThemeArt.kt").write_text("\n".join([
        "package com.v2ray.ang.ui.main", "", "import com.v2ray.ang.R", "",
        "// Generated static drawable IDs; no file paths or remotely supplied vector code.",
        "internal fun noraRegionalDrawable(sceneId: String): Int? = when (sceneId) {",
        *(f'    "{s}" -> R.drawable.nora_theme_{s.replace("-", "_")}' for s in scene_ids),
        "    else -> null", "}", "",
        "internal fun noraAtmosphereDrawable(sceneId: String): Int? = when (sceneId) {",
        *(f'    "{key}" -> R.drawable.nora_atmosphere_{key}' for key in atmosphere_ids),
        "    else -> null", "}", ""
    ]), encoding="utf-8")
    drawable = src / "res/drawable"
    drawable.mkdir(parents=True, exist_ok=True)
    ET.register_namespace("android", NS)
    def attrs(**values):
        return {f"{{{NS}}}{k}": str(v) for k, v in values.items()}
    for scene in scene_ids:
        vector = ET.Element("vector", attrs(width="320dp", height="180dp", viewportWidth=320, viewportHeight=180))
        layers = artwork["scenes"][scene]["layers"]
        if not 1 <= len(layers) <= 6:
            raise ValueError("Unexpected vector layer count")
        for layer in layers:
            role, path = layer["role"], layer["d"]
            if role not in ROLES or not isinstance(path, str) or len(path) > 4000 or not re.fullmatch(r"[MLQZ\d .-]+", path):
                raise ValueError("Unsupported static artwork")
            ET.SubElement(vector, "path", attrs(pathData=path, fillColor=ROLES[role]))
        ET.ElementTree(vector).write(drawable / f'nora_theme_{scene.replace("-", "_")}.xml', encoding="utf-8")
    source = catalog["attribution"]
    licenses = src / "assets/licenses"
    licenses.mkdir(parents=True, exist_ok=True)
    (licenses / "Nora-Theme-GeoNames.txt").write_text("\n".join([
        "Nora Dynamic Themes geographic catalog", source["name"], source["license"], source["terms"],
        *source["sources"], source["modification"], ""
    ]), encoding="utf-8")

if __name__ == "__main__":
    prepare_nora_theme_geography(Path(sys.argv[1]))
