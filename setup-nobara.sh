#!/usr/bin/env bash
# ==============================================================================
# Kinetic Client - Phase 1: Nobara Linux (Fedora 41+ / DNF5) Bootstrap
# Installs: Git, GitHub CLI, C/C++ Toolchains, Wayland/X11/Mesa/Vulkan/PipeWire
#           Native Headers, Java 25 (OpenJDK 25 / GraalVM 25), and Gradle 8.12.1
# ==============================================================================

set -euo pipefail

echo "[Kinetic-Bootstrap] Updating Nobara/Fedora package metadata..."
sudo dnf update -y

echo "[Kinetic-Bootstrap] Installing core build tools & C/C++ compilers (DNF5 compatible)..."
sudo dnf group install -y development-tools c-development || \
sudo dnf install -y @development-tools @c-development || true

sudo dnf install -y \
    git \
    gh \
    curl \
    wget \
    zip \
    unzip \
    tar \
    gzip \
    make \
    automake \
    autoconf \
    libtool \
    cmake \
    ninja-build \
    gcc \
    gcc-c++ \
    clang \
    llvm \
    lld \
    pkgconf-pkg-config

echo "[Kinetic-Bootstrap] Installing OpenGL 4.6, Vulkan, Wayland, X11, GLFW, and PipeWire headers..."
sudo dnf install -y \
    mesa-libGL-devel \
    mesa-libGLU-devel \
    mesa-libEGL-devel \
    mesa-vulkan-drivers \
    vulkan-loader-devel \
    vulkan-headers \
    vulkan-tools \
    wayland-devel \
    wayland-protocols-devel \
    libxkbcommon-devel \
    libX11-devel \
    libXcursor-devel \
    libXrandr-devel \
    libXinerama-devel \
    libXi-devel \
    libXxf86vm-devel \
    libXext-devel \
    glfw-devel \
    openal-soft-devel \
    pipewire-devel \
    pipewire-alsa \
    pipewire-pulseaudio \
    alsa-lib-devel \
    pulseaudio-libs-devel \
    freetype-devel \
    fontconfig-devel

echo "[Kinetic-Bootstrap] Installing SDKMAN for Java 25 & Gradle 8.12.1 management..."
if [ ! -d "$HOME/.sdkman" ]; then
    curl -s "https://get.sdkman.io" | bash
fi

# Source SDKMAN in current subshell (disable strict nounset temporarily for SDKMAN internals)
set +u
source "$HOME/.sdkman/bin/sdkman-init.sh"

echo "[Kinetic-Bootstrap] Resolving latest Java 25 distribution..."
JAVA25_IDENTIFIER=$(sdk list java | grep -oE "25(\.[0-9]+)*(\.ea\.[0-9]+)?-(open|graalce|graal|tem|zulu)" | head -n 1 || true)

if [ -z "$JAVA25_IDENTIFIER" ]; then
    JAVA25_IDENTIFIER="25-open"
fi

echo "[Kinetic-Bootstrap] Installing Java ($JAVA25_IDENTIFIER) and Gradle 8.12.1..."
yes | sdk install java "$JAVA25_IDENTIFIER" || true
sdk default java "$JAVA25_IDENTIFIER" || true

yes | sdk install gradle 8.12.1 || true
sdk default gradle 8.12.1 || true
set -u

echo "[Kinetic-Bootstrap] Configuring persistent environment variables in ~/.bashrc..."
if ! grep -q "KINETIC_CLIENT_ENV" "$HOME/.bashrc"; then
    cat << 'ENVEOF' >> "$HOME/.bashrc"

# --- KINETIC_CLIENT_ENV ---
export SDKMAN_DIR="$HOME/.sdkman"
[[ -s "$HOME/.sdkman/bin/sdkman-init.sh" ]] && source "$HOME/.sdkman/bin/sdkman-init.sh"
export _JAVA_OPTIONS="-Dawt.useSystemAAFontSettings=on -Dswing.aatext=true"
export __GL_THREADED_OPTIMIZATIONS=1
export __GL_SYNC_TO_VBLANK=0
export vblank_mode=0
ENVEOF
fi

echo "[Kinetic-Bootstrap] Verifying installed toolchains..."
set +u
source "$HOME/.sdkman/bin/sdkman-init.sh"
set -u
java -version
gradle --version
gh --version

echo "[Kinetic-Bootstrap] Nobara Linux Environment Ready for Kinetic Client."
