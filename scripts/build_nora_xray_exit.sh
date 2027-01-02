#!/usr/bin/env bash
# Build the exact previously tested four-ABI modified library from corresponding source.
set -euo pipefail
if [ "$#" -ne 4 ]; then
  echo 'usage: build_nora_xray_exit.sh upstream official.aar output.aar notices-dir' >&2
  exit 2
fi
root="$(cd "$(dirname "$0")/.." && pwd)"
source="$(realpath "$1")"
original="$(realpath "$2")"
output="$(realpath -m "$3")"
notices="$(realpath -m "$4")"
src="$root/native-vpn/xray-exit-source"
upstream=3cb2f5d29ed0d70e55749a41c2e5b4eedf4e8a75
mobile=v0.0.0-20261210021432-8278c22f72ca
expected=638adcb458bdee798eb7983523a9fdbbd05469adcfd01b686604822340c19400
test "$(git -C "$source" rev-parse HEAD)" = "$upstream"
test -z "$(git -C "$source" status --porcelain --untracked-files=normal)"
test "$(go version | awk '{print $3}')" = go1.27.5
export GOTOOLCHAIN=local
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/29.0.14206865"
test -d "$ANDROID_NDK_HOME"
export PATH="$(go env GOPATH)/bin:$PATH"
mkdir -p "$(go env GOPATH)/pkg/gomobile" "$(dirname "$output")" "$notices"
(cd "$source" && echo '845e3dc4d53b72066e2cacf5eac744a6180950ee88b3beea512cc76bde0981b1  go.mod' | sha256sum --check && echo '1e90631f5c9c814b2e1d6a0e1e2eadcefbc826407da346269c6f3627cd69b839  go.sum' | sha256sum --check)
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
cp "$src/nora_exit.go" "$src/nora_exit_test.go" "$source/"
python3 -c 'import json,sys; print(json.load(open(sys.argv[1])),end="")' "$src/controller-v26.12.31.patch.json" > "$tmp/controller.patch"
git -C "$source" apply --check "$tmp/controller.patch"
git -C "$source" apply "$tmp/controller.patch"
python3 -c 'import json,sys; print(json.load(open(sys.argv[1])),end="")' "$src/compat-v26.12.31.patch.json" > "$tmp/compat.patch"
echo "1533f0d0f6f90abff3462fbfb72ad69f32a1abb1363708bd8e1bc3b43ef8debf  $tmp/compat.patch" | sha256sum --check
git -C "$source" apply --check "$tmp/compat.patch"
git -C "$source" apply "$tmp/compat.patch"
(cd "$source" && echo 'e31477cebc03d9f3fcb56941006fc0b9d829f12009248ac92f5dbcff7eb087c8  nora_exit.go' | sha256sum --check && echo '258734c61364331a1dea67ca76c4e86b4ce33d96383d60fc0402963ff0637d5b  nora_exit_test.go' | sha256sum --check)
python3 "$src/stage_assets.py" "$original" "$source"
go install "golang.org/x/mobile/cmd/gomobile@$mobile"
go install "golang.org/x/mobile/cmd/gobind@$mobile"
(cd "$source" && go mod download && go mod verify && go test -mod=readonly -run '^TestNoraExit' -count=1 -v . && gomobile bind -v -target=android/arm,android/arm64,android/386,android/amd64 -androidapi 24 -trimpath -ldflags='-s -w -buildid= -checklinkname=0' -o "$output" . && git diff --exit-code -- go.mod go.sum)
python3 "$src/stage_assets.py" "$original" "$source" --rebuilt "$output"
python3 "$src/abi_manifest.py" manifest "$output" "$original" "$tmp/controller.patch" "$source/nora_exit.go" "$tmp/manifest.json" "$upstream" "Go 1.27.5; mobile $mobile; NDK 29.0.14206865; Android API 24"
# Report exact payload differences on failure; never accept an unverified candidate.
python3 "$src/abi_manifest.py" compare "$src/reproducible-manifest.json" "$tmp/manifest.json"
echo "$expected  $output" | sha256sum --check
cmp "$src/reproducible-manifest.json" "$tmp/manifest.json"
unzip -p "$output" classes.jar > "$tmp/classes.jar"
javap -classpath "$tmp/classes.jar" libv2ray.CoreController | grep -F 'fetchNoraExitOnce(long, java.lang.String)'
javap -classpath "$tmp/classes.jar" libv2ray.CoreController | grep -F 'noraExitGeneration()'
# Resolve the precise module source/notice obligations from the locked graph.
# The pinned Go build metadata covers the actual compiled code. Never expand the
# upstream lock with download-all (including unused test/tool-only modules).
python3 "$root/scripts/nora_xray_linked_modules.py" "$output" "$source" "$tmp/modules.json"
(cd "$source" && echo 'Verifying linked module bytes' && go mod verify &&
    echo 'Checking unchanged dependency lock' && git diff --exit-code -- go.mod go.sum)
python3 "$root/scripts/nora_xray_notices.py" "$tmp/modules.json" "$notices" "$(go env GOROOT)"
cp "$source/LICENSE" "$notices/AndroidLibXrayLite-LICENSE.txt"
cp "$src/README.md" "$notices/CorrespondingSource.md"
cp "$tmp/manifest.json" "$notices/reproducible-manifest.json"
