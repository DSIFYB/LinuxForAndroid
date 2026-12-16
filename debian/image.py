"""Pack a deterministic newc initramfs without privileged device creation."""
import gzip, os, stat, sys
from pathlib import Path
root = Path(sys.argv[1])
with gzip.GzipFile(sys.argv[2], 'wb', compresslevel=2, mtime=0) as out:
    def emit(name, mode, data=b'', major=0, minor=0):
        name = os.fsencode(name) + b'\0'
        fields = (emit.ino, mode, 0, 0, 1, 0, len(data), 0, 0, major, minor, len(name), 0)
        emit.ino += 1
        out.write(b'070701' + ''.join('%08x' % i for i in fields).encode() + name)
        out.write(bytes(-out.tell() % 4))
        out.write(data)
        out.write(bytes(-out.tell() % 4))
    emit.ino = 1
    for p in sorted(root.rglob('*')):
        mode = p.lstat().st_mode
        data = os.fsencode(os.readlink(p)) if p.is_symlink() else p.read_bytes() if p.is_file() else b''
        emit(p.relative_to(root), mode, data)
    emit('dev/console', stat.S_IFCHR | 0o600, major=5, minor=1)
    emit('TRAILER!!!', 0)
