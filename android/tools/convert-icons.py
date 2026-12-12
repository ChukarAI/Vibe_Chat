#!/usr/bin/env python3
"""Convert Solar Bold Duotone + Phosphor Fill SVGs to VectorDrawable XML.

Combined icon set (2026-12-12 decision): Solar Bold Duotone is primary;
Phosphor Fill covers instant-recognition affordances (mic, send, plus,
search, more, close, check). Output files keep the existing
ic_keyline_<name>.xml names so no Kotlin call site changes.

Usage: convert-icons.py <solar-svgs-dir> <phosphor-fill-dir>
  solar-svgs-dir: .../packages/core/svgs (category/BoldDuotone/*.svg)
  phosphor-fill-dir: .../raw/fill (bold/ sibling used too, 256 grid)
"""
import re
import sys
from pathlib import Path

# name -> ("solar", solar-name) | ("phosphor", phosphor-name)
# Fill where the glyph is plain; Bold where Fill is a boxed/capsule glyph
# (plus/check/x/dots in Fill are filled squares — wrong for bare affordances).
PHOSPHOR = {
    "mic": ("fill", "microphone"), "mic_wide": ("fill", "microphone"),
    "mic_off": ("fill", "microphone-slash"),
    "send": ("fill", "paper-plane-tilt"),
    "send_horizontal": ("fill", "paper-plane-right"),
    "plus": ("bold", "plus"), "circle_plus": ("fill", "plus-circle"),
    "search": ("fill", "magnifying-glass"),
    "more_horizontal": ("bold", "dots-three"),
    "more_vertical": ("bold", "dots-three-vertical"),
    "x": ("bold", "x"), "check": ("bold", "check"),
}
SOLAR = {
    "activity": "pulse-2", "arrow_down_to_line": "download-minimalistic",
    "arrow_left": "arrow-left", "arrow_right": "arrow-right",
    "arrow_up": "arrow-up", "arrow_up_down": "sort-vertical",
    "award": "medal-ribbons-star", "badge_check": "verified-check",
    "battery_medium": "battery-half", "bin": "trash-bin-trash",
    "bluetooth": "bluetooth", "bot": "bot", "bot_message": "chat-round-dots",
    "brain": "brain", "camera": "camera", "chart_scatter": "chart-scatter",
    "chevron_down": "alt-arrow-down", "chevron_right": "alt-arrow-right",
    "circle_ban": "forbidden-circle", "circle_check": "check-circle",
    "circle_dashed": "circle-dashed", "circle_stop": "stop-circle",
    "circuit_board": "cpu-bolt", "clipboard_copy": "clipboard-copy",
    "cloud_download": "cloud-download", "code": "code",
    "compass": "compass", "copy": "copy", "cpu": "cpu",
    "download": "download", "eye": "eye", "file_search": "file-search",
    "file_text": "document-text", "files": "documents",
    "filter": "filter", "folder": "folder", "folder_open": "folder-open",
    "folder_plus": "folder-plus", "folder_tree": "folder-tree",
    "gauge": "speedometer-middle", "git_branch": "git-branch",
    "globe": "global", "grid_2x2": "grid-2x2", "hard_drive": "ssd-square",
    "history": "history", "image": "gallery", "image_plus": "gallery-plus",
    "info": "info-circle", "key": "key", "key_round": "key-minimalistic",
    "keyboard": "keyboard", "list": "list", "list_filter": "list-down",
    "list_nested": "list-collapse", "list_sort": "sort-from-top-to-bottom",
    "loader_circle": "loader", "maximize": "maximize", "menu": "hamburger-menu",
    "message": "chat-square", "message_circle": "chat-round",
    "message_sparkles": "chat-round-like", "message_square": "chat-square",
    "message_square_plus": "chat-square-plus", "monitor": "monitor",
    "moon": "moon", "package": "box", "palette": "palette",
    "panel_left": "panel-left", "paperclip": "paperclip", "pause": "pause",
    "pen": "pen", "pen_line": "pen-new-square", "pin": "pin",
    "play": "play", "plug": "plug-circle", "plug_zap": "bolt-circle",
    "puzzle": "puzzle", "refresh_cw": "refresh", "reply": "reply",
    "rocket": "rocket", "rotate_ccw": "undo-left-round",
    "router": "wi-fi-router", "scan": "scanner", "scan_search": "scanner-2",
    "server": "server", "server_off": "server-off", "settings": "settings",
    "share": "share", "shield": "shield", "shield_alert": "shield-warning",
    "shield_check": "shield-check", "sliders_horizontal": "tuning-2",
    "smartphone": "smartphone", "sparkles": "sparkles", "square": "stop",
    "square_arrow_out_up_right": "square-share-line", "sun": "sun",
    "sun_moon": "moon-stars", "terminal": "programming",
    "thermometer": "thermometer", "thermometer_sun": "temperature",
    "triangle_alert": "danger-triangle", "trophy": "cup-star",
    "upload": "upload", "user_cog": "user-cog", "users": "users-group-rounded",
    "video": "videocamera", "volume": "volume-loud", "volume_x": "volume-off",
    "wifi": "wi-fi", "wrench": "wrench", "zap": "bolt",
}

PATH_RE = re.compile(r"<path\b([^>]*)/?>", re.S)
ATTR_RE = re.compile(r'([\w-]+)="([^"]*)"')


def paths(svg: str):
    # Walk tokens so <g opacity="0.5"> duotone groups inherit to children.
    out, group_opacity = [], []
    for tok in re.finditer(r"<(/?)(g|path)\b([^>]*?)(/?)>", svg, re.S):
        closing, tag, attrs, selfclose = tok.groups()
        a = dict(ATTR_RE.findall(attrs))
        if tag == "g":
            if closing:
                if group_opacity: group_opacity.pop()
            elif not selfclose:
                group_opacity.append(a.get("opacity"))
            continue
        if "d" not in a:
            continue
        if a.get("fill") == "none" and "stroke" not in a:
            continue
        if "opacity" not in a and group_opacity and group_opacity[-1]:
            a["opacity"] = group_opacity[-1]
        out.append(a)
    return out


def vector(paths_xml: str, viewport: int, note: str) -> str:
    return f'''<?xml version="1.0" encoding="utf-8"?>
<!-- {note} -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="{viewport}"
    android:viewportHeight="{viewport}">
{paths_xml}</vector>
'''


def solar_xml(svg: str, src: str) -> str:
    lines = []
    for a in paths(svg):
        alpha = a.get("opacity")
        fill_type = ' android:fillType="evenOdd"' if a.get("fill-rule") == "evenodd" else ""
        alpha_attr = f' android:fillAlpha="{alpha}"' if alpha else ""
        if "stroke" in a:  # rare stroked path in duotone set
            lines.append(
                f'    <path android:pathData="{a["d"]}"'
                f' android:strokeWidth="{a.get("stroke-width", "1.5")}"'
                f' android:strokeColor="?android:attr/colorControlNormal"'
                f' android:strokeLineCap="round" android:strokeLineJoin="round"'
                f'{alpha_attr.replace("fillAlpha", "strokeAlpha")} />')
        else:
            lines.append(
                f'    <path android:pathData="{a["d"]}"'
                f' android:fillColor="?android:attr/colorControlNormal"'
                f'{alpha_attr}{fill_type} />')
    return vector("\n".join(lines) + "\n", 24,
                  f"Solar Bold Duotone '{src}' (CC BY 4.0, 480 Design), "
                  "converted by android/tools/convert-icons.py; duotone layer "
                  "keeps its own fillAlpha.")


def phosphor_xml(svg: str, src: str, style: str) -> str:
    lines = []
    for a in paths(svg):
        if "stroke" in a:
            lines.append(
                f'    <path android:pathData="{a["d"]}"'
                f' android:strokeWidth="{a.get("stroke-width", "24")}"'
                f' android:strokeColor="?android:attr/colorControlNormal"'
                f' android:strokeLineCap="round" android:strokeLineJoin="round" />')
        else:
            lines.append(
                f'    <path android:pathData="{a["d"]}"'
                f' android:fillColor="?android:attr/colorControlNormal" />')
    for tag, attrs in re.findall(r"<(line|polyline|circle)\b([^>]*)/>", svg):
        a = dict(ATTR_RE.findall(attrs))
        if tag == "line":
            d = f'M{a["x1"]},{a["y1"]}L{a["x2"]},{a["y2"]}'
        elif tag == "polyline":
            pts = a["points"].split()
            d = "M" + "L".join(f"{pts[i]},{pts[i+1]}"
                                for i in range(0, len(pts), 2))
        else:  # circle -> two arcs
            cx, cy, r = float(a["cx"]), float(a["cy"]), float(a["r"])
            d = (f"M{cx-r},{cy}a{r},{r} 0 1,0 {2*r},0"
                 f"a{r},{r} 0 1,0 {-2*r},0Z")
            lines.append(
                f'    <path android:pathData="{d}"'
                f' android:fillColor="?android:attr/colorControlNormal" />')
            continue
        lines.append(
            f'    <path android:pathData="{d}"'
            f' android:strokeWidth="{a.get("stroke-width", "24")}"'
            f' android:strokeColor="?android:attr/colorControlNormal"'
            f' android:strokeLineCap="round" android:strokeLineJoin="round" />')
    return vector("\n".join(lines) + "\n", 256,
                  f"Phosphor {style} '{src}' (MIT), converted by "
                  "android/tools/convert-icons.py.")


def main() -> int:
    solar_dir, phos_dir = Path(sys.argv[1]), Path(sys.argv[2])
    out_dir = Path(__file__).resolve().parent.parent / \
        "app/src/main/res/drawable"
    solar_index = {p.stem: p for p in solar_dir.rglob("BoldDuotone/*.svg")}
    missing = []
    for name, src in sorted(SOLAR.items()):
        p = solar_index.get(src)
        if p is None:
            missing.append(f"solar {name} -> {src}")
            continue
        (out_dir / f"ic_keyline_{name}.xml").write_text(
            solar_xml(p.read_text(), src))
    for name, (style, src) in sorted(PHOSPHOR.items()):
        p = phos_dir.parent / style / f"{src}-{style}.svg"
        if not p.exists():
            missing.append(f"phosphor {name} -> {style}/{src}")
            continue
        (out_dir / f"ic_keyline_{name}.xml").write_text(
            phosphor_xml(p.read_text(), src, style))
    existing = {p.stem.removeprefix("ic_keyline_")
                for p in out_dir.glob("ic_keyline_*.xml")}
    unmapped = existing - set(SOLAR) - set(PHOSPHOR)
    print(f"solar {len(SOLAR)} phosphor {len(PHOSPHOR)} "
          f"existing {len(existing)} unmapped {sorted(unmapped)}")
    if missing:
        print("MISSING:", *missing, sep="\n  ")
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
