#!/usr/bin/env python3
"""The aapt in Ubuntu only knows attributes up to Android 6. This swaps the placeholder attribute android:priority in the
compiled manifest for android:foregroundServiceType, which current Android needs for the edge bar's service."""
import struct, sys, zipfile, shutil, os
OLD, NEW, NAME = 0x0101001c, 0x01010599, b'foregroundServiceType'
apk = sys.argv[1]
z = zipfile.ZipFile(apk); files = [(i, z.read(i)) for i in z.infolist()]; z.close()
data = bytearray(dict((i.filename, d) for i, d in files)['AndroidManifest.xml'])
pos = 8; hits = 0
while pos < len(data):
    kind, head, size = struct.unpack_from('<HHI', data, pos)
    if kind == 0x0180:  # resource map: one id per attribute name
        for p in range(pos + head, pos + size, 4):
            if struct.unpack_from('<I', data, p)[0] == OLD:
                struct.pack_into('<I', data, p, NEW); hits += 1
    pos += size
assert hits == 1, 'expected exactly one placeholder, found %d' % hits
tmp = apk + '.tmp'
with zipfile.ZipFile(tmp, 'w') as out:
    for i, d in files: out.writestr(i, bytes(data) if i.filename == 'AndroidManifest.xml' else d, i.compress_type)
os.replace(tmp, apk)
