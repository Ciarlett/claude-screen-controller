#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 Ciarlett
# SPDX-License-Identifier: AGPL-3.0-only
#
# Prepara i file che non stanno nel repository: i due tunnel, compilati dai sorgenti, e il carattere.
# Serve Go e l'Android NDK. Uso: ANDROID_NDK_HOME=/percorso/ndk scripts/prepara.sh
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_NDK_HOME:?Imposta ANDROID_NDK_HOME sulla cartella del NDK}"
case "$(uname -s)" in Darwin) host=darwin-x86_64 ;; *) host=linux-x86_64 ;; esac
export CC="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$host/bin/aarch64-linux-android30-clang"
export CGO_ENABLED=1 GOOS=android GOARCH=arm64
libs="$PWD/app/src/main/jniLibs/arm64-v8a"; font="$PWD/app/src/main/res/font"; root="$PWD"
mkdir -p "$libs" "$font"
link="-s -w -extldflags=-Wl,-z,max-page-size=16384"

commit=73fc76dfd2d2
tmp="$(mktemp -d)"
echo "cloudflared $commit"
git clone -q --filter=blob:none --no-checkout https://github.com/cloudflare/cloudflared "$tmp/cloudflared"
git -C "$tmp/cloudflared" checkout -q "$commit"
git -C "$tmp/cloudflared" apply "$root/scripts/cloudflared.patch"
(cd "$tmp/cloudflared" && GOFLAGS=-mod=mod go build -trimpath -ldflags "$link -X main.Version=2026.12.0" -o "$libs/libcf.so" ./cmd/cloudflared)

echo "ngrok"
(cd tunnel-fisso && go build -trimpath -ldflags "$link" -o "$libs/libfisso.so" .)

echo "Source Serif 4"
get() {
  curl -fsSL -o "$font/$2" "https://raw.githubusercontent.com/adobe-fonts/source-serif/4.005R/TTF/SourceSerif4-$1.ttf"
  sum="$(openssl dgst -sha256 -r "$font/$2" | cut -d' ' -f1)"
  [ "$sum" = "$3" ] || { echo "Il file $2 non è quello atteso" >&2; exit 1; }
}
get Regular serif_400.ttf e5a4ee6a3d87bb9024796be390c6771e2a0eb1883dae25effaf57ca01668e24b
get Semibold serif_600.ttf 36db62940cb5728b12b1802476dc7fcf4c6c519a7bdd476ba23a4e555fc4655f
echo "Fatto. Ora: gradle :app:assembleDebug"
