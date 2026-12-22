#!/usr/bin/env python3
"""Builds the home screen entry: a small NSP that starts sdmc:/switch/TwiceCursed/TwiceCursed.nro.

usage: nsp.py --keys <prod.keys> --exefs <folder with main and main.npdm> --logo <folder with the pictures shown at the start> --romfs-tool <build_romfs> --nacp <file> --icon <jpg> --out <file.nsp>

The keys come from your own console, are only read here and must never be put in this repository. Only two are used:
header_key and key_area_key_application_00. Needs the Python package "cryptography".
"""
import argparse
import hashlib
import struct
import subprocess
import sys
import tempfile
from pathlib import Path

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import padding, rsa
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes

TITLE_ID = 0x0154574943450000  # "TWICE"; never change it, or the console sees another game
NRO = "sdmc:/switch/TwiceCursed/TwiceCursed.nro"
MEDIA = 0x200
AREA_KEY = bytes([4]) * 16  # any key will do: it is stored in the file, wrapped with the console's
PROGRAM, META, CONTROL = 0, 1, 2


def sha(b):
    return hashlib.sha256(b).digest()


def pad(b, n):
    return b + bytes(-len(b) % n)


def read_keys(path):
    keys = {}
    for line in Path(path).read_text().splitlines():
        name, eq, value = line.partition("=")
        if eq and name.strip() in ("header_key", "key_area_key_application_00"):
            keys[name.strip()] = bytes.fromhex(value.strip())
    if len(keys.get("header_key", b"")) != 32 or len(keys.get("key_area_key_application_00", b"")) != 16:
        sys.exit("The key file lacks header_key or key_area_key_application_00.")
    return keys


def pfs0(files):
    names, table, data = b"", b"", b""
    for name, content in files:
        table += struct.pack("<QQII", len(data), len(content), len(names), 0)
        names += name.encode() + b"\0"
        data += content
    names += bytes(-(16 + len(table) + len(names)) % 32)
    return b"PFS0" + struct.pack("<III", len(files), len(names), 0) + table + names + data


def fs_header(kind, hashing, encryption, info):
    return struct.pack("<HBBB3x", 2, kind, hashing, encryption) + info.ljust(0xF8, b"\0") + bytes(0x100)


def pfs0_section(files, block, encrypted=True):
    part = pfs0(files)
    table = b"".join(sha(part[i:i + block]) for i in range(0, len(part), block))
    start = len(pad(table, MEDIA))
    info = sha(table) + struct.pack("<IIQQQQ", block, 2, 0, len(table), start, len(part))
    return fs_header(1, 2, 3 if encrypted else 1, info), pad(pad(table, MEDIA) + part, MEDIA)


def romfs_section(image):
    levels = [image]
    for _ in range(5):
        below = levels[0]
        levels.insert(0, b"".join(sha(pad(below[i:i + 0x4000], 0x4000)) for i in range(0, len(below), 0x4000)))
    info, at, body = b"IVFC" + struct.pack("<III", 0x20000, 0x20, 7), 0, b""
    for level in levels:
        info += struct.pack("<QQII", at, len(level), 14, 0)
        body += pad(level, 0x4000)
        at = len(body)
    info = info.ljust(0xC0, b"\0") + sha(pad(levels[0], 0x4000))
    return fs_header(0, 3, 3, info), body


def ctr(data, offset):
    return Cipher(algorithms.AES(AREA_KEY), modes.CTR(struct.pack(">QQ", 0, offset >> 4))).encryptor().update(data)


def xts(key, data, sector_size=0x200):
    out = b""
    for i in range(0, len(data), sector_size):
        # Nintendo counts sectors big-endian, unlike everybody else
        tweak = (i // sector_size).to_bytes(16, "big")
        out += Cipher(algorithms.AES(key), modes.XTS(tweak)).encryptor().update(data[i:i + sector_size])
    return out


def nca(content, sections, keys, signer=None):
    body, table, hashes_, headers = b"", b"", b"", b""
    for header, data in sections:
        start = 0xC00 + len(body)
        table += struct.pack("<IIII", start // MEDIA, (start + len(data)) // MEDIA, 1, 0)
        hashes_ += sha(header)
        headers += header
        body += ctr(data, start) if header[4] == 3 else data
    wrap = Cipher(algorithms.AES(keys["key_area_key_application_00"]), modes.ECB()).encryptor()
    area = wrap.update(bytes(32) + AREA_KEY + bytes(16))
    main = b"NCA3" + bytes([0, content, 0, 0]) + struct.pack("<QQII", 0xC00 + len(body), TITLE_ID, 0, 0x000C1100)
    main = main.ljust(0x40, b"\0") + table.ljust(0x40, b"\0") + hashes_.ljust(0x80, b"\0") + area
    main = main.ljust(0x200, b"\0")
    second = signer.sign(main, padding.PSS(padding.MGF1(hashes.SHA256()), 32), hashes.SHA256()) if signer else bytes(0x100)
    header = bytes(0x100) + second + main + headers.ljust(0x800, b"\0")
    return xts(keys["header_key"], header) + body


def npdm(data, signer):
    """The launcher's permissions, for this title and with the key that signs the program."""
    d = bytearray(data)
    aci, _, acid, _ = struct.unpack_from("<IIII", d, 0x70)
    if d[:4] != b"META" or d[aci:aci + 4] != b"ACI0" or d[acid + 0x200:acid + 0x204] != b"ACID":
        sys.exit("main.npdm is not what was expected.")
    struct.pack_into("<Q", d, aci + 0x10, TITLE_ID)
    struct.pack_into("<QQ", d, acid + 0x210, TITLE_ID, TITLE_ID)
    d[acid + 0x100:acid + 0x200] = signer.public_key().public_numbers().n.to_bytes(0x100, "big")
    return bytes(d)


def make_romfs(tool, files):
    with tempfile.TemporaryDirectory() as t:
        folder = Path(t) / "files"
        folder.mkdir()
        for name, content in files.items():
            (folder / name).write_bytes(content)
        subprocess.run([tool, folder, Path(t) / "image"], check=True, stdout=subprocess.DEVNULL)
        return (Path(t) / "image").read_bytes()


def main():
    a = argparse.ArgumentParser()
    for name in ("keys", "exefs", "logo", "romfs-tool", "nacp", "icon", "out"):
        a.add_argument("--" + name, required=True)
    a = a.parse_args()
    keys = read_keys(a.keys)
    signer = rsa.generate_private_key(65537, 2048)

    exefs = Path(a.exefs)
    program = nca(PROGRAM, [
        pfs0_section([("main", (exefs / "main").read_bytes()), ("main.npdm", npdm((exefs / "main.npdm").read_bytes(), signer))], 0x10000),
        romfs_section(make_romfs(a.romfs_tool, {"nextNroPath": NRO.encode(), "nextArgv": NRO.encode()})),
        pfs0_section([(n, (Path(a.logo) / n).read_bytes()) for n in ("NintendoLogo.png", "StartupMovie.gif")], 0x1000, False),
    ], keys, signer)

    card = bytearray(Path(a.nacp).read_bytes())
    card[0x300:0x3000] = bytes(0x2D00)  # one name for all languages, to go with the one icon
    struct.pack_into("<I", card, 0x302C, 1)  # American English
    card[0x3025] = 0  # no user selection
    card[0x3034] = 0  # screenshots
    card[0x3035] = 2  # and video
    struct.pack_into("<Q", card, 0x3038, TITLE_ID)
    struct.pack_into("<Q", card, 0x3070, TITLE_ID + 0x1000)
    struct.pack_into("<Q", card, 0x3078, TITLE_ID)
    card[0x3080:0x30A8] = bytes(0x28)  # saves are on the SD card
    card[0x3148:0x318A] = bytes(0x42)
    control = nca(CONTROL, [romfs_section(make_romfs(a.romfs_tool, {"control.nacp": bytes(card), "icon_AmericanEnglish.dat": Path(a.icon).read_bytes()}))], keys)

    records = b""
    for data, kind in ((program, 1), (control, 3)):
        records += sha(data) + sha(data)[:16] + len(data).to_bytes(6, "little") + bytes([kind, 0])
    cnmt = struct.pack("<QIBBHHHBBBBII", TITLE_ID, 0, 0x80, 0, 0x10, 2, 0, 0, 0, 0, 0, 0, 0)
    cnmt += struct.pack("<QII", TITLE_ID + 0x800, 0, 0) + records + bytes(32)
    meta = nca(META, [pfs0_section([(f"Application_{TITLE_ID:016x}.cnmt", cnmt)], 0x1000)], keys)

    files = [(sha(x)[:16].hex() + end, x) for x, end in ((program, ".nca"), (control, ".nca"), (meta, ".cnmt.nca"))]
    Path(a.out).write_bytes(pfs0(files))
    print(f"{a.out}: title {TITLE_ID:016x}, {Path(a.out).stat().st_size} bytes")


if __name__ == "__main__":
    main()
