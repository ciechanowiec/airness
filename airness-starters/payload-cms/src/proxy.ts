import { type NextRequest, NextResponse } from 'next/server'
import { isDevelopment } from '@/lib/environment'
import { contentSecurityPolicy, type Framing, framingOf, staticSecurityHeaders } from '@/lib/security-headers'

// The only place a per-request security value can be produced: a nonce has to differ per response, so
// it cannot come from `next.config.ts`, which is read once.
//
// Named `proxy` rather than `middleware`: Next.js 16 deprecates the middleware file convention, and
// the governing standard bans calling an API its own supplier marks deprecated. Nothing reported it -
// `next build` says so in a warning, which is not a finding, and the lint rule that bans a deprecated
// API reads typed symbols rather than a framework's file naming.
//
// The nonce is what lets the script policy refuse `'unsafe-inline'` at all. Next.js reads it back out
// of the request's own Content-Security-Policy header and stamps it onto the scripts it injects, so
// those run while anything an editor managed to store does not.
//
// The policy itself is built in `src/lib/security-headers.ts`, which decides everything and reads
// nothing; what is left here is the interception, which is the one part that cannot be pure.

// Base64 of a v4 UUID: unpredictable per request, which is the whole requirement, and available on the
// Edge runtime without importing anything.
const newNonce = (): string => btoa(crypto.randomUUID())

// The identity provider's origins, which the log-out control's redirect leads to: the issuer's, and the logout URL's
// where one is set. Read here rather than through the validated environment for the reason `isDevelopment` is; a value
// that is not a URL is left out, and the validated environment refuses it at boot.
const identityProviderOrigins = (): readonly string[] =>
  [process.env['OIDC_ISSUER'], process.env['OIDC_LOGOUT_URL']]
    .filter((address: string | undefined): address is string => address !== undefined && URL.canParse(address))
    .map((address: string): string => new URL(address).origin)

// A multipart body is split at the boundary its content type names. Next.js and Payload both answer one that names none
// as a failure of their own, so it is refused here, before either reads it.
const isUnreadableForm = (request: NextRequest): boolean => {
  const type: string = request.headers.get('content-type') ?? ''
  return /^\s*multipart\//iu.test(type) && !/;\s*boundary=\s*"?[^\s";]/iu.test(type)
}

// PostgreSQL stores no NUL character, so a query that carries one fails, and Payload and a page alike answer that as a
// failure of their own. No address of the application holds one, so it is refused here, before either reads it.
const isNamingNul = ({ nextUrl }: NextRequest): boolean => `${nextUrl.pathname}${nextUrl.search}`.includes('%00')

// An address whose escapes form no text, as `/_next/%FF`, which Next.js answers as a failure of its own.
const isUndecodable = ({ url }: NextRequest): boolean => {
  try {
    decodeURIComponent(new URL(url).pathname)
    return false
  } catch {
    return true
  }
}

// The extensions the files of `public` have. A page may have a dot in its address, so a dot alone names no file.
const STATIC_EXTENSIONS: ReadonlySet<string> = new Set<string>(
  (
    'avif css csv doc docx eot gif gz htm html ico jpeg jpg js json m4a map md mjs mov mp3 mp4 ogg ogv otf pdf png ppt pptx ' +
    'svg ttf txt vtt wasm wav webm webmanifest webp woff woff2 xls xlsx xml zip'
  ).split(' '),
)

// Next.js serves a file of `public` to a GET or a HEAD and answers any other method at one as a failure of its own. An
// address below `/api/` is a route handler's.
const isWritingFile = ({ method, url }: NextRequest): boolean => {
  const { pathname }: URL = new URL(url)
  const extension: string = pathname.slice(pathname.lastIndexOf('.') + 1).toLowerCase()
  return !(['GET', 'HEAD'].includes(method) || pathname.startsWith('/api/')) && STATIC_EXTENSIONS.has(extension)
}

// What answers a request Next.js or Payload would fail on, so no visitor can raise the alarms of a real failure.
const refusalOf = (request: NextRequest): NextResponse | undefined => {
  if (isWritingFile(request)) {
    return new NextResponse('Method Not Allowed', {
      status: 405,
      headers: { allow: 'GET, HEAD', 'cache-control': 'no-store' },
    })
  }
  return isUnreadableForm(request) || isUndecodable(request) || isNamingNul(request)
    ? new NextResponse('Bad Request', { status: 400, headers: { 'cache-control': 'no-store' } })
    : undefined
}

/**
 * Answer a request with the security headers the application has decided on.
 * @param request - the incoming request, whose headers carry the nonce through to the renderer.
 * @returns the response, carrying the policy on both the request and the response.
 */
export const proxy = (request: NextRequest): NextResponse => {
  const nonce: string = newNonce()
  const isDevelopmentServer: boolean = isDevelopment()
  const framing: Framing = framingOf(request.nextUrl.pathname)
  const policy: string = contentSecurityPolicy(nonce, isDevelopmentServer, framing, identityProviderOrigins())
  const headers: Readonly<Record<string, string>> = staticSecurityHeaders(isDevelopmentServer, framing)

  // Set on the REQUEST as well as the response: this is where Next.js looks for the nonce when it
  // renders, and a policy present only on the response would leave its own scripts unnonced and blocked.
  const forwarded: Headers = new Headers(request.headers)
  forwarded.set('x-nonce', nonce)
  forwarded.set('content-security-policy', policy)

  const response: NextResponse = refusalOf(request) ?? NextResponse.next({ request: { headers: forwarded } })
  response.headers.set('content-security-policy', policy)
  for (const [name, value] of Object.entries(headers)) {
    response.headers.set(name, value)
  }
  return response
}

/**
 * Where this runs: everything but the static assets, which carry no markup for a policy to govern and
 * would only pay the cost of running it on each one.
 */
export const config: { readonly matcher: readonly string[] } = {
  matcher: ['/((?!_next/static|_next/image).*)'],
}
