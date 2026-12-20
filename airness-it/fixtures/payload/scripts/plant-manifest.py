"""Plants the manifest defects: a refused driver, a type package off the pin and the mismatched layer package."""

import json
import sys

path = sys.argv[1]
with open(path, encoding='utf-8') as stream:
    manifest = json.load(stream)
manifest['dependencies']['tedious'] = '19.1.3'
manifest['devDependencies']['@types/react'] = '19.2.2'
manifest['devDependencies']['@airness/payload'] = sys.argv[2]
with open(path, 'w', encoding='utf-8') as stream:
    json.dump(manifest, stream, indent=2)
    stream.write('\n')
