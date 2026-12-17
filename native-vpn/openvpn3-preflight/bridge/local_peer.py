from pathlib import Path
import socket
import sys

nonce = Path(sys.argv[1]).read_bytes()
assert len(nonce) == 32
with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as peer:
    peer.bind(("198.18.96.1", 21543))
    peer.settimeout(30)
    Path(sys.argv[2]).touch()
    request, client = peer.recvfrom(128)
    if client[0] != "198.18.96.2":
        raise SystemExit("Local OpenVPN fixture: unexpected source, dropped without reply")
    if request != nonce:
        raise SystemExit("Local OpenVPN fixture: wrong nonce, dropped without reply")
    assert peer.sendto(b"reply:" + nonce, client) == len(nonce) + 6
