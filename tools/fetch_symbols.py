#!/usr/bin/env python3
"""Downloads Material Symbols (Outlined, weight 400) as Android vector drawables into app/src/main/res/drawable/ic_<name>.xml.
Usage (repo root):  python3 tools/fetch_symbols.py add refresh settings ...
Browse names at https://fonts.google.com/icons  (use the snake_case name, e.g. left_panel_close).
Icons are Apache-2.0 licensed (google/material-design-icons)."""
import re
import sys
import urllib.request

DEFAULT = ["add", "refresh", "arrow_back", "arrow_forward", "settings", "left_panel_close", "view_sidebar", "bookmark_add", "bookmark_added",
           "content_copy", "inventory_2", "close", "expand_more", "description", "home"]
BASE = "https://raw.githubusercontent.com/google/material-design-icons/master/symbols/android/{n}/materialsymbolsoutlined/{n}_24px.xml"

for name in (sys.argv[1:] or DEFAULT):
    xml = urllib.request.urlopen(BASE.format(n=name), timeout=20).read().decode()
    xml = re.sub(r'\s*android:tint="[^"]*"', '', xml)  # the theme-attribute tint can't be resolved by Compose; Icon() tints instead
    with open(f"app/src/main/res/drawable/ic_{name}.xml", "w") as f:
        f.write(xml)
    print("ok", name)
