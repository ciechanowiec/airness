"""Plants the source defects: a custom view, folders and uploads, an inline hook, an endpoint and hand edits."""

import sys

config, posts, environment, types, import_map = sys.argv[1:]
with open(config, encoding='utf-8') as stream:
    text = stream.read()
text = text.replace(
    'admin: { user: Users.slug, importMap: { baseDir: directory } },',
    "admin: {\n    user: Users.slug,\n    importMap: { baseDir: directory },\n"
    "    components: { views: { reports: { Component: '/views/Reports', path: '/reports' } } },\n  },",
)
if 'reports' not in text:
    sys.exit('the admin view could not be planted in the configuration')
with open(config, 'w', encoding='utf-8') as stream:
    stream.write(text)
with open(posts, encoding='utf-8') as stream:
    text = stream.read()
with open(posts, 'w', encoding='utf-8') as stream:
    stream.write(
        text.replace(
            'versions: true,',
            "versions: true,\n  folders: true,\n  upload: { mimeTypes: ['image/jpeg'], disableLocalStorage: true },",
        )
        .replace(
            "import { anyone, nobody } from '@/access'",
            "import { anyone, nobody } from '@/access'\nimport { recentPosts } from '@/lib/recent-posts'",
        )
        .replace(
            "fields: [{ name: 'title', type: 'text', required: true }],",
            "hooks: { beforeChange: [({ data }) => data] },\n"
            "  endpoints: [{ path: '/recent', method: 'get', handler: recentPosts }],\n"
            "  fields: [{ name: 'title', type: 'text', required: true }],",
        )
    )
with open(environment, encoding='utf-8') as stream:
    text = stream.read()
text = text.replace(
    "DATABASE_URL: process.env['DATABASE_URL'],",
    "DATABASE_URL: process.env['DATABASE_URL'] ?? process.env['UNDOCUMENTED_URL'],",
)
with open(environment, 'w', encoding='utf-8') as stream:
    stream.write(text)
with open(types, 'a', encoding='utf-8') as stream:
    stream.write('// edited by hand\n')
with open(import_map, 'a', encoding='utf-8') as stream:
    stream.write('// edited by hand\n')
