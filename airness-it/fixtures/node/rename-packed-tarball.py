import io
import json
import sys
import tarfile

source, target = sys.argv[1:]
with tarfile.open(source, 'r:gz') as archive:
    contents = {member.name: archive.extractfile(member).read() for member in archive.getmembers() if member.isfile()}
manifest = json.loads(contents['package/package.json'])
manifest['name'] = '@airness/repeated-fixture'
contents['package/package.json'] = (json.dumps(manifest, indent=2) + '\n').encode('utf-8')
with tarfile.open(target, 'w:gz') as archive:
    for name in sorted(contents):
        entry = tarfile.TarInfo(name)
        entry.size = len(contents[name])
        archive.addfile(entry, io.BytesIO(contents[name]))
