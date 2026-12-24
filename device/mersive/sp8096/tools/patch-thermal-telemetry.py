#!/usr/bin/env python3
"""Adapt the LG thermal engine's periodic diagnostic report for a batteryless Pod."""
import argparse
import hashlib
import tempfile
from pathlib import Path

# Only this donor build has the verified do_oneplus_fd and read_temp layout.
DONOR = "7962d5a51de4e55a2d020bf78224967a0a97ff67408538fb718053801ebf50e7"


def patch(data):
    if hashlib.sha256(data).hexdigest() != DONOR:
        raise ValueError("Unsupported thermal-engine build")
    binary = bytearray(data)
    # The report initializes both values to zero before reading the three board
    # sensors. Skip only the two subsequent calls to read_temp in do_oneplus_fd.
    # The mitigation algorithms and sensor configuration remain untouched.
    for offset, instruction in ((0x65a0, 0x9400000d), (0x65ac, 0x9400000a)):
        if int.from_bytes(binary[offset:offset + 4], "little") != instruction:
            raise ValueError("Unexpected read_temp instruction")
        binary[offset:offset + 4] = bytes.fromhex("1f2003d5")  # AArch64 NOP
    suffix = b", battery_therm = %d,current_now = %d "
    start = binary.index(suffix, 0x3763f, 0x37700)
    binary[start:start + len(suffix)] = bytes(len(suffix))
    return binary


def prepare_build(source, backup):
    data = source.read_bytes()
    if backup.exists():
        original = backup.read_bytes()
        patched = patch(original)
        if data == patched:
            return
        if data != original:
            raise ValueError("Thermal engine differs from the saved donor")
    else:
        patched = patch(data)
        backup.parent.mkdir(parents=True, exist_ok=True)
        with backup.open("xb") as saved:
            saved.write(data)

    with tempfile.NamedTemporaryFile(dir=source.parent, delete=False) as temp:
        temp.write(patched)
    staged = Path(temp.name)
    staged.chmod(source.stat().st_mode)
    staged.replace(source)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--prepare-build", action="store_true",
                        help="save the donor as output and update the local build copy")
    parser.add_argument("donor", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    if args.output.resolve() == args.donor.resolve():
        parser.error("Supply a separate output path")
    if args.prepare_build:
        prepare_build(args.donor, args.output)
        raise SystemExit(0)
    data = patch(args.donor.read_bytes())
    args.output.write_bytes(data)
    args.output.chmod(0o755)
