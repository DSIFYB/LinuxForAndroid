"""Pack only populated 64 KiB blocks of the guest disk, ordered by offset."""
import gzip
import struct
import sys

block = 65536
empty = bytes(block)
with open(sys.argv[1], 'rb') as disk, gzip.open(sys.argv[2], 'wb', compresslevel=1) as out:
    if disk.seek(0, 2) != 4 << 30:
        raise ValueError('Expected a 4 GiB image')
    disk.seek(0)
    out.write(b'LPD1')
    for index in range(65536):
        data = disk.read(block)
        if len(data) != block:
            raise EOFError
        if data != empty:
            out.write(struct.pack('>I', index))
            out.write(data)
    out.write(struct.pack('>I', 0xffffffff))
