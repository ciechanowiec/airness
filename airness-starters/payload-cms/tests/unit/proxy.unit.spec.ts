import { NextRequest, type NextResponse } from 'next/server'
import { afterEach, describe, expect, it } from 'vitest'
import { config, proxy } from '@/proxy'
import { directiveOf } from '../helpers/csp'

// A real request against the real proxy. Nothing here is substituted: NextRequest is the type the
// framework hands the function in production, and the response carries the headers a browser would get.
const respondToHome = (): NextResponse => proxy(new NextRequest(new Request('http://localhost:3000/')))

const policyOf = (response: NextResponse): string => response.headers.get('content-security-policy') ?? ''

describe('the headers every response carries', () => {
  it('tells the browser not to re-interpret a response type', () => {
    expect(respondToHome().headers.get('x-content-type-options')).toBe('nosniff')
  })

  it('states a referrer policy rather than leaving the default', () => {
    expect(respondToHome().headers.get('referrer-policy')).toBe('strict-origin-when-cross-origin')
  })

  it('refuses framing in both the header and the policy', () => {
    const response: NextResponse = respondToHome()
    expect(response.headers.get('x-frame-options')).toBe('DENY')
    expect(directiveOf(policyOf(response), 'frame-ancestors')).toBe("frame-ancestors 'none'")
  })
})

// The nonce is the whole reason the script policy can refuse unsafe-inline, so what it is worth
// asserting is that it exists, that it is not reused, and that the renderer can find it.
describe('the script policy and its nonce', () => {
  it('admits script by nonce rather than by permitting inline script', () => {
    const script: string = directiveOf(policyOf(respondToHome()), 'script-src')
    expect(script).toContain("'nonce-")
    expect(script).not.toContain("'unsafe-inline'")
  })

  it('issues a different nonce to each response, so one cannot be replayed', () => {
    expect(policyOf(respondToHome())).not.toBe(policyOf(respondToHome()))
  })

  it('constrains what a document may load even before script is considered', () => {
    expect(directiveOf(policyOf(respondToHome()), 'default-src')).toBe("default-src 'self'")
    expect(directiveOf(policyOf(respondToHome()), 'object-src')).toBe("object-src 'none'")
  })
})

describe('the one page a frame may show', () => {
  it('lets the admin panel on this origin frame the draft preview, in the header and the policy', () => {
    const response: NextResponse = proxy(new NextRequest(new Request('http://localhost:3000/preview/posts/a-draft')))
    expect(response.headers.get('x-frame-options')).toBe('SAMEORIGIN')
    expect(directiveOf(policyOf(response), 'frame-ancestors')).toBe("frame-ancestors 'self'")
  })
})

// A request with a body of the given type, whose form Next.js or Payload would read.
const respondTo = (type: string): NextResponse =>
  proxy(
    new NextRequest(
      new Request('http://localhost:3000/api/users', {
        method: 'POST',
        headers: { 'content-type': type },
        body: 'x',
      }),
    ),
  )

// Next.js and Payload answer such a body 500, so a visitor could raise an alarm at will.
describe('a multipart body', () => {
  it.each(['multipart/form-data', 'Multipart/Form-Data; charset=utf-8', 'multipart/form-data; boundary=""'])(
    'is refused with the security headers when it names no boundary, as in %s',
    (type: string) => {
      const response: NextResponse = respondTo(type)
      expect(response.status).toBe(400)
      expect(response.headers.get('x-content-type-options')).toBe('nosniff')
    },
  )

  it.each([
    'multipart/form-data; boundary=x',
    'multipart/form-data; charset=utf-8; Boundary="x y"',
    'application/json',
  ])('and any other body are passed on when they can be read, as in %s', (type: string) => {
    expect(respondTo(type).headers.get('x-middleware-next')).toBe('1')
  })
})

const statusOf = (address: string): number =>
  proxy(new NextRequest(new Request(`http://localhost:3000${address}`))).status

// PostgreSQL refuses the character, so a visitor could raise an alarm at will.
describe('an address holding a NUL character', () => {
  it.each(['/posts/%00', '/posts?page=%00', '/api/posts?where[title][equals]=a%00'])(
    'is refused, as in %s',
    (address: string) => {
      expect(statusOf(address)).toBe(400)
    },
  )

  it.each(['/posts/%2500', '/posts?page=1', '/api/posts?where[title][equals]=100%25'])(
    'and any other address is passed on, as in %s',
    (address: string) => {
      expect(statusOf(address)).toBe(200)
    },
  )
})

const respondToMethod = (method: string, address: string): NextResponse =>
  proxy(new NextRequest(new Request(`http://localhost:3000${address}`, { method })))

// Next.js answers each of these 500 before any page or route handler runs.
describe('a request Next.js itself would fail on', () => {
  it.each(['/_next/%FF', '/posts/%', '/%E0%A4%A'])('is refused at the undecodable address %s', (address: string) => {
    expect(statusOf(address)).toBe(400)
  })

  it.each([
    ['POST', '/robots.txt'],
    ['PUT', '/images/harbour.PNG'],
    ['POST', '/favicon.ico'],
    ['POST', '/fonts/harbour.ttf'],
  ])('is refused when it is a %s to the static file %s', (method: string, address: string) => {
    const response: NextResponse = respondToMethod(method, address)
    expect(response.status).toBe(405)
    expect(response.headers.get('allow')).toBe('GET, HEAD')
    expect(response.headers.get('x-content-type-options')).toBe('nosniff')
  })

  it.each([
    ['GET', '/robots.txt'],
    ['HEAD', '/robots.txt'],
    ['POST', '/posts/version-1.2'],
    ['POST', '/api/export.json'],
  ])('is no %s to %s, which is passed on', (method: string, address: string) => {
    expect(respondToMethod(method, address).status).toBe(200)
  })
})

describe('where the proxy runs', () => {
  it('skips the static assets, which carry no markup for a policy to govern', () => {
    const [matcher] = config.matcher
    expect(matcher).toContain('_next/static')
    expect(matcher).not.toContain('favicon')
  })
})

// The run's identity provider is named by OIDC_ISSUER, which the services wrapper sets; it sets no OIDC_LOGOUT_URL,
// since its Keycloak names an end-session endpoint.
describe('where a form may lead', () => {
  afterEach(() => {
    delete process.env['OIDC_LOGOUT_URL']
  })

  it("admits the identity provider's origin, where the log-out control's redirect goes", () => {
    const issuer: URL = new URL(process.env['OIDC_ISSUER'] ?? '')
    expect(directiveOf(policyOf(respondToHome()), 'form-action')).toBe(`form-action 'self' ${issuer.origin}`)
  })

  it("admits the logout URL's origin too, where a provider without an end-session endpoint signs people out", () => {
    const issuer: URL = new URL(process.env['OIDC_ISSUER'] ?? '')
    process.env['OIDC_LOGOUT_URL'] = 'https://sign-out.example.test/logout'
    expect(directiveOf(policyOf(respondToHome()), 'form-action')).toBe(
      `form-action 'self' ${issuer.origin} https://sign-out.example.test`,
    )
  })

  it('leaves out a logout URL that is not a URL', () => {
    const issuer: URL = new URL(process.env['OIDC_ISSUER'] ?? '')
    process.env['OIDC_LOGOUT_URL'] = 'not a url'
    expect(directiveOf(policyOf(respondToHome()), 'form-action')).toBe(`form-action 'self' ${issuer.origin}`)
  })
})
