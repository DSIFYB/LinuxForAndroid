"""Exercise the guest endpoint with short reads, interrupted and corrupt streams."""
import hashlib
import io
import os
from pathlib import Path
import tempfile
import unittest

guest = {'__name__': 'guest'}
exec(compile(Path('engine/exchange').read_bytes(), 'engine/exchange', 'exec'), guest)
number = guest['number']


class Channel:
    def __init__(self, value):
        self.data = io.BytesIO(value)
        self.reply = bytearray()

    def recv(self, n):
        return self.data.read(min(n, 3))

    def sendall(self, value):
        self.reply.extend(value)


def field(data):
    return number(len(data)) + data


class Transfers(unittest.TestCase):
    def setUp(self):
        old = os.getcwd()
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.addCleanup(os.chdir, old)
        os.chdir(folder.name)

    def call(self, operation, data):
        guest['sock'] = conn = Channel(data)
        guest[operation]()
        return bytes(conn.reply)

    def test_roundtrip(self):
        data = bytes(range(256))*257
        digest = hashlib.sha256(data).digest()
        stream = field(data[:65536])+field(data[65536:])+number(0)+digest
        name = field('Документ №1.odt'.encode())
        self.assertEqual(self.call('receive', name+stream), name)
        self.assertEqual(self.call('export', name), stream)
        self.assertEqual(self.call('listing', b''), name+number(0))

    def test_long_duplicate_names_roundtrip(self):
        for name in ['я' * 125 + 'a.odt', 'a.' + 'я' * 126 + 'a']:
            self.assertEqual(len(name.encode()), 255)
            def put(data):
                payload = field(data) + number(0) + hashlib.sha256(data).digest()
                reply = self.call('receive', field(name.encode()) + payload)
                length = int.from_bytes(reply[:4], 'big')
                self.assertEqual(length, len(reply[4:]))
                self.assertLessEqual(length, 255)
                return reply[4:].decode()
            self.assertEqual(put(b'first'), name)
            copy = put(b'second')
            self.assertNotEqual(copy, name)
            self.assertIn(' (1)', copy)
            if name.endswith('.odt'):
                self.assertTrue(copy.endswith('.odt'))
            self.assertIn(' (2)', put(b'third'))
            for stored, data in [(name, b'first'), (copy, b'second')]:
                self.assertEqual(self.call('export', field(stored.encode())),
                                 field(data) + number(0) + hashlib.sha256(data).digest())

    def test_partial(self):
        for body in [field(b'x')+number(0)+bytes(32), number(65537), number(42)+b'z']:
            with self.assertRaises((ValueError, EOFError)):
                self.call('receive', field(b'test')+body)
            self.assertEqual(os.listdir(), [])

    def test_paths(self):
        os.symlink('/dev/null','link')
        with self.assertRaises(OSError):
            self.call('export',field(b'link'))
        for bad in [b'../outside',b'/root',b'.hidden',b'a\x00b',b'a\nb']:
            with self.assertRaises(ValueError):
                self.call('export',field(bad))
        self.assertEqual(self.call('listing',b''),number(0))

    def test_limit(self):
        with open('big','wb') as f:
            f.truncate(guest['LIMIT']+1)
        with self.assertRaises(ValueError):
            self.call('export',field(b'big'))


if __name__ == '__main__':
    unittest.main()
