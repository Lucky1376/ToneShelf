#!/usr/bin/env bash
set -euo pipefail

format=${1:?Expected deb, rpm, or portable}
version=${2:?Expected release version}
destination=${3:?Expected destination directory}
if [[ ! $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
    echo "Expected a stable version in X.Y.Z format" >&2
    exit 1
fi

arch=$(uname -m)
case $arch in
    x86_64)
        package_arch=amd64
        tool_hash=ed4ce84f0d9caff66f50bcca6ff6f35aae54ce8135408b3fa33abfc3cb384eb0
        runtime_hash=2fca8b443c92510f1483a883f60061ad09b46b978b2631c807cd873a47ec260d
        ;;
    aarch64)
        package_arch=arm64
        tool_hash=f0837e7448a0c1e4e650a93bb3e85802546e60654ef287576f46c71c126a9158
        runtime_hash=00cbdfcf917cc6c0ff6d3347d59e0ca1f7f45a6df1a428a0d6d8a78664d87444
        ;;
    *) echo "Unsupported Linux architecture: $arch" >&2; exit 1 ;;
esac

mkdir -p "$destination"
destination=$(realpath "$destination")
scratch=$(mktemp -d)
trap 'rm -r -- "$scratch"' EXIT
binaries=desktop/build/compose/binaries/main
image=$binaries/app/ToneShelf
test -x "$image/bin/ToneShelf"
test -f "$image/lib/runtime/lib/server/libjvm.so"

copy_image() {
    local target=$1 package=$2
    cp -a "$image" "$target"
    local config=$target/lib/app/ToneShelf.cfg
    grep -qx '\[JavaOptions\]' "$config"
    sed -i "/^\[JavaOptions\]$/a java-options=-Dtoneshelf.package=$package" "$config"
    grep -Fxq "java-options=-Dtoneshelf.package=$package" "$config"
}

package_for_distro() {
    local distro=$1 dependencies=$2
    shift 2
    local resources=$scratch/resources
    local jdk
    jdk=$(dirname "$(dirname "$(realpath "$(command -v jpackage)")")")
    jmod extract --dir "$scratch/jmod" "$jdk/jmods/jdk.jpackage.jmod"
    local templates=$scratch/jmod/classes/jdk/jpackage/internal/resources
    mkdir "$resources"
    # Install shortcuts without requiring a configured desktop during package setup.
    if [[ $format == deb ]]; then
        sed 's@^DESKTOP_COMMANDS_INSTALL$@install -Dm0644 /opt/toneshelf/lib/toneshelf-ToneShelf.desktop /usr/share/applications/toneshelf-ToneShelf.desktop@' \
            "$templates/template.postinst" > "$resources/postinst"
        sed 's@^DESKTOP_COMMANDS_UNINSTALL$@rm -f -- /usr/share/applications/toneshelf-ToneShelf.desktop@' \
            "$templates/template.prerm" > "$resources/prerm"
        grep -q '^install -Dm0644 ' "$resources/postinst"
        grep -q '^rm -f -- ' "$resources/prerm"
    else
        sed -e 's/^DESKTOP_COMMANDS_INSTALL$/:/' \
            -e 's/^DESKTOP_COMMANDS_UNINSTALL$/:/' \
            -e '/^cp -r %{_sourcedir}APPLICATION_DIRECTORY\//a install -Dm0644 "%{buildroot}APPLICATION_DIRECTORY/lib/toneshelf-ToneShelf.desktop" "%{buildroot}/usr/share/applications/toneshelf-ToneShelf.desktop"' \
            "$templates/template.spec" > "$resources/toneshelf.spec"
        grep -q '^install -Dm0644 ' "$resources/toneshelf.spec"
    fi
    local packaged_image=$scratch/ToneShelf
    copy_image "$packaged_image" "$format"
    jpackage --type "$format" --name ToneShelf --app-version "$version" --app-image "$packaged_image" \
        --dest "$scratch" --resource-dir "$resources" --linux-package-name toneshelf --linux-app-release 1 \
        --linux-shortcut --linux-menu-group 'AudioVideo;Audio;Player;' \
        --linux-package-deps "$dependencies" --vendor "ToneShelf contributors" \
        --description "Music player for your local collection and music servers" \
        --license-file LICENSE "$@"
    local packages=("$scratch/"*."$format")
    [[ ${#packages[@]} == 1 && -f ${packages[0]} ]]
    mv "${packages[0]}" "$destination/ToneShelf-$version-$distro-$package_arch.$format"
}

case $format in
    deb)
        package_for_distro debian \
            "ca-certificates, libasound2, libatk1.0-0, libatk-bridge2.0-0, libatspi2.0-0, libcairo2, libcups2, libdbus-1-3, libdrm2, libegl1, libfontconfig1, libfreetype6, libgbm1, libgl1, libnspr4, libnss3, libpango-1.0-0, libpulse0, libsecret-tools, libudev1, libva2, libva-drm2, libx11-6, libxcb1, libxcb-shm0, libxcomposite1, libxdamage1, libxext6, libxfixes3, libxi6, libxkbcommon0, libxrandr2, libxrender1, libxtst6" \
            --linux-deb-maintainer toneshelf@users.noreply.github.com --linux-app-category sound
        ;;
    rpm)
        package_for_distro fedora \
            "ca-certificates, alsa-lib, at-spi2-atk, at-spi2-core, cairo, cups-libs, dbus-libs, fontconfig, freetype, libdrm, libglvnd-egl, libglvnd-glx, libsecret, libva, libX11, libxcb, libXcomposite, libXdamage, libXext, libXfixes, libXi, libxkbcommon, libXrandr, libXrender, libXtst, mesa-libgbm, nspr, nss, pango, pulseaudio-libs, systemd-libs" \
            --linux-rpm-license-type GPL-3.0-or-later --linux-app-category Audio
        ;;
    portable)
        cp "$binaries/portable/ToneShelf-$version-linux-$package_arch.zip" \
            "$destination/ToneShelf-$version-linux-$package_arch.zip"

        appdir=$scratch/ToneShelf.AppDir
        mkdir -p "$appdir/opt"
        copy_image "$appdir/opt/ToneShelf" appimage
        cp desktop/assets/toneshelf.png "$appdir/toneshelf.png"
        cp LICENSE desktop/THIRD_PARTY_NOTICES.md "$appdir/"
        cat > "$appdir/AppRun" <<'SH'
#!/bin/sh
exec "$(dirname "$0")/opt/ToneShelf/bin/ToneShelf" "$@"
SH
        chmod +x "$appdir/AppRun"
        cat > "$appdir/toneshelf-ToneShelf.desktop" <<'DESKTOP'
[Desktop Entry]
Type=Application
Name=ToneShelf
Exec=ToneShelf %f
Icon=toneshelf
Categories=AudioVideo;Audio;Player;
Terminal=false
DESKTOP
        curl --fail --silent --show-error --location --retry 4 --retry-all-errors --connect-timeout 15 --max-time 120 \
            "https://github.com/AppImage/appimagetool/releases/download/1.9.1/appimagetool-$arch.AppImage" \
            --output "$scratch/appimagetool"
        curl --fail --silent --show-error --location --retry 4 --retry-all-errors --connect-timeout 15 --max-time 120 \
            "https://github.com/AppImage/type2-runtime/releases/download/20251108/runtime-$arch" \
            --output "$scratch/runtime"
        printf '%s  %s\n' "$tool_hash" "$scratch/appimagetool" "$runtime_hash" "$scratch/runtime" | sha256sum --check
        chmod +x "$scratch/appimagetool"
        APPIMAGE_EXTRACT_AND_RUN=1 ARCH="$arch" "$scratch/appimagetool" --no-appstream \
            --runtime-file "$scratch/runtime" "$appdir" "$destination/ToneShelf-$version-$arch.AppImage"
        ;;
    *) echo "Expected deb, rpm, or portable" >&2; exit 1 ;;
esac
