"""Add verified downloads to a stable ToneShelf release description."""

import argparse
from pathlib import Path


PACKAGE_ROWS = (
    (
        "Windows",
        (
            (".exe", "exe-x64.svg", "EXE · x64"),
            (".msi", "msi-x64.svg", "MSI · x64"),
            ("-windows-x64.zip", "portable-zip-x64.svg", "Portable ZIP · x64"),
        ),
    ),
    (
        "Debian / Ubuntu",
        (
            ("-debian-amd64.deb", "deb-x64.svg", "DEB · x64"),
            ("-debian-arm64.deb", "deb-arm64.svg", "DEB · ARM64"),
        ),
    ),
    (
        "Fedora",
        (
            ("-fedora-amd64.rpm", "rpm-x64.svg", "RPM · x64"),
            ("-fedora-arm64.rpm", "rpm-arm64.svg", "RPM · ARM64"),
        ),
    ),
    (
        "Linux · Portable",
        (
            ("-x86_64.AppImage", "appimage-x64.svg", "AppImage · x64"),
            ("-aarch64.AppImage", "appimage-arm64.svg", "AppImage · ARM64"),
            ("-linux-amd64.zip", "portable-zip-x64.svg", "Portable ZIP · x64"),
            ("-linux-arm64.zip", "portable-zip-arm64.svg", "Portable ZIP · ARM64"),
        ),
    ),
)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("repository")
    parser.add_argument("version")
    parser.add_argument("changelog", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--android-code", required=True, type=int)
    parser.add_argument("assets", nargs="+")
    args = parser.parse_args()

    changelog = args.changelog.read_text(encoding="utf-8").strip()
    if not changelog:
        parser.error("The release changelog is empty")
    tag = f"ToneShelf-v{args.version}"
    prefix = f"ToneShelf-{args.version}"
    downloads = f"https://github.com/{args.repository}/releases/download/{tag}"
    badges = f"https://raw.githubusercontent.com/{args.repository}/{tag}/docs/badges"
    assets = set(args.assets)
    rows = ["| Platform / Платформа | Download / Скачать |", "| :--- | :--- |"]
    for platform, packages in PACKAGE_ROWS:
        links = []
        for suffix, badge, label in packages:
            asset = prefix + suffix
            if asset not in assets:
                parser.error(f"Missing release asset {asset}")
            links.append(f"[![{label}]({badges}/{badge})]({downloads}/{asset})")
        rows.append(f"| **{platform}** | {' '.join(links)} |")

    android_links = []
    for abi in ("arm64-v8a", "armeabi-v7a"):
        asset = f"ToneShelf-Android-{args.version}-{abi}-{args.android_code}.apk"
        if asset not in assets:
            parser.error(f"Missing release asset {asset}")
        android_links.append(f"[APK · {abi}]({downloads}/{asset})")
    rows.append(f"| **Android** | {' · '.join(android_links)} |")

    source = f"{prefix}-source.tar.gz"
    checksums = "SHA256SUMS"
    for asset in (source, checksums):
        if asset not in assets:
            parser.error(f"Missing release asset {asset}")
    rows.append(
        f"| **Files / Файлы** | [Source / Исходники]({downloads}/{source})"
        f" · [SHA256SUMS]({downloads}/{checksums}) |"
    )
    args.output.write_text(
        "\n".join(("## Download / Скачать", "", *rows, "", "## What’s new / Что нового", "", changelog, "")),
        encoding="utf-8",
    )


if __name__ == "__main__":
    main()
