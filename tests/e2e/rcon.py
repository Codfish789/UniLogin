#!/usr/bin/env python3
"""Tiny Minecraft 1.6.4 RCON client (auth + single command) for scratch smoke tests."""
import socket
import struct
import sys
import time


def send_packet(sock, req_id, ptype, payload):
    data = struct.pack("<ii", req_id, ptype) + payload.encode("utf-8") + b"\x00\x00"
    sock.sendall(struct.pack("<i", len(data)) + data)


def recv_packet(sock):
    hdr = b""
    while len(hdr) < 4:
        chunk = sock.recv(4 - len(hdr))
        if not chunk:
            return None, None, None
        hdr += chunk
    length = struct.unpack("<i", hdr)[0]
    body = b""
    while len(body) < length:
        chunk = sock.recv(length - len(body))
        if not chunk:
            return None, None, None
        body += chunk
    rid, ptype = struct.unpack("<ii", body[:8])
    payload = body[8:-2].decode("utf-8", "replace")
    return rid, ptype, payload


def run(host, port, password, command):
    s = socket.create_connection((host, int(port)), timeout=8)
    send_packet(s, 1, 3, password)
    rid, ptype, payload = recv_packet(s)
    if rid == -1:
        print("RCON AUTH FAILED")
        return 1
    send_packet(s, 2, 2, command)
    try:
        rid, ptype, payload = recv_packet(s)
        print(payload)
    except socket.timeout:
        print("(no response)")
    s.close()
    return 0


if __name__ == "__main__":
    if len(sys.argv) >= 5:
        sys.exit(run(sys.argv[1], sys.argv[2], sys.argv[3], " ".join(sys.argv[4:])))
    print("usage: rcon.py host port password command...")
    sys.exit(2)
