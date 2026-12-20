"""Adds the custom admin view and the browser migrations to a copy of the site, and points it at a free port."""

import json
import socket
import sys
from pathlib import Path

root = Path(sys.argv[1])
config = root / 'src/payload.config.ts'
source = config.read_text().replace(
    'admin: { user:',
    "admin: { components: { views: { proof: { Component: '/views/Proof#Proof', path: '/proof' } } }, user:",
)
source = source.replace(
    'db: postgresAdapter({ pool:',
    'db: postgresAdapter({ migrationDir: path.resolve("target/browser-migrations"), pool:',
)
config.write_text(source)
manifest = root / 'package.json'
document = json.loads(manifest.read_text())
with socket.socket() as listener:
    listener.bind(('127.0.0.1', 0))
    document['airness']['serverUrl'] = f'http://127.0.0.1:{listener.getsockname()[1]}'
manifest.write_text(json.dumps(document, indent=2) + '\n')
