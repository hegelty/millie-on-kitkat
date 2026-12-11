#!/usr/bin/env python3
"""Apply the two 0.2.7-style checks to the 2.14.3 ARMv7 m7a asset."""

import argparse
import copy
import hashlib
from pathlib import Path
import re
import struct
import subprocess
from zipfile import ZipFile, ZipInfo


ORIGINAL = "703e9ee2cef92b595b9327aefa8f222c19e2bf171a4b9dcd53d220e3987644e0"
PATCHED = "93369dc8ed94c4f90dc9f32678ba3f69fec58e5cff8b6eb4e3fcb0118645d1cb"
SIGNATURE = re.compile(r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC))", re.I)


def decrypt(asset):
    split = min(1024, len(asset) - 88)
    metadata = asset[split:split + 88]
    output = subprocess.run(
        ["openssl", "enc", "-d", "-aes-256-cbc",
         "-K", metadata[8:40].hex(), "-iv", metadata[40:56].hex(), "-nopad"],
        input=asset[:split] + asset[split + 88:], capture_output=True, check=True,
    ).stdout
    size = struct.unpack("<I", metadata[:4])[0]
    if hashlib.md5(output[:size]).hexdigest().encode("ascii") != metadata[56:88]:
        raise ValueError("m7a plaintext checksum mismatch")
    return bytearray(output[:size]), metadata


def encrypt(plain, template):
    metadata = bytearray(template)
    struct.pack_into("<I", metadata, 0, len(plain))
    metadata[56:88] = hashlib.md5(plain).hexdigest().encode("ascii")
    padding = bytes([32]) * ((16 - len(plain) % 16) % 16)
    ciphertext = subprocess.run(
        ["openssl", "enc", "-aes-256-cbc",
         "-K", metadata[8:40].hex(), "-iv", metadata[40:56].hex(), "-nopad"],
        input=bytes(plain) + padding, capture_output=True, check=True,
    ).stdout
    split = min(1024, len(ciphertext))
    return ciphertext[:split] + bytes(metadata) + ciphertext[split:]


def patch(asset):
    if hashlib.sha256(asset).hexdigest() != ORIGINAL:
        raise ValueError("Expected the official 2.14.3.0 ARMv7 m7a asset")
    plain, metadata = decrypt(asset)
    for offset, before, after in (
        (0x2BCA56, "00f0b9f8", "012000bf"),
        (0xBFCC4, "aad000eb", "0000a0e1"),
    ):
        if plain[offset:offset + 4] != bytes.fromhex(before):
            raise ValueError(f"Unexpected instruction at 0x{offset:x}")
        plain[offset:offset + 4] = bytes.fromhex(after)
    result = encrypt(plain, metadata)
    if hashlib.sha256(result).hexdigest() != PATCHED:
        raise ValueError("Unexpected patched m7a checksum")
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    with ZipFile(args.input) as src:
        asset = patch(src.read("assets/m7a"))
        with ZipFile(args.output, "w") as out:
            for entry in src.infolist():
                if SIGNATURE.fullmatch(entry.filename):
                    continue
                out.writestr(copy.copy(entry), asset if entry.filename == "assets/m7a"
                              else src.read(entry))
    print(hashlib.sha256(args.output.read_bytes()).hexdigest())


if __name__ == "__main__":
    main()
