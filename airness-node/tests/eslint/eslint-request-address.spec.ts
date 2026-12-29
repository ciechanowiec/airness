import { Linter } from 'eslint'
import tseslint from 'typescript-eslint'
import { describe, expect, it } from 'vitest'
import { requestAddressBlock } from '@/eslint/eslint-request-address.js'

// The rule linted on its own: every spelling that lets the request choose an address of the answer is reported once,
// and every one that judges the value first, or chooses the address itself, is passed over.

const linter: Linter = new Linter({ configType: 'flat' })

const reported = (code: string, file: string = 'src/proxy.ts'): readonly (string | undefined)[] =>
  linter
    .verify(code, [{ ...requestAddressBlock, languageOptions: { parser: tseslint.parser } }], file)
    .map((message: Linter.LintMessage): string | undefined => message.messageId ?? message.message)

const inProxy = (body: string): string => `export const proxy = async (request: NextRequest) => {\n${body}\n}`

const NEXT: string = "const next = request.nextUrl.searchParams.get('next')\n"
const ORIGIN: string = "const origin = request.headers.get('origin')\n"

describe('a redirect the request chooses', () => {
  it.each([
    `${NEXT}if (next !== null) { return NextResponse.redirect(new URL(next, request.url)) }`,
    "return NextResponse.redirect(new URL(request.nextUrl.searchParams.get('next')!, request.url))",
    "return Response.redirect(new URL(request.url).searchParams.get('next') ?? '/')",
    `${NEXT}const target = new URL(next ?? '/', request.url)\nreturn NextResponse.redirect(target)`,
    "const params = new URL(request.url).searchParams\nredirect(decodeURIComponent(params.get('next')!))",
    `const { searchParams } = request.nextUrl\nconst next = searchParams.get('next')\npermanentRedirect(\`\${next}\`)`,
    `${NEXT}redirect(\`https://\${next}/welcome\`)`,
    `${NEXT}redirect(next + '?welcome')`,
    `${NEXT}console.log(next)\nredirect(next ? next.trim() : '/')`,
    'const { next } = await searchParams\nredirect(next)',
    'redirect((await searchParams).next)',
    'return Response.redirect(req.query.next as string)',
    "redirect(formData.get('next') as string)",
    `${NEXT}response.headers.set('Location', next)`,
    `${NEXT}return new Response(null, { status: 302, headers: { location: next } })`,
    `${NEXT}return new Response(null, { status: 302, headers: new Headers({ 'Location': next }) })`,
    `${NEXT}response.writeHead(302, { Location: next })`,
    `${NEXT}const headers = { Location: next }\nreturn new Response(null, { status: 302, headers })`,
    `${NEXT}redirect(\`/\${next}\`)`,
    `${NEXT}redirect('/' + next)`,
    `${NEXT}return NextResponse.redirect(new URL(\`/\${next}\`, request.url))`,
    `${NEXT}return NextResponse.redirect(request.nextUrl.origin + next)`,
    `${NEXT}const { origin } = new URL(request.url)\nreturn NextResponse.redirect(\`\${origin}\${next}\`)`,
    `${NEXT}redirect(\`https://app.example\${next}\`)`,
    `${NEXT}response.setHeader('Location', next)`,
    `${NEXT}if (URL.canParse(next)) { redirect(next) }`,
    `${NEXT}console.log({ next })\nredirect(next)`,
    `${NEXT}if (next.length === 0) { return }\nredirect(next)`,
    'const { next } = await searchParams\nredirect(Array.isArray(next) ? next[0] : next)',
    "redirect(request.nextUrl.searchParams.getAll('next')[0])",
    "const form = await request.formData()\nredirect(form.get('next') as string)",
  ])('is reported in %s', (body: string) => {
    expect(reported(inProxy(body))).toEqual(['redirect'])
  })

  it.each([
    "redirect('/welcome')",
    "return NextResponse.redirect(new URL('/welcome', request.url))",
    `${NEXT}redirect(\`/welcome?next=\${next}\`)`,
    `${NEXT}redirect(resolved(next))`,
    `${NEXT}if (next?.startsWith('/')) { redirect(next) }`,
    `${NEXT}if (isOwn(next)) { redirect(next) }`,
    `${NEXT}if (next === '/a' || next === '/b') { redirect(next) }`,
    `${NEXT}const target = new URL(next, request.url)\nif (target.origin !== request.nextUrl.origin) { return }\nredirect(target)`,
    `${NEXT}const target = new URL(next, request.url)\nif (target.origin === request.nextUrl.origin) { redirect(next) }`,
    "if (PAGES.has(request.nextUrl.searchParams.get('next'))) { redirect(request.nextUrl.searchParams.get('next')) }",
    'const url = request.nextUrl.clone()\nreturn NextResponse.redirect(url)',
    "redirect(upstream.headers.get('location'))",
    `return NextResponse.redirect(\`https://\${request.headers.get('host')}/\`)`,
    "return shops.find({ location: request.nextUrl.searchParams.get('location') })",
    `${NEXT}router.redirect(next)`,
    `${NEXT}redirect(\`/\${encodeURIComponent(next)}\`)`,
    `${NEXT}redirect(\`/posts/\${next}\`)`,
    `${NEXT}redirect(\`https://app.example?next=\${next}\`)`,
    `${NEXT}const { origin } = new URL(request.url)\nredirect(\`\${origin}/\${next}\`)`,
    `${NEXT}if (!isSafe('/' + next)) { return }\nredirect('/' + next)`,
    `const { lang } = await params\nredirect(\`/\${lang}\`)`,
    `${NEXT}const where = { location: next }\nreturn shops.find(where)`,
    `${NEXT}const { origin } = new URL(next, request.url)\nif (origin !== request.nextUrl.origin) { return }\nredirect(next)`,
    `${NEXT}const parsed = schema.safeParse({ next })\nif (!parsed.success) { return }\nredirect(next)`,
    `${NEXT}if (!isSafe([next])) { return }\nredirect(next)`,
    "const PLATFORM_URLS = new Map([['ios', 'https://apps.example']])\nredirect(PLATFORM_URLS.get(id))",
    "redirect(information.get('home'))",
    'const searchParams = searchParamsCache.parse(await props.searchParams)\nredirect(searchParams.next)',
    'const query = requestSchema.parse(raw)\nredirect(query.next)',
  ])('is not seen in %s', (body: string) => {
    expect(reported(inProxy(body))).toEqual([])
  })
})

describe('an allowed origin copied from the request', () => {
  it.each([
    `${ORIGIN}if (origin !== null) { response.headers.set('access-control-allow-origin', origin) }`,
    `${ORIGIN}response.headers.append('Access-Control-Allow-Origin', origin ?? '*')`,
    "response.setHeader('Access-Control-Allow-Origin', req.headers.origin)",
    `${ORIGIN}const headers = { 'Access-Control-Allow-Origin': origin }\nreturn new Response(null, { headers })`,
    "const cors = { 'Access-Control-Allow-Origin': request.headers.get('origin') ?? '' }\nreturn Response.json({}, { headers: cors })",
    "return Response.json({}, { headers: { 'Access-Control-Allow-Origin': request.headers.get('origin') ?? '' } })",
    "const list = await headers()\nconst origin = list.get('origin')\nresponse.headers.set('access-control-allow-origin', origin)",
    "return new Response('', { headers: { 'Access-Control-Allow-Origin': new URL(request.headers.get('referer')).origin } })",
  ])('is reported in %s', (body: string) => {
    expect(reported(inProxy(body))).toEqual(['origin'])
  })

  it.each([
    "response.headers.set('access-control-allow-origin', '*')",
    "response.headers.set('access-control-allow-origin', environment.partnerOrigin)",
    `${ORIGIN}if (PARTNERS.has(origin)) { response.headers.set('access-control-allow-origin', origin) }`,
    `${ORIGIN}const allowed = origin === PARTNER ? origin : PARTNER\nresponse.headers.set('access-control-allow-origin', allowed)`,
    `${ORIGIN}response.headers.set('vary', origin)`,
    "const upstream = await requestJson(url)\nresponse.headers.set('access-control-allow-origin', upstream.headers.get('access-control-allow-origin'))",
    "const upstream = await fetch(url)\nresponse.headers.set('access-control-allow-origin', upstream.headers.get('access-control-allow-origin'))",
  ])('is not seen in %s', (body: string) => {
    expect(reported(inProxy(body))).toEqual([])
  })
})

describe('the sources the rule reads', () => {
  it('are those of the project, not its tests', () => {
    const code: string = inProxy(`${NEXT}redirect(next)`)
    expect(reported(code, 'src/app/go/route.ts')).toEqual(['redirect'])
    expect(reported(code, 'tests/unit/proxy.spec.ts')).not.toContain('redirect')
  })
})
