#!/usr/bin/env bash
set -euo pipefail

VERSION="${1:?version is required}"
REPO="${2:?repository owner/name is required}"
BASE="${3:-signed}"
TAG="v$VERSION"
FILE="NoraProxy-$VERSION.apk"
RECEIPT="NoraProxy-$VERSION.telegram.json"
PENDING="NoraProxy-$VERSION.telegram.pending.json"
TEMP="${RUNNER_TEMP:-/tmp}"
RECEIPT_FILE="$TEMP/$RECEIPT"

fail() {
  echo "::error::$*" >&2
  exit 1
}

[[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || fail "Invalid release version"
[[ "$REPO" =~ ^[a-zA-Z0-9_.-]+/[a-zA-Z0-9_.-]+$ ]] || fail "Invalid repository"
[[ "${NORA_TG_CHANNEL_ID:-@noraproxy}" == '@noraproxy' ]] || fail "Unexpected channel"

# A failed asset lookup must never be treated as permission to send.
release=$(gh release view "$TAG" --repo "$REPO" --json tagName,isDraft,isPrerelease,assets)
jq -e --arg tag "$TAG" --arg apk "$FILE" '
  .tagName == $tag and .isDraft == false and .isPrerelease == false and
  (.assets | type == "array") and
  any(.assets[]; .name == $apk) and any(.assets[]; .name == ($apk + ".sha256"))
' <<< "$release" >/dev/null || fail "Expected a stable published $TAG with APK and checksum"

has_asset() {
  jq -e --arg name "$1" 'any(.assets[]; .name == $name)' <<< "$release" >/dev/null
}

if ! has_asset "$RECEIPT" && has_asset "$PENDING"; then
  fail "Unconfirmed Telegram delivery for $TAG. Check the channel and recovery receipt before retrying."
fi

# Always use the bytes of the published release, even on a manual rerun.
mkdir -p "$BASE"
work=$(mktemp -d "$BASE/telegram.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
gh release download "$TAG" --repo "$REPO" --pattern "$FILE" --pattern "$FILE.sha256" --dir "$work"
apk_args=(--version "$VERSION" --repo "$REPO" --apk "$work/$FILE" --checksum "$work/$FILE.sha256")
sha=$(python3 scripts/telegram_release.py verify "${apk_args[@]}")

report_receipt() {
  local id
  id=$(jq -er --arg tag "$TAG" --arg sha "$sha" '
    select(.tag == $tag and .apk_sha256 == $sha) | .message_id |
    select(type == "number" and . > 0 and . == floor)
  ' "$1") || fail "Invalid receipt for $TAG. Check the channel. Do not resend."
  printf 'Telegram %s [@noraproxy/%s](https://t.me/noraproxy/%s)\n' "$TAG" "$id" "$id" |
    tee -a "${GITHUB_STEP_SUMMARY:-/dev/null}"
}

if has_asset "$RECEIPT"; then
  gh release download "$TAG" --repo "$REPO" --pattern "$RECEIPT" --dir "$work"
  report_receipt "$work/$RECEIPT"
  echo "Already posted $TAG. Skipping duplicate."
  exit 0
fi

for key in NORA_TG_API_ID NORA_TG_API_HASH NORA_TG_BOT_TOKEN; do
  [[ -n "${!key:-}" ]] || fail "Telegram not sent. Missing GitHub secret $key."
done

python3 scripts/telegram_release.py caption \
  --version "$VERSION" --repo "$REPO" --output "$work/caption.html"
python3 -m pip install --disable-pip-version-check --quiet 'telethon==1.45.0'

# A unique release asset reserves this tag across runs. Never overwrite it.
# Retain the marker if Telegram or receipt storage returns an uncertain result.
jq -n --arg tag "$TAG" --arg sha "$sha" --arg run "${GITHUB_RUN_ID:-}" \
  '{tag:$tag, apk_sha256:$sha, run_id:$run}' > "$work/$PENDING"
gh release upload "$TAG" "$work/$PENDING" --repo "$REPO" ||
  fail "Could not reserve $TAG. No Telegram send attempted."
python3 scripts/telegram_release.py send "${apk_args[@]}" \
  --caption "$work/caption.html" --receipt "$RECEIPT_FILE"
report_receipt "$RECEIPT_FILE"
gh release upload "$TAG" "$RECEIPT_FILE" --repo "$REPO" ||
  fail "Telegram accepted the APK. Restore the recovery receipt without resending."
gh release delete-asset "$TAG" "$PENDING" --repo "$REPO" --yes ||
  echo "::warning::Receipt saved. The temporary marker could not be removed."
