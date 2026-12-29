// The access decision of a route handler, server action or rendered page, where the handler's own file does not
// show it: an action written inline in a Server Component, a page the App Router renders for whoever requests it,
// and a helper the handler calls in another of the member's files.
import type { SpecSource } from '@airness/node/axe-coverage'
import { describe, expect, it } from 'vitest'
import { findEndpointViolations } from '@/payload-policy.js'
import { findReachedEndpointViolations } from '@/payload-reached-endpoints.js'
import type { LocatedViolation } from '@/relationship-cleanup.js'

const endpointRulesOf = (path: string, source: string): readonly string[] =>
  findEndpointViolations(path, source).map((violation) => violation.rule)

const SERVER_ACTION_CALL: string = "await payload.find({ collection: 'media', depth: 0, limit: 10 })"

describe('require-endpoint-access, in a server action', () => {
  it.each(["'use server'", '"use server";', "'use strict'\n'use server'"])(
    'judges every call of a module that opens with %s',
    (directive: string) => {
      expect(endpointRulesOf('src/actions/media.ts', `${directive}\n${SERVER_ACTION_CALL}`)).toEqual([
        'require-endpoint-access',
      ])
    },
  )

  it.each([
    "export async function save() { 'use server'\n  SERVER_CALL }",
    'export const save = async () => {\n  "use server";\n  SERVER_CALL\n}',
    "<form action={async () => { 'use server'; SERVER_CALL }} />",
  ])('judges a function whose body opens with the directive: %s', (shape: string) => {
    const source: string = shape.replace('SERVER_CALL', (): string => SERVER_ACTION_CALL)
    expect(endpointRulesOf('src/app/(frontend)/page.tsx', source)).toEqual(['require-endpoint-access'])
  })

  // A page renders for whoever requested it, so its render answers to the rule as its server action does.
  it('judges the render of a page as well as the server action beside it', () => {
    const source: string = [
      'export default async function Page() {',
      `  ${SERVER_ACTION_CALL}`,
      "  async function save() { 'use server'",
      `    ${SERVER_ACTION_CALL}`,
      '  }',
      '}',
    ].join('\n')
    expect(findEndpointViolations('src/app/(frontend)/page.tsx', source).map((found) => found.line)).toEqual([2, 4])
  })

  it('accepts a server action that states the decision', () => {
    const source: string = "'use server'\nawait payload.find({ collection: 'm', depth: 0, overrideAccess: false })"
    expect(endpointRulesOf('src/actions/media.ts', source)).toEqual([])
  })

  it('ignores a directive that is not the first statement of the module', () => {
    expect(endpointRulesOf('src/lib/media.ts', `const mode = 'x'\n'use server'\n${SERVER_ACTION_CALL}`)).toEqual([])
  })

  // The admin and API glue Payload generates hands the request to Payload, which decides access itself.
  it('accepts the generated Payload application glue and judges a call added to it', () => {
    const layout: string = [
      "import config from '@payload-config'",
      "import { handleServerFunctions } from '@payloadcms/next/layouts'",
      'const serverFunction: ServerFunctionClient = async function (args) {',
      "  'use server'",
      '  return handleServerFunctions({ ...args, config, importMap })',
      '}',
    ].join('\n')
    const route: string = [
      "import config from '@payload-config'",
      "import { REST_GET } from '@payloadcms/next/routes'",
      'export const GET = REST_GET(config)',
    ].join('\n')
    expect(endpointRulesOf('src/app/(payload)/layout.tsx', layout)).toEqual([])
    expect(endpointRulesOf('src/app/(payload)/api/[...slug]/route.ts', route)).toEqual([])
    expect(endpointRulesOf('src/app/(payload)/api/[...slug]/route.ts', `${route}\n${SERVER_ACTION_CALL}`)).toEqual([
      'require-endpoint-access',
    ])
  })

  it('judges a call through a name the action binds to getPayload', () => {
    const source: string = ["'use server'", 'const cms = await getPayload({ config })', 'await cms.count({})'].join(
      '\n',
    )
    expect(endpointRulesOf('src/actions/media.ts', source)).toEqual(['require-endpoint-access'])
  })
})

const RENDER_CALL: string = "await payload.find({ collection: 'posts', depth: 1, limit: 12 })"

describe('require-endpoint-access, in a module the App Router renders', () => {
  it.each([
    'src/app/(frontend)/page.tsx',
    'src/app/page.tsx',
    'src/app/(frontend)/posts/[slug]/page.ts',
    'src/app/(frontend)/page.jsx',
    'src/app/(frontend)/page.js',
    'src/app/(frontend)/layout.tsx',
    'src/app/(frontend)/template.tsx',
    'src/app/(frontend)/@sidebar/default.tsx',
    'src/app/(frontend)/not-found.tsx',
    'src/app/(payload)/admin/[[...segments]]/page.tsx',
    'src/app/(payload)/layout.tsx',
  ])('judges every call of %s', (path: string) => {
    expect(endpointRulesOf(path, `export default async function View() {\n  ${RENDER_CALL}\n}`)).toEqual([
      'require-endpoint-access',
    ])
  })

  it.each([
    `export async function generateMetadata() {\n  ${RENDER_CALL}\n}`,
    `export const generateMetadata = async () => {\n  ${RENDER_CALL}\n}`,
    `export async function generateStaticParams() {\n  ${RENDER_CALL}\n}`,
    `export const generateStaticParams = async () => (${RENDER_CALL}).docs`,
  ])('judges the metadata and parameters a page generates: %s', (source: string) => {
    expect(endpointRulesOf('src/app/(frontend)/posts/[slug]/page.tsx', source)).toEqual(['require-endpoint-access'])
  })

  it('accepts a page that states the decision', () => {
    const source: string = "await payload.find({ collection: 'posts', depth: 1, limit: 12, overrideAccess: false })"
    expect(endpointRulesOf('src/app/(frontend)/page.tsx', source)).toEqual([])
  })

  it.each(['src/app/(frontend)/components/post-list.tsx', 'src/app/(frontend)/loading.tsx', 'src/components/page.tsx'])(
    'leaves %s, which is no rendered App Router module of the project, to the other rules',
    (path: string) => {
      expect(endpointRulesOf(path, RENDER_CALL)).toEqual([])
    },
  )
})

const HELPER: string = 'src/lib/posts.ts'
const reachedOf = (files: readonly SpecSource[]): readonly LocatedViolation[] => findReachedEndpointViolations(files)
const handlerCalling = (call: string): string =>
  ["import { listPosts } from '@/lib/posts'", 'export const handler = async (req) => {', `  ${call}`, '}'].join('\n')

// A handler that hands its read to a helper runs that read for the same stranger.
describe('require-endpoint-access, one call into the member source', () => {
  it.each([
    ['a block that receives payload', 'export const listPosts = async (payload) => { await payload.count({}) }'],
    ['an arrow that returns the call', 'export const listPosts = (payload) => payload.find({ depth: 0 })'],
    ['a declaration', 'export async function listPosts(req) { return req.payload.find({ req, depth: 0 }) }'],
    [
      'an instance the helper opens',
      'export async function listPosts() { const cms = await getPayload({ config }); return cms.find({ depth: 0 }) }',
    ],
  ])('reports a helper that leaves the decision to the default, written as %s', (_shape: string, helper: string) => {
    const found: readonly LocatedViolation[] = reachedOf([
      { path: 'src/endpoints/posts.ts', source: handlerCalling('return listPosts(req.payload)') },
      { path: HELPER, source: helper },
    ])
    expect(found.map((located) => [located.path, located.violation.line, located.violation.rule])).toEqual([
      ['src/endpoints/posts.ts', 3, 'require-endpoint-access'],
    ])
  })

  it('names the helper, its module and the operation', () => {
    const helper: string = "export const listPosts = (payload) => payload.find({ collection: 'posts', depth: 0 })"
    const reason: string =
      reachedOf([
        { path: 'src/app/api/posts/route.ts', source: handlerCalling('return listPosts(payload)') },
        { path: HELPER, source: helper },
      ])[0]?.violation.reason ?? ''
    expect([reason.includes('listPosts()'), reason.includes('@/lib/posts'), reason.includes('find()')]).toEqual([
      true,
      true,
      true,
    ])
  })

  it('follows a helper a server action calls', () => {
    const action: string = ["'use server'", "import { listPosts } from '../lib/posts'", 'listPosts(payload)'].join('\n')
    const helper: string = 'export const listPosts = (payload) => payload.count({})'
    const files: readonly SpecSource[] = [
      { path: 'src/actions/posts.ts', source: action },
      { path: HELPER, source: helper },
    ]
    expect(reachedOf(files)).toHaveLength(1)
  })

  it('follows a helper a page calls', () => {
    const page: string = [
      "import { listPosts } from '@/lib/posts'",
      'export default async function Page() {',
      '  const posts = await listPosts(payload)',
      '}',
    ].join('\n')
    const helper: string = "export const listPosts = (payload) => payload.find({ collection: 'posts', depth: 0 })"
    const found: readonly LocatedViolation[] = reachedOf([
      { path: 'src/app/(frontend)/page.tsx', source: page },
      { path: HELPER, source: helper },
    ])
    expect(found.map((located) => [located.path, located.violation.line])).toEqual([['src/app/(frontend)/page.tsx', 3]])
  })

  it('accepts a helper that states the decision', () => {
    const helper: string = 'export const listPosts = (payload) => payload.find({ depth: 0, overrideAccess: false })'
    const files: readonly SpecSource[] = [
      { path: 'src/endpoints/posts.ts', source: handlerCalling('return listPosts(req.payload)') },
      { path: HELPER, source: helper },
    ]
    expect(reachedOf(files)).toEqual([])
  })

  it('does not follow a call from a file that is no endpoint', () => {
    const helper: string = 'export const listPosts = (payload) => payload.find({ depth: 0 })'
    const files: readonly SpecSource[] = [
      { path: 'src/hooks/posts.ts', source: handlerCalling('return listPosts(req.payload)') },
      { path: HELPER, source: helper },
    ]
    expect(reachedOf(files)).toEqual([])
  })

  // A helper in another endpoint module is judged there, so following it would report one call twice.
  it.each([
    ['./shared', 'src/endpoints/shared.ts'],
    ['@/app/(frontend)/layout', 'src/app/(frontend)/layout.tsx'],
  ])('leaves a helper imported as %s, from a module the rule judges whole, to that module', (specifier, shared) => {
    const files: readonly SpecSource[] = [
      { path: 'src/endpoints/posts.ts', source: `import { listPosts } from '${specifier}'\nlistPosts(payload)` },
      { path: shared, source: 'export const listPosts = (payload) => payload.count({})' },
    ]
    expect(reachedOf(files)).toEqual([])
  })
})

const PAGE: string = 'src/app/(frontend)/page.tsx'
const COMPONENT: string = 'src/components/LatestPosts.tsx'
const QUERY: string = 'src/queries/posts.ts'

const pageRendering = (importLine: string): string =>
  [importLine, 'export default async function Page() {', '  return <main><LatestPosts /></main>', '}'].join('\n')

const locatedOf = (files: readonly SpecSource[]): readonly (readonly [string, number])[] =>
  reachedOf(files).map((located: LocatedViolation): readonly [string, number] => [located.path, located.violation.line])

// An async server component is where the App Router fetches data, and it renders for whoever requested the page.
describe('require-endpoint-access, through a server component a page renders', () => {
  it.each([
    ['by name', "import { LatestPosts } from '@/components/LatestPosts'", 'export async function LatestPosts() {'],
    [
      'as the default',
      "import LatestPosts from '@/components/LatestPosts'",
      'export default async function LatestPosts() {',
    ],
  ])(
    'reports a component imported %s that reads with the default',
    (_how: string, importLine: string, opening: string) => {
      const component: string = [
        opening,
        "  const posts = await payload.find({ collection: 'posts', depth: 0 })",
        '}',
      ].join('\n')
      expect(
        locatedOf([
          { path: PAGE, source: pageRendering(importLine) },
          { path: COMPONENT, source: component },
        ]),
      ).toEqual([[PAGE, 3]])
    },
  )

  it('follows the query a rendered component calls, and names the component', () => {
    const component: string = [
      "import { latestPosts } from '@/queries/posts'",
      'export async function LatestPosts() {',
      '  const posts = await latestPosts()',
      '}',
    ].join('\n')
    const query: string = [
      "import { getPayload, type Payload } from 'payload'",
      'export async function latestPosts() {',
      '  const cms: Payload = await getPayload({ config })',
      "  return cms.find({ collection: 'posts', depth: 0 })",
      '}',
    ].join('\n')
    const found: readonly LocatedViolation[] = reachedOf([
      { path: PAGE, source: pageRendering("import { LatestPosts } from '@/components/LatestPosts'") },
      { path: COMPONENT, source: component },
      { path: QUERY, source: query },
    ])
    expect(found.map((located) => [located.path, located.violation.line])).toEqual([[PAGE, 3]])
    const reason: string = found[0]?.violation.reason ?? ''
    expect([
      reason.includes('latestPosts()'),
      reason.includes('LatestPosts'),
      reason.includes('@/queries/posts'),
    ]).toEqual([true, true, true])
  })

  it('accepts a rendered component whose query states the decision', () => {
    const component: string = [
      "import { latestPosts } from '@/queries/posts'",
      'export async function LatestPosts() { return latestPosts(payload) }',
    ].join('\n')
    const query: string = 'export const latestPosts = (payload) => payload.find({ depth: 0, overrideAccess: false })'
    expect(
      locatedOf([
        { path: PAGE, source: pageRendering("import { LatestPosts } from '@/components/LatestPosts'") },
        { path: COMPONENT, source: component },
        { path: QUERY, source: query },
      ]),
    ).toEqual([])
  })

  it('follows no further than a client component, which runs in the browser', () => {
    const component: string = [
      "'use client'",
      "import { latestPosts } from '@/queries/posts'",
      'export function LatestPosts() { return latestPosts(payload) }',
    ].join('\n')
    const query: string = 'export const latestPosts = (payload) => payload.find({ depth: 0 })'
    expect(
      locatedOf([
        { path: PAGE, source: pageRendering("import { LatestPosts } from '@/components/LatestPosts'") },
        { path: COMPONENT, source: component },
        { path: QUERY, source: query },
      ]),
    ).toEqual([])
  })

  it('follows a helper a page imports as a module default', () => {
    const page: string = [
      "import listPosts from '@/lib/posts'",
      'export default async function Page() {',
      '  const posts = await listPosts()',
      '}',
    ].join('\n')
    const helper: string = 'const listPosts = (payload) => payload.find({ depth: 0 })\nexport default listPosts'
    expect(
      locatedOf([
        { path: PAGE, source: page },
        { path: HELPER, source: helper },
      ]),
    ).toEqual([[PAGE, 3]])
  })
})

describe('require-endpoint-access, through an instance typed as Payload under another name', () => {
  it.each([
    ['a parameter', 'export const listPosts = (client: Payload) => client.find({ depth: 0 })'],
    ['an optional parameter', 'export function listPosts(client?: Payload) { return client.count({}) }'],
    [
      'a declaration',
      'export async function listPosts() { const cms: Payload = await payloadClient(); return cms.find({ depth: 0 }) }',
    ],
  ])('reports %s', (_shape: string, helper: string) => {
    expect(
      locatedOf([
        { path: 'src/endpoints/posts.ts', source: handlerCalling('return listPosts(req.payload)') },
        { path: HELPER, source: helper },
      ]),
    ).toEqual([['src/endpoints/posts.ts', 3]])
  })

  it('reads a name in the handler typed as Payload as a receiver', () => {
    expect(endpointRulesOf(PAGE, 'const cms: Payload = await client()\nawait cms.find({ depth: 0 })')).toEqual([
      'require-endpoint-access',
    ])
  })

  it('reads no object property that holds a value named payload, nor a member of the type, as one', () => {
    const source: string = [
      'const props = { list: payload }',
      'const config: Payload.Config = load()',
      'const first = list.find((post) => post.id)',
      'const second = config.find((entry) => entry.id)',
    ].join('\n')
    expect(endpointRulesOf(PAGE, source)).toEqual([])
  })
})
