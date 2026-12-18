#!/usr/bin/env python3
"""Membuat halaman situs (docs/privacy.html, docs/terms.html) dari PRIVACY.md dan TERMS.md di root repo.

Jalankan dari mana saja: python3 docs/buat-situs.py  (butuh paket `markdown`: pip install markdown)
Situs diterbitkan lewat GitHub Pages (sumber: cabang utama, folder /docs). Beranda: docs/index.html (tulis tangan).
Setiap kali PRIVACY.md atau TERMS.md berubah, jalankan skrip ini lalu commit hasilnya supaya situs ikut sama.
"""
import pathlib, re
import markdown

ROOT = pathlib.Path(__file__).resolve().parent.parent
DOCS = ROOT / "docs"
REPO = "https://github.com/dumul17/dumulbungkus"

TEMPLATE = """<!doctype html>
<html lang="id">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{title} — Bungkus</title>
<link rel="icon" href="logo.png">
<style>
:root {{ --bg:#fff; --fg:#1d1d1f; --mute:#5f6368; --line:#e3e3e8; --link:#1a56db; }}
@media (prefers-color-scheme: dark) {{ :root {{ --bg:#121317; --fg:#e8e8ec; --mute:#a0a3ab; --line:#2a2c33; --link:#8ab4f8; }} }}
html {{ background:var(--bg); color:var(--fg); }}
body {{ font:16px/1.65 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif; max-width:46rem; margin:0 auto; padding:1rem 1.1rem 4rem; }}
a {{ color:var(--link); }}
nav {{ display:flex; gap:1rem; flex-wrap:wrap; align-items:center; padding:.5rem 0 1rem; border-bottom:1px solid var(--line); margin-bottom:1.5rem; }}
nav img {{ width:28px; height:28px; border-radius:6px; }}
nav b {{ margin-right:auto; }}
h1 {{ font-size:1.6rem; }} h2 {{ margin-top:2.2rem; font-size:1.3rem; border-top:1px solid var(--line); padding-top:1.2rem; }}
h3 {{ font-size:1.05rem; margin-top:1.6rem; }}
code {{ background:var(--line); padding:.1em .35em; border-radius:4px; font-size:.92em; }}
hr {{ border:0; border-top:1px solid var(--line); margin:2rem 0; }}
footer {{ margin-top:3rem; color:var(--mute); font-size:.9rem; }}
</style>
</head>
<body>
<nav><img src="logo.png" alt=""><b><a href="./" style="text-decoration:none;color:inherit">Bungkus</a></b>
<a href="privacy.html">Kebijakan Privasi</a><a href="terms.html">Ketentuan Layanan</a><a href="{repo}">GitHub</a></nav>
<main>
{body}
</main>
<footer>Bungkus bersumber terbuka (GPL-3.0). Halaman ini dibuat otomatis dari <a href="{repo}/blob/main/{src}">{src}</a>.</footer>
</body>
</html>
"""

LINKS = {
    "PRIVACY.md": "privacy.html",
    "TERMS.md": "terms.html",
    "LICENSE": REPO + "/blob/main/LICENSE",
}


def build(src: str, out: str, title: str) -> None:
    text = (ROOT / src).read_text(encoding="utf-8")
    body = markdown.markdown(text, extensions=["extra", "sane_lists"])
    for old, new in LINKS.items():
        body = body.replace(f'href="{old}"', f'href="{new}"')
    (DOCS / out).write_text(TEMPLATE.format(title=title, body=body, src=src, repo=REPO), encoding="utf-8")
    print("ok", out)


if __name__ == "__main__":
    build("PRIVACY.md", "privacy.html", "Kebijakan Privasi")
    build("TERMS.md", "terms.html", "Ketentuan Layanan")
