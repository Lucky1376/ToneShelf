"""Build the bilingual GitHub release from a CHANGELOG section and verified assets."""

import argparse
import re
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("repository")
    parser.add_argument("version")
    parser.add_argument("changelog", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--android-code", required=True, type=int)
    parser.add_argument("assets", nargs="+")
    args = parser.parse_args()

    notes = args.changelog.read_text(encoding="utf-8").strip()
    for lang in ("en", "ru"):
        if notes.count(f'<a name="{lang}"></a>') != 1:
            parser.error(f"Missing or duplicate changelog section: {lang}")
    # CHANGELOG nests headings under the version. Releases have their own title.
    notes = re.sub(r"^#(?=##+ )", "", notes, flags=re.MULTILINE)
    # GitHub Releases already renders a newline as a break, unlike CHANGELOG.md.
    notes = notes.replace("<br>\n", "\n")

    tag = f"ToneShelf-v{args.version}"
    prefix = f"ToneShelf-{args.version}"
    downloads = f"https://github.com/{args.repository}/releases/download/{tag}"
    docs = f"https://raw.githubusercontent.com/{args.repository}/{tag}/docs"
    assets = set(args.assets)

    def url(asset):
        if asset not in assets:
            parser.error(f"Missing release asset {asset}")
        return f"{downloads}/{asset}"

    def button(asset, image, label):
        return f'<a href="{url(asset)}"><img src="{image}" height="28" alt="{label}"></a>'

    lines = [
        '<p align="center">',
        f'  <img src="{docs}/toneshelf-hero.svg" width="880" alt="ToneShelf">',
        '</p>',
        '',
        '<p align="center"><a href="#en">English</a> · <a href="#ru">Русский</a> · <a href="#downloads">Downloads / Сборки</a></p>',
        '',
        '<a name="downloads"></a>',
        '',
        '## Downloads / Сборки',
        '',
        '| Platform / Платформа | Download / Скачать |',
        '| --- | --- |',
    ]

    def row(platform, buttons):
        lines.append(f"| **{platform}** | {' '.join(buttons)} |")

    def desktop(suffix, icon, label):
        return button(prefix + suffix, f"{docs}/badges/{icon}.svg", label)

    row("Windows x64", [
        desktop(".exe", "exe-x64", "EXE x64"),
        desktop(".msi", "msi-x64", "MSI x64"),
        desktop("-windows-x64.zip", "portable-zip-x64", "Portable ZIP x64"),
    ])
    for label, arch, appimage in (("x64", "amd64", "x86_64"), ("ARM64", "arm64", "aarch64")):
        icon = label.lower()
        row(f"Linux {label}", [
            desktop(f"-debian-{arch}.deb", f"deb-{icon}", f"DEB {label}"),
            desktop(f"-fedora-{arch}.rpm", f"rpm-{icon}", f"RPM {label}"),
            desktop(f"-{appimage}.AppImage", f"appimage-{icon}", f"AppImage {label}"),
            desktop(f"-linux-{arch}.zip", f"portable-zip-{icon}", f"Portable ZIP {label}"),
        ])

    android = []
    for abi in ("arm64-v8a", "armeabi-v7a"):
        apk = f"ToneShelf-Android-{args.version}-{abi}-{args.android_code}.apk"
        image = (f"https://img.shields.io/badge/APK-{abi.replace('-', '--')}-B1DFC8"
                 "?style=flat&labelColor=2C2533&logo=android&logoColor=B1DFC8")
        android.append(button(apk, image, f"APK {abi}"))
    row("Android 11+", android)

    source = url(f"{prefix}-source.tar.gz")
    checksums = url("SHA256SUMS")
    row("Files / Файлы", [f"[Source / Исходники]({source}) · [SHA256SUMS / Контрольные суммы]({checksums})"])
    body = "\n".join([*lines, "", notes, ""])
    # Both shipped updaters keep the first 24,000 UTF-16 code units.
    if len(body.replace("\n", "\r\n").encode("utf-16-le")) // 2 > 24_000:
        parser.error("The release notes would be truncated in ToneShelf")
    args.output.write_text(body, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    main()
