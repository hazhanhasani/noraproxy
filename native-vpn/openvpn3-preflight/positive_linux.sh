#!/usr/bin/env bash
# Run only on GitHub's dedicated disposable Linux VM. No external VPN peer.
set -euo pipefail
[[ "${RUNNER_ENVIRONMENT:-}" == github-hosted && "${GITHUB_ACTIONS:-}" == true ]]
client_exe=$(realpath "$1")
fixture=$(mktemp -d)
srv="nora-ovpn-s-$$"
cli="nora-ovpn-c-$$"
srv_created=0 cli_created=0
cleanup() {
  set +e
  if [[ "$cli_created" == 1 ]]; then
    sudo ip netns pids "$cli" | xargs -r sudo kill
    sudo ip netns delete "$cli"
  fi
  if [[ "$srv_created" == 1 ]]; then
    sudo ip netns pids "$srv" | xargs -r sudo kill
    sudo ip netns delete "$srv"
  fi
  rm -rf "$fixture"
}
trap cleanup EXIT
test -c /dev/net/tun || sudo modprobe tun
test -c /dev/net/tun
openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj /CN=NoraPrivateTestCA \
  -keyout "$fixture/ca.key" -out "$fixture/ca.crt" >/dev/null 2>&1
for identity in server client; do
  printf 'extendedKeyUsage=%sAuth\nkeyUsage=digitalSignature,keyEncipherment\n' "$identity" > "$fixture/$identity.ext"
  openssl req -new -newkey rsa:2048 -nodes -subj "/CN=nora-$identity" \
    -keyout "$fixture/$identity.key" -out "$fixture/$identity.csr" >/dev/null 2>&1
  openssl x509 -req -days 1 -in "$fixture/$identity.csr" -CA "$fixture/ca.crt" -CAkey "$fixture/ca.key" \
    -extfile "$fixture/$identity.ext" -out "$fixture/$identity.crt" >/dev/null 2>&1
done
sudo ip netns add "$srv"; srv_created=1
sudo ip netns add "$cli"; cli_created=1
sudo ip link add ns1 netns "$srv" type veth peer name ns2 netns "$cli"
sudo ip -n "$srv" addr add 192.0.2.1/30 dev ns1
sudo ip -n "$cli" addr add 192.0.2.2/30 dev ns2
sudo ip -n "$srv" link set ns1 up
sudo ip -n "$cli" link set ns2 up
sudo ip -n "$srv" link set lo up
sudo ip -n "$cli" link set lo up
test -z "$(sudo ip -n "$srv" route show default)"
test -z "$(sudo ip -n "$cli" route show default)"
test -z "$(sudo ip -n "$cli" route show 198.18.96.0/24)"
sudo ip netns exec "$srv" timeout 35s openvpn --local 192.0.2.1 --port 1194 --proto udp4 \
  --dev tun --topology subnet --server 198.18.96.0 255.255.255.0 --disable-dco \
  --dh none --ca "$fixture/ca.crt" --cert "$fixture/server.crt" --key "$fixture/server.key" \
  --remote-cert-tls client --data-ciphers AES-256-GCM --cipher AES-256-GCM --verb 3 >"$fixture/server.log" 2>&1 &
for attempt in {1..50}; do
  if grep -Fq 'Initialization Sequence Completed' "$fixture/server.log"; then break; fi
  sleep .2
done
grep -Fq 'Initialization Sequence Completed' "$fixture/server.log" || { tail -25 "$fixture/server.log"; exit 1; }
nonce=$(python3 -c 'import secrets; print(secrets.token_hex(16))')
sudo ip netns exec "$srv" timeout 26s python3 - "$nonce" "$fixture/ready" <<'PY' &
import pathlib, socket, sys
expected = sys.argv[1].encode("ascii")
with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as peer:
    peer.bind(("198.18.96.1", 21543))
    pathlib.Path(sys.argv[2]).touch()
    request, client = peer.recvfrom(128)
    assert request == expected and client[0].startswith("198.18.96.")
    peer.sendto(b"reply:" + expected, client)
PY
peer_pid=$!
for attempt in {1..30}; do test ! -f "$fixture/ready" || break; sleep .1; done
test -f "$fixture/ready"
sudo ip netns exec "$cli" timeout 25s "$client_exe" "$fixture" "$nonce" || { tail -25 "$fixture/server.log"; exit 1; }
wait "$peer_pid"
test -z "$(sudo ip -n "$cli" route show default)"
test -z "$(sudo ip -n "$cli" route show 198.18.96.0/24)"
if sudo ip -n "$cli" link show type tun | grep -q .; then echo 'Client TUN remained after stop' >&2; exit 1; fi
echo 'Linux client stopped and its isolated TUN/route were removed'
