"""Copy identical compressed ZIP payloads. Literal runs preserve ZIP headers and signatures."""
import hashlib
import struct
import sys
import zipfile
from pathlib import Path

def regions(path, data):
    with zipfile.ZipFile(path) as z:
        for entry in z.infolist():
            if entry.compress_size < 256:
                continue
            header = entry.header_offset
            name, extra = struct.unpack_from('<HH', data, header + 26)
            start = header + 30 + name + extra
            yield entry.filename, (start, start + entry.compress_size)

def generate(old, new, output):
    before, after = old.read_bytes(), new.read_bytes()
    base = dict(regions(old, before))
    patch = bytearray(b'SWG1' + hashlib.sha256(before).digest())
    pos = 0
    for name, (a, b) in sorted(regions(new, after), key=lambda x: x[1]):
        if name not in base:
            continue
        x, y = base[name]
        if before[x:y] != after[a:b]:
            continue
        if a > pos:
            patch.extend(struct.pack('>ii', -1, a-pos))
            patch.extend(after[pos:a])
        patch.extend(struct.pack('>ii', x, y-x))
        pos = b
    if pos < len(after):
        patch.extend(struct.pack('>ii', -1, len(after)-pos))
        patch.extend(after[pos:])
    output.write_bytes(patch)
    print(f'{len(patch):,} / {len(after):,} bytes ({len(patch)/len(after):.1%})')

if __name__ == '__main__':
    generate(*map(Path, sys.argv[1:]))
