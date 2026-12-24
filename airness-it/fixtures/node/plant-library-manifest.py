import json
import sys

path = sys.argv[1]
with open(path, encoding='utf-8') as manifest:
    document = json.load(manifest)
document['devDependencies']['typescript'] = '6.0.2'
document['devDependencies']['tailwindcss'] = '4.3.3'
document['main'] = 'src/refund.ts'
document['engines'] = {'node': '<26.0.0'}
document['scripts'] = {'migrate': 'node scripts/migrate.ts', 'start': 'pnpm run migrate && node src/refund.ts'}
document['airness'] = {
    'generatedArtefacts': [
        {'pattern': 'src/generated/**', 'reason': 'the API client generator writes it'},
        # A generator that writes a file nobody committed, which the generated gate refuses.
        {
            'pattern': 'src/generated/routes.ts',
            'reason': 'the route generator writes it',
            'command': [
                'node', '-e',
                "require('node:fs').mkdirSync('src/generated', {recursive: true}); "
                "require('node:fs').writeFileSync('src/generated/routes.ts', 'export const routes = []\\n')",
            ],
        },
    ],
    # A leftover of the setting that once made the production run optional, which the gate refuses.
    'productionDeadCode': True,
    'productionEntries': [{'pattern': 'scripts/migrate.ts', 'reason': 'the start script runs it before the server'}],
}
with open(path, 'w', encoding='utf-8') as manifest:
    json.dump(document, manifest, indent=2)
    manifest.write('\n')
