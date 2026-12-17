#!/usr/bin/env bash
# Disposable GitHub-hosted CI identities only. No credential outside the scratch runner.
set -euo pipefail
[[ "${RUNNER_ENVIRONMENT:-}" == github-hosted && "${GITHUB_ACTIONS:-}" == true ]]
peer=$1
assets=$2
umask 077
openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj /CN=NoraAndroidFixtureCA \
  -keyout "$peer/ca.key" -out "$peer/ca.crt" >/dev/null 2>&1
for identity in server client; do
  printf 'extendedKeyUsage=%sAuth\nkeyUsage=digitalSignature,keyEncipherment\n' "$identity" > "$peer/$identity.ext"
  openssl req -new -newkey rsa:2048 -nodes -subj "/CN=nora-$identity" \
    -keyout "$peer/$identity.key" -out "$peer/$identity.csr" >/dev/null 2>&1
  openssl x509 -req -days 1 -in "$peer/$identity.csr" -CA "$peer/ca.crt" -CAkey "$peer/ca.key" \
    -extfile "$peer/$identity.ext" -out "$peer/$identity.crt" >/dev/null 2>&1
done
python3 -c 'import secrets; print(secrets.token_hex(16),end="")' > "$peer/nonce"
cp "$peer/"{ca.crt,client.crt,client.key,nonce} "$assets/"
