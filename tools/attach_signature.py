"""Apply an offline APK Signature Block to one exact unsigned, aligned APK (non-ZIP64).
Always run apksigner verify --print-certs and check the expected certificate afterwards.
"""
from pathlib import Path
from hashlib import sha256
from struct import pack, unpack_from
import base64
import json
import sys

def layout(data):
    eocd = data.rfind(b"PK\x05\x06", -65557)
    if eocd < 0 or eocd + 22 + unpack_from("<H", data, eocd + 20)[0] != len(data):
        raise ValueError("Invalid ZIP trailer")
    size, offset = unpack_from("<II", data, eocd+12)
    if offset + size != eocd or data[offset:offset+4] != b"PK\x01\x02":
        raise ValueError("Expected ordinary APK central directory")
    return offset, eocd

def attach(data, block):
    offset, end = layout(data)
    if block[-16:] != b"APK Sig Block 42" or len(block) > 1048576:
        raise ValueError("Invalid signing block")
    return data[:offset] + block + data[offset:end+16] + pack("<I", offset+len(block)) + data[end+20:]

if __name__ == "__main__":
    src, meta, dst = map(Path, sys.argv[1:])
    data = src.read_bytes()
    proof = json.loads(meta.read_text())
    if sha256(data).hexdigest() != proof["before"]:
        sys.exit("Unsigned APK mismatch")
    output = attach(data,base64.b64decode(proof["block"],validate=True))
    if sha256(output).hexdigest() != proof["after"]:
        sys.exit("Signed APK mismatch")
    dst.write_bytes(output)
