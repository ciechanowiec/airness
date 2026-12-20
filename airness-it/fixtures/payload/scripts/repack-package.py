"""Repacks the packed @airness/payload at another version, entry by entry with fixed owners, modes and times."""

import gzip
import io
import json
import sys
import tarfile

source, target, version = sys.argv[1:]
with tarfile.open(source, 'r:gz') as archive:
    contents = {
        member.name: archive.extractfile(member).read() for member in archive.getmembers() if member.isfile()
    }
manifest = json.loads(contents['package/package.json'])
manifest['version'] = version
contents['package/package.json'] = (json.dumps(manifest, indent=2) + '\n').encode('utf-8')
packed = io.BytesIO()
with tarfile.open(fileobj=packed, mode='w', format=tarfile.USTAR_FORMAT) as archive:
    for name in sorted(contents):
        entry = tarfile.TarInfo(name)
        entry.size = len(contents[name])
        entry.mode = 0o644
        entry.mtime = 499162500
        archive.addfile(entry, io.BytesIO(contents[name]))
with open(target, 'wb') as stream:
    stream.write(gzip.compress(packed.getvalue(), mtime=0))
