#!/usr/bin/env python3
"""
Generate (and self-verify) a byte-exact VDLT1 delta patch between two Android APKs.

Format (VDLT1):
  Uncompressed 93-byte header:
    magic           5s  "VDLT1"
    fromVersionCode >I  uint32 BE
    toVersionCode   >I  uint32 BE
    fromSize        >Q  uint64 BE
    toSize          >Q  uint64 BE
    fromSha256      32s raw SHA-256 of old APK
    toSha256        32s raw SHA-256 of new APK
  Followed by a gzip-compressed instruction stream:
    0x01 COPY:    offset (>Q uint64 BE) + length (>I uint32 BE)
    0x02 LITERAL: length (>I uint32 BE) + raw bytes
    0x00 END
"""

import gzip
import hashlib
import os
import struct
import sys
import zipfile
from collections import defaultdict

MAGIC = b"VDLT1"
OP_END = 0x00
OP_COPY = 0x01
OP_LITERAL = 0x02

BLOCK_SIZE = 4096
MAX_LITERAL_CHUNK = 1024 * 1024  # 1 MiB
EXTEND_CHUNK = 64 * 1024


def sha256_file(path: str) -> bytes:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while True:
            chunk = f.read(1024 * 1024)
            if not chunk:
                break
            h.update(chunk)
    return h.digest()


def zip_data_offsets(path: str) -> list[tuple[str, int, int]]:
    """Return list of (entry_name, data_offset, compress_size) for an APK."""
    entries = []
    with open(path, "rb") as f:
        with zipfile.ZipFile(f, "r") as zf:
            for info in zf.infolist():
                if info.compress_size < BLOCK_SIZE:
                    continue
                f.seek(info.header_offset)
                hdr = f.read(30)
                if len(hdr) < 30 or hdr[:4] != b"PK\x03\x04":
                    continue
                name_len, extra_len = struct.unpack("<HH", hdr[26:30])
                data_offset = info.header_offset + 30 + name_len + extra_len
                entries.append((info.filename, data_offset, info.compress_size))
    return entries


def build_block_index(old_data: memoryview, old_entries: list[tuple[str, int, int]]) -> tuple[dict[bytes, list[int]], dict[str, int]]:
    """Index 4 KB blocks at ZIP entry payload starts and fixed grid offsets."""
    index: dict[bytes, list[int]] = defaultdict(list)
    entry_map: dict[str, int] = {}

    def add_offset(off: int) -> None:
        if off + BLOCK_SIZE <= len(old_data):
            key = hashlib.blake2b(old_data[off : off + BLOCK_SIZE], digest_size=8).digest()
            lst = index[key]
            if len(lst) < 8:
                lst.append(off)

    for name, data_off, comp_size in old_entries:
        entry_map[name] = data_off
        end = data_off + comp_size
        pos = data_off
        while pos + BLOCK_SIZE <= end:
            add_offset(pos)
            pos += BLOCK_SIZE

    for pos in range(0, len(old_data) - BLOCK_SIZE + 1, BLOCK_SIZE):
        add_offset(pos)

    return index, entry_map


def extend_match(old_data: memoryview, new_data: memoryview, old_off: int, new_off: int) -> int:
    max_len = min(len(old_data) - old_off, len(new_data) - new_off)
    matched = 0
    while matched < max_len:
        step = min(EXTEND_CHUNK, max_len - matched)
        if old_data[old_off + matched : old_off + matched + step] == new_data[new_off + matched : new_off + matched + step]:
            matched += step
        else:
            # Binary search exact mismatch boundary inside this step.
            lo, hi = 0, step
            while lo < hi:
                mid = (lo + hi + 1) // 2
                if old_data[old_off + matched : old_off + matched + mid] == new_data[new_off + matched : new_off + matched + mid]:
                    lo = mid
                else:
                    hi = mid - 1
            matched += lo
            break
    return matched


def generate_patch(old_path: str, new_path: str, out_path: str, from_vc: int, to_vc: int) -> None:
    old_size = os.path.getsize(old_path)
    new_size = os.path.getsize(new_path)
    old_sha = sha256_file(old_path)
    new_sha = sha256_file(new_path)

    old_entries = zip_data_offsets(old_path)
    new_entries = zip_data_offsets(new_path)

    with open(old_path, "rb") as fo, open(new_path, "rb") as fn:
        old_bytes = fo.read()
        new_bytes = fn.read()

    old_mv = memoryview(old_bytes)
    new_mv = memoryview(new_bytes)

    index, entry_map = build_block_index(old_mv, old_entries)
    new_entry_starts = {data_off: (name, comp_size) for name, data_off, comp_size in new_entries}
    # Sorted entry payload start offsets so we can jump directly to them on mismatch.
    sorted_starts = sorted(new_entry_starts.keys())
    start_idx = 0

    header = struct.pack(
        ">5sIIQQ32s32s",
        MAGIC,
        from_vc,
        to_vc,
        old_size,
        new_size,
        old_sha,
        new_sha,
    )

    copy_bytes = 0
    literal_bytes = 0

    with open(out_path, "wb") as out_raw:
        out_raw.write(header)
        with gzip.GzipFile(filename="", mode="wb", compresslevel=6, fileobj=out_raw) as gz:
            pending_lit = bytearray()

            def emit_literal() -> None:
                nonlocal pending_lit, literal_bytes
                if not pending_lit:
                    return
                pos_l = 0
                total_l = len(pending_lit)
                while pos_l < total_l:
                    end_l = min(pos_l + MAX_LITERAL_CHUNK, total_l)
                    chunk = pending_lit[pos_l:end_l]
                    gz.write(struct.pack(">BI", OP_LITERAL, len(chunk)))
                    gz.write(chunk)
                    literal_bytes += len(chunk)
                    pos_l = end_l
                pending_lit = bytearray()

            pos = 0
            while pos < new_size:
                # Advance sorted ZIP entry pointer strictly past current pos.
                while start_idx < len(sorted_starts) and sorted_starts[start_idx] <= pos:
                    start_idx += 1

                # Try ZIP entry exact offset match first if right at an entry start.
                best_old = -1
                best_len = 0

                if pos in new_entry_starts:
                    name, _ = new_entry_starts[pos]
                    cand = entry_map.get(name)
                    if cand is not None and cand + BLOCK_SIZE <= old_size and pos + BLOCK_SIZE <= new_size:
                        if old_mv[cand : cand + BLOCK_SIZE] == new_mv[pos : pos + BLOCK_SIZE]:
                            best_old = cand
                            best_len = extend_match(old_mv, new_mv, cand, pos)

                # Otherwise check rolling/block index at current position.
                if best_len == 0 and pos + BLOCK_SIZE <= new_size:
                    key = hashlib.blake2b(new_mv[pos : pos + BLOCK_SIZE], digest_size=8).digest()
                    candidates = index.get(key)
                    if candidates:
                        for cand in candidates:
                            if old_mv[cand : cand + BLOCK_SIZE] == new_mv[pos : pos + BLOCK_SIZE]:
                                mlen = extend_match(old_mv, new_mv, cand, pos)
                                if mlen > best_len:
                                    best_len = mlen
                                    best_old = cand

                if best_len >= BLOCK_SIZE:
                    emit_literal()
                    gz.write(struct.pack(">BQI", OP_COPY, best_old, best_len))
                    copy_bytes += best_len
                    pos += best_len
                else:
                    # Jump up to the next ZIP entry start or BLOCK_SIZE boundary.
                    next_stop = pos + min(BLOCK_SIZE, new_size - pos)
                    if start_idx < len(sorted_starts) and pos < sorted_starts[start_idx] < next_stop:
                        next_stop = sorted_starts[start_idx]
                    pending_lit.extend(new_mv[pos:next_stop])
                    pos = next_stop

            emit_literal()
            gz.write(struct.pack(">B", OP_END))

    patch_size = os.path.getsize(out_path)
    ratio = (patch_size / new_size * 100.0) if new_size else 100.0
    print(
        f"VDLT1 created: {out_path} ({patch_size / (1024*1024):.2f} MiB, {ratio:.1f}% of {new_size / (1024*1024):.2f} MiB)"
    )
    print(f"  copied={copy_bytes} bytes, raw_literal={literal_bytes} bytes")


def verify_patch(old_path: str, patch_path: str, expected_new_path: str) -> None:
    expected_sha = sha256_file(expected_new_path)
    expected_size = os.path.getsize(expected_new_path)

    with open(patch_path, "rb") as pf, open(old_path, "rb") as of:
        hdr = pf.read(93)
        if len(hdr) != 93:
            raise ValueError("Short header")
        magic, from_vc, to_vc, from_size, to_size, from_sha, to_sha = struct.unpack(
            ">5sIIQQ32s32s", hdr
        )
        if magic != MAGIC:
            raise ValueError(f"Bad magic: {magic!r}")
        if from_sha != sha256_file(old_path):
            raise ValueError("fromSha256 mismatch")
        if to_sha != expected_sha or to_size != expected_size:
            raise ValueError("Target metadata mismatch")

        out_sha = hashlib.sha256()
        written = 0
        with gzip.GzipFile(fileobj=pf, mode="rb") as gz:
            while True:
                op_b = gz.read(1)
                if not op_b:
                    raise ValueError("Unexpected EOF before OP_END")
                op = op_b[0]
                if op == OP_END:
                    break
                elif op == OP_COPY:
                    off, length = struct.unpack(">QI", gz.read(12))
                    of.seek(off)
                    rem = length
                    while rem > 0:
                        chunk = of.read(min(rem, 1024 * 1024))
                        if not chunk:
                            raise ValueError("Short read from old APK")
                        out_sha.update(chunk)
                        written += len(chunk)
                        rem -= len(chunk)
                elif op == OP_LITERAL:
                    (length,) = struct.unpack(">I", gz.read(4))
                    rem = length
                    while rem > 0:
                        chunk = gz.read(min(rem, 1024 * 1024))
                        if not chunk:
                            raise ValueError("Short read from literal")
                        out_sha.update(chunk)
                        written += len(chunk)
                        rem -= len(chunk)
                else:
                    raise ValueError(f"Unknown opcode: {op:#x}")

        if written != expected_size:
            raise ValueError(f"Size mismatch: {written} != {expected_size}")
        if out_sha.digest() != expected_sha:
            raise ValueError("Reconstructed SHA-256 mismatch!")
    print(f"VDLT1 verified OK: {from_vc} -> {to_vc}, sha256={expected_sha.hex()}")


def main() -> int:
    if len(sys.argv) != 6:
        print(f"Usage: {sys.argv[0]} <old.apk> <new.apk> <out.vpatch> <fromVersionCode> <toVersionCode>")
        return 2
    old_path, new_path, out_path = sys.argv[1], sys.argv[2], sys.argv[3]
    from_vc, to_vc = int(sys.argv[4]), int(sys.argv[5])
    generate_patch(old_path, new_path, out_path, from_vc, to_vc)
    verify_patch(old_path, out_path, new_path)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
