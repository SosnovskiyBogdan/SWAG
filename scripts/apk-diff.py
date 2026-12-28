"""Estimate how much of a SWAG APK can be reused at ZIP entry granularity."""
from hashlib import sha256
from pathlib import Path
from sys import argv
from zipfile import ZipFile


def compare(old: Path, new: Path) -> None:
    with ZipFile(old) as before, ZipFile(new) as after:
        previous = set(before.namelist())
        unchanged = 0
        for entry in after.infolist():
            if entry.filename not in previous:
                continue
            other = before.getinfo(entry.filename)
            if (entry.file_size, entry.CRC) != (other.file_size, other.CRC):
                continue
            if sha256(before.read(other)).digest() == sha256(after.read(entry)).digest():
                unchanged += entry.compress_size
    size = new.stat().st_size
    print(f"APK {size:,} bytes, unchanged content {unchanged:,} bytes ({unchanged / size:.1%})")
    print("This is a comparison only. It cannot reproduce an APK signature.")


if __name__ == "__main__":
    compare(Path(argv[1]), Path(argv[2]))
