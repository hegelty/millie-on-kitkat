"""Build a copy/literal edit of the original manifest and Declare.java output."""
from collections import defaultdict
import struct
import sys
from pathlib import Path

def make_delta(original, modified):
    width = 6
    locations = defaultdict(list)
    for offset in range(len(original) - width + 1):
        locations[original[offset:offset + width]].append(offset)
    result = bytearray()
    cursor = literal_start = 0
    while cursor < len(modified):
        best_length = best_offset = 0
        for offset in locations.get(modified[cursor:cursor + width], ()):
            length = width
            while (cursor + length < len(modified) and offset + length < len(original)
                   and original[offset + length] == modified[cursor + length]):
                length += 1
            if length > best_length:
                best_offset, best_length = offset, length
        if not best_length:
            cursor += 1
            continue
        if cursor > literal_start:
            result += struct.pack('>BH', 1, cursor - literal_start) + modified[literal_start:cursor]
        result += struct.pack('>BHH', 0, best_offset, best_length)
        cursor += best_length
        literal_start = cursor
    if cursor > literal_start:
        result += struct.pack('>BH', 1, cursor - literal_start) + modified[literal_start:]
    return result

if __name__ == '__main__':
    original, modified, dest = map(Path, sys.argv[1:])
    dest.write_bytes(make_delta(original.read_bytes(), modified.read_bytes()))
