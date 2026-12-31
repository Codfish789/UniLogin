#!/usr/bin/env python3
import os, socket, struct, sys, time
HOST = "127.0.0.1"; PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 25581
PASS = os.environ["RCON_PASSWORD"]
def pkt(rid, typ, body):
    b = body.encode("utf-8") + b"\x00\x00"
    return struct.pack("<iii", len(b) + 8, rid, typ) + b
def recv(s):
    hdr = b""
    while len(hdr) < 4:
        c = s.recv(4 - len(hdr))
        if not c: raise EOFError()
        hdr += c
    n = struct.unpack("<i", hdr)[0]
    data = b""
    while len(data) < n:
        c = s.recv(n - len(data))
        if not c: raise EOFError()
        data += c
    rid, typ = struct.unpack("<ii", data[:8])
    return rid, typ, data[8:-2].decode("utf-8", "replace")
def main():
    s = socket.create_connection((HOST, PORT), timeout=10)
    s.sendall(pkt(1, 3, PASS))
    rid, typ, _ = recv(s)
    if rid == -1: print("AUTH FAILED"); return 1
    out = []
    for i, cmd in enumerate(sys.argv[2:], start=2):
        s.sendall(pkt(i, 2, cmd))
        rid, typ, body = recv(s)
        print(body)
        out.append(body)
    return 0
if __name__ == "__main__":
    sys.exit(main())