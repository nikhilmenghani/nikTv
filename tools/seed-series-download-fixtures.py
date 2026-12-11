"""Private, generated-video BitTorrent fixtures; loopback only, no trackers or discovery.

python tools/seed-series-download-fixtures.py --prepare
python tools/seed-series-download-fixtures.py --serve
ADB reverse tcp:19094 tcp:19094, then push the two descriptors into the isolated
regression app's files/series-download-{1,2}.torrent. Instrumentation arguments are
written to build/series-download-fixture/test-args.json. Stop by creating STOP in
that same fixture directory. The peer never downloads, resolves DNS or fetches media.
"""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import shutil
import socketserver
import struct
import subprocess
import threading

REPO = Path(__file__).resolve().parents[1]
ROOT = REPO / "build" / "series-download-fixture"
PIECE = 64 * 1024
PORT = 19094


def bencode(value):
    if isinstance(value, int):
        return b"i" + str(value).encode() + b"e"
    if isinstance(value, bytes):
        return str(len(value)).encode() + b":" + value
    if isinstance(value, str):
        return bencode(value.encode())
    if isinstance(value, dict):
        return b"d" + b"".join(bencode(key) + bencode(value[key]) for key in sorted(value)) + b"e"
    raise TypeError(type(value))


def prepare():
    ROOT.mkdir(parents=True, exist_ok=True)
    video = ROOT / "generated.mp4"
    if not video.exists():
        ffmpeg = shutil.which("ffmpeg")
        if not ffmpeg:
            raise SystemExit("ffmpeg is required to generate the silent local fixture")
        subprocess.run([ffmpeg, "-hide_banner", "-loglevel", "error", "-y",
                        "-f", "lavfi", "-i", "testsrc2=size=320x180:rate=24",
                        "-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo", "-t", "80",
                        "-c:v", "libx264", "-preset", "ultrafast", "-b:v", "350k", "-g", "48",
                        "-c:a", "aac", "-b:a", "32k", "-movflags", "+faststart", str(video)], check=True)
    payload = video.read_bytes()
    pieces = b"".join(hashlib.sha1(payload[offset:offset + PIECE]).digest()
                      for offset in range(0, len(payload), PIECE))
    records = []
    for number in (1, 2):
        info = {"length": len(payload), "name": f"NikTV.Fixture.S01E{number:02}.mp4",
                "piece length": PIECE, "pieces": pieces, "private": 1}
        descriptor = ROOT / f"series-download-{number}.torrent"
        descriptor.write_bytes(bencode({"info": info}))
        records.append({"name": info["name"], "info_hash": hashlib.sha1(bencode(info)).hexdigest(),
                        "descriptor": str(descriptor), "video": str(video), "pieces": len(pieces) // 20})
    arguments = {"torrent_peer_port": str(PORT),
                 "series_download_sha256": hashlib.sha256(payload).hexdigest(),
                 "torrent_download_prefix_sha256": hashlib.sha256(payload[:32768]).hexdigest(),
                 "torrent_prefix_sha256": hashlib.sha256(payload[:32768]).hexdigest()}
    (ROOT / "test-args.json").write_text(json.dumps(arguments, indent=2))
    manifest = {"port": PORT, "bytes": len(payload), "arguments": arguments, "files": records}
    (ROOT / "ready.json").write_text(json.dumps(manifest, indent=2))
    return manifest


def serve(manifest):
    if (ROOT / "STOP").exists():
        raise SystemExit("Remove this fixture directory's STOP file before starting the peer")
    torrents = {bytes.fromhex(row["info_hash"]): row for row in manifest["files"]}
    served = {row["info_hash"]: 0 for row in manifest["files"]}
    lock = threading.Lock()

    class Peer(socketserver.BaseRequestHandler):
        def read(self, size):
            output = bytearray()
            while len(output) < size:
                chunk = self.request.recv(size - len(output))
                if not chunk:
                    raise EOFError()
                output.extend(chunk)
            return bytes(output)

        def send(self, body):
            self.request.sendall(struct.pack(">I", len(body)) + body)

        def handle(self):
            self.request.settimeout(30)
            try:
                handshake = self.read(68)
                if handshake[:20] != b"\x13BitTorrent protocol":
                    return
                row = torrents.get(handshake[28:48])
                if row is None:
                    return
                self.request.sendall(b"\x13BitTorrent protocol" + b"\0" * 8 + handshake[28:48] + b"-NTFIX1-000000000001")
                count = row["pieces"]
                bitfield = bytearray(b"\xff" * ((count + 7) // 8))
                if count % 8:
                    bitfield[-1] = 0xff << (8 - count % 8) & 0xff
                self.send(b"\x05" + bitfield)
                self.send(b"\x01")  # unchoke
                with Path(row["video"]).open("rb") as source:
                    while True:
                        size = struct.unpack(">I", self.read(4))[0]
                        if size > 1024 * 1024:
                            return
                        if size == 0:
                            continue
                        message = self.read(size)
                        if message[0] == 6 and len(message) == 13:
                            index, begin, length = struct.unpack(">III", message[1:])
                            offset = index * PIECE + begin
                            if index >= count or begin >= PIECE or length > 128 * 1024 or offset + length > manifest["bytes"]:
                                return
                            source.seek(offset)
                            block = source.read(length)
                            if len(block) != length:
                                return
                            self.send(b"\x07" + struct.pack(">II", index, begin) + block)
                            with lock:
                                served[row["info_hash"]] += len(block)
            except (EOFError, OSError, struct.error):
                return

    class Server(socketserver.ThreadingTCPServer):
        allow_reuse_address = True
        daemon_threads = True

    with Server(("127.0.0.1", PORT), Peer) as server:
        server.timeout = .5
        print(f"READY loopback fixture peer 127.0.0.1:{PORT}; {manifest['bytes']} bytes per generated episode", flush=True)
        while not (ROOT / "STOP").exists():
            server.handle_request()
        (ROOT / "served.json").write_text(json.dumps(served, indent=2))
        print("STOPPED controlled peer", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--prepare", action="store_true")
    parser.add_argument("--serve", action="store_true")
    options = parser.parse_args()
    if not (options.prepare or options.serve):
        parser.error("Choose --prepare and/or --serve")
    result = prepare()
    print(json.dumps(result, indent=2), flush=True)
    if options.serve:
        serve(result)
