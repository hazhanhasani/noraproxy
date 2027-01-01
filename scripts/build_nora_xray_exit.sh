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
upstream=2588aa7d8eb8879a05ba98f263d13faf4facdaf1
mobile=v0.0.0-20261117202452-47699113848a
expected=704564f96d393c88ae39825310b076824b229078d94d2f377ceb9abadd873f4c
test "$(git -C "$source" rev-parse HEAD)" = "$upstream"
test -z "$(git -C "$source" status --porcelain --untracked-files=normal)"
test "$(go version | awk '{print $3}')" = go1.27.5
export GOTOOLCHAIN=local
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/29.0.14206865"
test -d "$ANDROID_NDK_HOME"
export PATH="$(go env GOPATH)/bin:$PATH"
mkdir -p "$(go env GOPATH)/pkg/gomobile" "$(dirname "$output")" "$notices"
(cd "$source" && echo '847ea212809db83359836b8011f9078bae275fbaa1e42f6b4bc1a7c3d8e35887  go.mod' | sha256sum --check && echo 'bf487366a5abeca5255cf7bf9370a7f4017604d698f013c55579aef47d163eca  go.sum' | sha256sum --check)
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
cp "$src/nora_exit.go" "$src/nora_exit_test.go" "$source/"
python3 -c 'import json,sys; print(json.load(open(sys.argv[1])),end="")' "$src/controller-v26.12.11.patch.json" > "$tmp/controller.patch"
git -C "$source" apply --check "$tmp/controller.patch"
git -C "$source" apply "$tmp/controller.patch"
python3 "$src/stage_assets.py" "$original" "$source"
go install "golang.org/x/mobile/cmd/gomobile@$mobile"
go install "golang.org/x/mobile/cmd/gobind@$mobile"
(cd "$source" && go mod download && go mod verify && go test -mod=readonly -run '^TestNoraExit' -count=1 -v . && gomobile bind -v -target=android/arm,android/arm64,android/386,android/amd64 -androidapi 24 -trimpath -ldflags='-s -w -buildid= -checklinkname=0' -o "$output" . && git diff --exit-code -- go.mod go.sum)
python3 "$src/stage_assets.py" "$original" "$source" --rebuilt "$output"
python3 "$src/abi_manifest.py" manifest "$output" "$original" "$tmp/controller.patch" "$src/nora_exit.go" "$tmp/manifest.json" "$upstream" "Go 1.27.5; mobile $mobile; NDK 29.0.14206865; Android API 24"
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
