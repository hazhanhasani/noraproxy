from pathlib import Path
import socket
import sys
import time

nonce = Path(sys.argv[1]).read_bytes()
assert len(nonce) == 32
second = (b"B" if nonce.startswith(b"A") else b"A") + nonce[1:]
suffix = (b"1" if nonce[2:3] == b"0" else b"0") + nonce[3:]
expected = iter((nonce, second, b"CA" + suffix, b"DA" + suffix))
nonce = next(expected)
deadline = time.monotonic() + 65
discarded = 0
with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as peer:
    # Receive and send only via the disposable host OpenVPN interface. Binding
    # the destination address alone does not restrict ingress on Linux.
    device = b"noraovpnqa\0"
    peer.setsockopt(socket.SOL_SOCKET, socket.SO_BINDTODEVICE, device)
    assert peer.getsockopt(socket.SOL_SOCKET, socket.SO_BINDTODEVICE, 16) == device
    peer.bind(("198.18.96.1", 21543))
    Path(sys.argv[2]).touch()
    while True:
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            raise TimeoutError("Local OpenVPN fixture: no authenticated probe datagram")
        peer.settimeout(remaining)
        request, client = peer.recvfrom(128)
        if request != nonce:
            discarded += 1
            if discarded == 1:
                print("Local OpenVPN fixture: unrelated tunnel datagram dropped", flush=True)
            continue
        if client[0] != "198.18.96.2":
            source = client[0]
            category = source if source.startswith("198.18.96.") else "outside fixture subnet"
            raise SystemExit(f"Local OpenVPN fixture: matching nonce but unexpected source ({category})")
        assert peer.sendto(b"reply:" + nonce, client) == len(nonce) + 6
        print("LOCAL_OPENVPN_PEER_TUN_ECHO_PASS", flush=True)
        nonce = next(expected, None)
        if nonce is None:
            break
