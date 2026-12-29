"""Refresh the README badges using public ToneShelf release statistics."""

import json
import os
from hashlib import sha256
from html import escape
from pathlib import Path
from urllib.request import Request, urlopen


ICONS = {
    "release": ("#d5b6fb", "M3 4h6l6 6-5 5-7-7z M6 6h.01"),
    "downloads": ("#ffc4ac", "M8 2v9m-4-4 4 4 4-4M2.5 12v2.5h11V12"),
    "stars": ("#f0d998", "m8 2 1.8 3.8 4.2.6-3 3 .7 4.2L8 11.6l-3.7 2 .7-4.2-3-3 4.2-.6z"),
    "license": ("#b1dfc8", "m2.5 8.5 3.4 3.2 7.6-7.4"),
    "exe": ("#ffc4ac", "M8 2v9m-4-4 4 4 4-4M2.5 12v2.5h11V12"),
    "msi": ("#d5b6fb", "M2 3.5h12v9H2zM2 6.5h12"),
    "zip": ("#b1dfc8", "M2 4h5l1.5 2H14v7H2z"),
}
LABELS = {
    "": ("Release", "Downloads", "Stars", "License"),
    ".ru": ("Релиз", "Скачивания", "Звёзды", "Лицензия"),
}
PACKAGES = (
    ("exe", ".exe", "EXE", "Run the graphical installer.", "Запустите установщик."),
    ("msi", ".msi", "MSI", "Install through Windows Installer.", "Установите через Windows Installer."),
    ("zip", "-windows-x64.zip", "Portable ZIP",
     "Extract the entire archive and run `ToneShelf.exe`.", "Распакуйте весь архив и запустите `ToneShelf.exe`."),
)


def github_pages(path):
    headers = {"Accept": "application/vnd.github+json", "User-Agent": "ToneShelf-README"}
    if token := os.environ.get("GH_TOKEN"):
        headers["Authorization"] = f"Bearer {token}"
    url = f"https://api.github.com/{path}"
    while url:
        with urlopen(Request(url, headers=headers), timeout=30) as response:
            yield json.load(response)
            url = next(
                (link.split(">;", 1)[0].strip()[1:] for link in response.headers.get("Link", "").split(",")
                 if 'rel="next"' in link),
                None,
            )


def badge_svg(kind, label, value):
    color, points = ICONS[kind]
    value_width = max(26, 13 + 8 * len(value))
    value_x = 34 + round(7.5 * len(label))
    width = value_x + value_width + 4
    title = escape(f"{label}: {value}")
    return f"""<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="32"
     viewBox="0 0 {width} 32" role="img" aria-labelledby="badge-title">
  <title id="badge-title">{title}</title>
  <rect x=".5" y=".5" width="{width - 1}" height="31" rx="15.5" fill="#2c2533" stroke="#584963"/>
  <circle cx="16" cy="16" r="11" fill="#3c3145"/>
  <path d="{points}" transform="translate(8 8)" fill="none" stroke="{color}" stroke-width="1.45"
        stroke-linecap="round" stroke-linejoin="round"/>
  <rect x="{value_x}" y="4" width="{value_width}" height="24" rx="12" fill="{color}"/>
  <g font-family="Segoe UI, DejaVu Sans, Arial, sans-serif" font-size="12">
    <text x="32" y="20" fill="#f3eaf5">{escape(label)}</text>
    <text x="{value_x + value_width / 2:g}" y="20" fill="#211828"
          font-weight="700" text-anchor="middle">{escape(value)}</text>
  </g>
</svg>
"""


def badge_link(root, kind, label, value, url, suffix=""):
    value = str(value)
    path = f"docs/badges/badge-{kind}{suffix}.svg"
    svg = badge_svg(kind, label, value)
    (root / path).write_text(svg, encoding="utf-8", newline="\n")
    revision = sha256(svg.encode("utf-8")).hexdigest()[:12]
    return f'<a href="{escape(url)}"><img src="{path}?v={revision}" alt="{escape(f"{label}: {value}")}"></a>'


def replace_block(text, name, content):
    start = f"<!-- badges:{name} -->"
    end = f"\n<!-- /badges:{name} -->"
    before, _, remaining = text.partition(start)
    _, found_end, after = remaining.partition(end)
    if not found_end:
        raise ValueError(f"Missing README badge markers for {name}")
    return f"{before}{start}\n\n{content}\n{end}{after}"


def refresh(root, releases, stars, repo="Lucky1376/ToneShelf"):
    published = [release for release in releases if not release["draft"] and release["published_at"]]
    windows = [
        release for release in published
        if any(asset["name"].lower().startswith("toneshelf-")
               and asset["name"].lower().endswith((".exe", ".msi", "-windows-x64.zip"))
               for asset in release["assets"])
    ]
    if not windows:
        raise ValueError("No published ToneShelf release with Windows packages")
    latest = max(windows, key=lambda release: release["published_at"])
    version = latest["tag_name"].removeprefix("ToneShelf-v").removeprefix("v")
    assets = latest["assets"]
    total = sum(asset["download_count"] for release in published for asset in release["assets"])
    project_url = f"https://github.com/{repo}"
    (root / "docs/badges").mkdir(parents=True, exist_ok=True)

    readmes = {
        suffix: (root / f"README{suffix}.md").read_text(encoding="utf-8")
        for suffix in LABELS
    }
    package_marker = "<!-- badges:packages -->"
    packages = []
    if any(package_marker in readme for readme in readmes.values()):
        for kind, extension, label, en, ru in PACKAGES:
            asset = next((asset for asset in assets
                          if asset["name"].lower().startswith("toneshelf-")
                          and asset["name"].lower().endswith(extension)), None)
            if asset:
                link = badge_link(root, kind, label, asset["download_count"], asset["browser_download_url"])
                packages.append((link, en, ru))

    for suffix, labels in LABELS.items():
        top = [
            badge_link(root, kind, label, value, url, suffix)
            for label, (kind, value, url) in zip(labels, (
                ("release", version, latest["html_url"]),
                ("downloads", total, f"{project_url}/releases"),
                ("stars", stars, f"{project_url}/stargazers"),
                ("license", "GPL-3.0+", "LICENSE"),
            ), strict=True)
        ]
        top.append('<a href="https://lucky1376.github.io/ToneShelf/"><img src="docs/badges/badge-website.svg" alt="Website"></a>')
        top_html = "<p align=\"center\">\n  " + "\n  ".join(top) + "\n</p>"
        readme = replace_block(readmes[suffix], "top", top_html)
        if package_marker in readme:
            rows = (["| Пакет | Как использовать |"] if suffix else ["| Package | How to use it |"])
            rows.append("| --- | --- |")
            for link, en, ru in packages:
                rows.append(f"| {link} | {ru if suffix else en} |")
            if suffix:
                rows.append(f'| [ZIP с исходниками]({latest["html_url"]}) | Скачайте исходники релиза. |')
            else:
                rows.append(f'| [Source ZIP]({latest["html_url"]}) | Download the source for that release. |')
            readme = replace_block(readme, "packages", "\n".join(rows))
        path = root / f"README{suffix}.md"
        path.write_text(readme, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    repository = os.environ.get("GITHUB_REPOSITORY", "Lucky1376/ToneShelf")
    repo_info = next(github_pages(f"repos/{repository}"))
    all_releases = [release for page in github_pages(f"repos/{repository}/releases?per_page=100")
                    for release in page]
    refresh(Path(__file__).resolve().parents[2], all_releases, repo_info["stargazers_count"], repository)
