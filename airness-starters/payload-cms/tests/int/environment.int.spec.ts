import * as fc from 'fast-check'
import { describe, expect, it } from 'vitest'
import { isDevelopment, loadServerEnvironment, type ServerEnvironment } from '@/lib/environment'

// A value guaranteed non-empty after trimming: prefixing a non-space char makes `trim()` keep it.
const nonEmpty: fc.Arbitrary<string> = fc.string().map((suffix: string): string => `x${suffix}`)

// A sender, which every source holds unless a case names another value for it, so the cases about the other
// variables judge only those.
const SENDER: [string, string] = ['MAIL_FROM', 'no-reply@example.test']

// Build an env source from [name, value] pairs. The names are passed as string literals (not object
// keys) so the SCREAMING_CASE environment-variable names stay clear of the camelCase naming rules.
const bareEnvironmentFrom = (pairs: [string, string][]): ServerEnvironment =>
  loadServerEnvironment(Object.fromEntries([SENDER, ...pairs]))

// A complete upload storage configuration, so the cases about the other variables judge only those.
const STORAGE: [string, string][] = [
  ['S3_ENDPOINT', 'http://127.0.0.1:9000'],
  ['S3_BUCKET', 'uploads'],
  ['S3_ACCESS_KEY_ID', 'access'],
  ['S3_SECRET_ACCESS_KEY', 'storage-key'],
]

// A complete identity provider, likewise.
const OIDC: [string, string][] = [
  ['OIDC_ISSUER', 'https://id.example.com/realms/site'],
  ['OIDC_CLIENT_ID', 'admin-panel'],
  ['OIDC_CLIENT_SECRET', 'client-key'],
]

const environmentFrom = (pairs: [string, string][]): ServerEnvironment =>
  bareEnvironmentFrom([...STORAGE, ...OIDC, ...pairs])

const SECRET: [string, string] = ['PAYLOAD_SECRET', 's']
const DATABASE: [string, string] = ['DATABASE_URL', 'd']

// The message a call rejects with, as a value. These specs assert the exact wording, so the throw has
// to be caught rather than matched by pattern.
const messageFrom = (call: () => unknown): string => {
  try {
    call()
  } catch (error: unknown) {
    return error instanceof Error ? error.message : String(error)
  }
  return ''
}

describe('loadServerEnvironment', () => {
  it('returns every field when the source is complete and valid', () => {
    const environment: ServerEnvironment = environmentFrom([
      ['PAYLOAD_SECRET', 'a-secret'],
      ['DATABASE_URL', 'postgres://u:p@localhost:5432/db'],
      ['NEXT_PUBLIC_SERVER_URL', 'https://example.com'],
    ])
    expect(environment).toEqual({
      payloadSecret: 'a-secret',
      databaseUrl: 'postgres://u:p@localhost:5432/db',
      serverUrl: 'https://example.com',
      storage: {
        endpoint: 'http://127.0.0.1:9000',
        bucket: 'uploads',
        region: 'us-east-1',
        credentials: { accessKeyId: 'access', secretAccessKey: 'storage-key' },
      },
      oidc: {
        issuer: 'https://id.example.com/realms/site',
        clientId: 'admin-panel',
        clientSecret: 'client-key',
        internalOrigin: undefined,
        rolesClaim: 'roles',
        logoutUrl: undefined,
      },
      mail: { from: 'no-reply@example.test', smtp: undefined },
    })
  })

  it('defaults the server URL to localhost when NEXT_PUBLIC_SERVER_URL is unset', () => {
    const environment: ServerEnvironment = environmentFrom([SECRET, DATABASE])
    expect(environment.serverUrl).toBe('http://localhost:3000')
  })

  it('defaults the server URL when NEXT_PUBLIC_SERVER_URL is blank', () => {
    const environment: ServerEnvironment = environmentFrom([
      SECRET,
      DATABASE,
      ['NEXT_PUBLIC_SERVER_URL', ' '.repeat(3)],
    ])
    expect(environment.serverUrl).toBe('http://localhost:3000')
  })
})

// A production build has no development server to fall back to, so it must be told its public origin.
describe('the server URL of a production build', () => {
  const Production: [string, string] = ['NODE_ENV', 'production']

  it('is required, rather than defaulted to localhost', () => {
    expect(messageFrom(() => environmentFrom([SECRET, DATABASE, Production]))).toBe(
      'Invalid environment configuration:\n  - NEXT_PUBLIC_SERVER_URL is required and must be non-empty.',
    )
  })

  it('is the one NEXT_PUBLIC_SERVER_URL names', () => {
    const environment: ServerEnvironment = environmentFrom([
      SECRET,
      DATABASE,
      Production,
      ['NEXT_PUBLIC_SERVER_URL', 'https://cms.example.com'],
    ])
    expect(environment.serverUrl).toBe('https://cms.example.com')
  })
})

// A scheme no deployment's provider answers over, which the production rule refuses.
const PLAIN_HTTP: string = 'http'

// The identity provider users sign in through.
describe('the identity provider', () => {
  it('keeps the origin OIDC_INTERNAL_ORIGIN names, without a path', () => {
    const internal: [string, string] = ['OIDC_INTERNAL_ORIGIN', `${PLAIN_HTTP}://keycloak:8080/ignored`]
    expect(environmentFrom([SECRET, DATABASE, internal]).oidc.internalOrigin).toBe(`${PLAIN_HTTP}://keycloak:8080`)
  })

  it('names every missing provider variable', () => {
    const message: string = messageFrom(() => bareEnvironmentFrom([...STORAGE, SECRET, DATABASE]))
    expect(message).toBe(
      [
        'Invalid environment configuration:',
        '  - OIDC_ISSUER is required and must be non-empty.',
        '  - OIDC_CLIENT_ID is required and must be non-empty.',
        '  - OIDC_CLIENT_SECRET is required and must be non-empty.',
      ].join('\n'),
    )
  })

  it('rejects an internal origin that is not a URL', () => {
    const internal: [string, string] = ['OIDC_INTERNAL_ORIGIN', 'keycloak']
    expect(messageFrom(() => environmentFrom([SECRET, DATABASE, internal]))).toContain('OIDC_INTERNAL_ORIGIN')
  })

  it('admits a plain-HTTP issuer, which the client checks when it asks', () => {
    const issuer: [string, string] = ['OIDC_ISSUER', `${PLAIN_HTTP}://id.example.com/realms/site`]
    expect(environmentFrom([SECRET, DATABASE, issuer]).oidc.issuer).toBe(issuer[1])
  })

  it.each([
    { name: 'unset', pairs: [] },
    { name: 'blank', pairs: [['OIDC_ROLES_CLAIM', ' '.repeat(3)]] },
  ] as { name: string; pairs: [string, string][] }[])(
    'reads the roles from the claim roles when OIDC_ROLES_CLAIM is $name',
    ({ pairs }) => {
      expect(environmentFrom([SECRET, DATABASE, ...pairs]).oidc.rolesClaim).toBe('roles')
    },
  )

  it('reads the roles from the claim OIDC_ROLES_CLAIM names, a colon included, as Amazon Cognito names its groups', () => {
    const claim: [string, string] = ['OIDC_ROLES_CLAIM', 'cognito:groups']
    expect(environmentFrom([SECRET, DATABASE, claim]).oidc.rolesClaim).toBe('cognito:groups')
  })

  it.each(['https://sign-in.example.test/logout', `${PLAIN_HTTP}://localhost:8080/logout`])(
    'keeps the logout URL %s',
    (url: string) => {
      expect(environmentFrom([SECRET, DATABASE, ['OIDC_LOGOUT_URL', url]]).oidc.logoutUrl).toBe(url)
    },
  )

  it('has no logout URL when OIDC_LOGOUT_URL is blank', () => {
    expect(environmentFrom([SECRET, DATABASE, ['OIDC_LOGOUT_URL', ' ']]).oidc.logoutUrl).toBeUndefined()
  })

  it.each(['sign-in.example.test/logout', 'javascript:alert(1)'])('rejects the logout URL %s', (url: string) => {
    expect(messageFrom(() => environmentFrom([SECRET, DATABASE, ['OIDC_LOGOUT_URL', url]]))).toBe(
      'Invalid environment configuration:\n  - OIDC_LOGOUT_URL must be an http or https URL when set.',
    )
  })
})

// The other half of the same question: what the parser rejects, and exactly how it says so.
describe('loadServerEnvironment rejections', () => {
  it('throws with exactly one bullet when only PAYLOAD_SECRET is missing', () => {
    const message: string = messageFrom(() => environmentFrom([DATABASE]))
    // Exact, single-issue message: a valid field contributes NO bullet. This pins the `.filter`
    // that drops non-issue fields - without it, valid fields would add `  - undefined` lines.
    const expected: string = [
      'Invalid environment configuration:',
      '  - PAYLOAD_SECRET is required and must be non-empty.',
    ].join('\n')
    expect(message).toBe(expected)
  })

  it('throws and names DATABASE_URL when it is missing', () => {
    expect(() => environmentFrom([SECRET])).toThrow(/DATABASE_URL/)
  })

  it('treats a whitespace-only required value as missing', () => {
    expect(() => environmentFrom([['PAYLOAD_SECRET', ' '.repeat(3)], DATABASE])).toThrow(/PAYLOAD_SECRET/)
  })

  it('rejects a NEXT_PUBLIC_SERVER_URL that is set but not a valid URL', () => {
    expect(() => environmentFrom([SECRET, DATABASE, ['NEXT_PUBLIC_SERVER_URL', 'not a url']])).toThrow(
      /NEXT_PUBLIC_SERVER_URL/,
    )
  })

  it('aggregates every problem into one exactly-formatted error rather than failing on the first', () => {
    const message: string = messageFrom(() => environmentFrom([['NEXT_PUBLIC_SERVER_URL', 'nope']]))
    // Asserting the EXACT message (not just `toContain` the var names) pins the formatting - the
    // prefix, the `  - ` bullet, the `\n` separator, and each issue's wording - so a regression that
    // changes any of those static strings is caught (it would otherwise survive a contains-check).
    const expected: string = [
      'Invalid environment configuration:',
      '  - PAYLOAD_SECRET is required and must be non-empty.',
      '  - DATABASE_URL is required and must be non-empty.',
      '  - NEXT_PUBLIC_SERVER_URL must be a valid URL when set.',
    ].join('\n')
    expect(message).toBe(expected)
  })
})

describe('loadServerEnvironment properties (fast-check)', () => {
  it('preserves the secret and database, and defaults the server URL, for any non-empty inputs', async () => {
    await fc.assert(
      fc.property(nonEmpty, nonEmpty, (secret: string, database: string): boolean => {
        const environment: ServerEnvironment = environmentFrom([
          ['PAYLOAD_SECRET', secret],
          ['DATABASE_URL', database],
        ])
        return (
          environment.payloadSecret === secret &&
          environment.databaseUrl === database &&
          environment.serverUrl === 'http://localhost:3000'
        )
      }),
    )
  })

  it('preserves any valid web URL as the server URL', async () => {
    await fc.assert(
      fc.property(
        nonEmpty,
        nonEmpty,
        fc.webUrl(),
        (secret: string, database: string, url: string): boolean =>
          environmentFrom([
            ['PAYLOAD_SECRET', secret],
            ['DATABASE_URL', database],
            ['NEXT_PUBLIC_SERVER_URL', url],
          ]).serverUrl === url,
      ),
    )
  })

  it('always throws (naming the key) when a required variable is absent', async () => {
    await fc.assert(
      fc.property(nonEmpty, (database: string): boolean => {
        try {
          environmentFrom([['DATABASE_URL', database]])
          return false
        } catch (error: unknown) {
          return error instanceof Error && error.message.includes('PAYLOAD_SECRET')
        }
      }),
    )
  })
})

describe('loadServerEnvironment on the ambient environment', () => {
  it('reads and validates the ambient process environment (populated by dotenv in setup)', () => {
    const environment: ServerEnvironment = loadServerEnvironment()
    expect(environment.payloadSecret.length).toBeGreaterThan(0)
    expect(environment.databaseUrl.length).toBeGreaterThan(0)
  })
})

// The proxy (`src/proxy.ts`) asks this on every request to decide one CSP directive, so what it answers under the
// suite's own NODE_ENV is the behaviour worth pinning: anything that is not a production build is
// development, including NODE_ENV being unset entirely.
describe('isDevelopment', () => {
  it('reports development while the suite runs, which is not a production build', () => {
    expect(isDevelopment()).toBe(true)
  })
})

describe('upload storage environment', () => {
  it('signs for the region S3_REGION names', () => {
    expect(environmentFrom([SECRET, DATABASE, ['S3_REGION', 'eu-central-1']]).storage.region).toBe('eu-central-1')
  })

  it('requires only the bucket when no storage variable is set', () => {
    const message: string = messageFrom(() => bareEnvironmentFrom([...OIDC, SECRET, DATABASE]))
    expect(message).toBe('Invalid environment configuration:\n  - S3_BUCKET is required and must be non-empty.')
  })

  // In AWS the bucket is on Amazon S3, and the role of the ECS task signs the requests.
  it('reaches Amazon S3 with the credentials the SDK finds when the endpoint and the key pair are unset', () => {
    const environment: ServerEnvironment = bareEnvironmentFrom([...OIDC, SECRET, DATABASE, ['S3_BUCKET', 'uploads']])
    expect(environment.storage).toEqual({
      endpoint: undefined,
      bucket: 'uploads',
      region: 'us-east-1',
      credentials: undefined,
    })
  })

  it('treats a blank endpoint and blank keys as unset', () => {
    const blank: string = ' '.repeat(3)
    const environment: ServerEnvironment = bareEnvironmentFrom([
      ...OIDC,
      SECRET,
      DATABASE,
      ['S3_BUCKET', 'uploads'],
      ['S3_ENDPOINT', blank],
      ['S3_ACCESS_KEY_ID', blank],
      ['S3_SECRET_ACCESS_KEY', blank],
    ])
    expect([environment.storage.endpoint, environment.storage.credentials]).toEqual([undefined, undefined])
  })

  it.each([
    ['S3_ACCESS_KEY_ID', 'access'],
    ['S3_SECRET_ACCESS_KEY', 'storage-key'],
  ] as [string, string][])('refuses %s without the other key', (name: string, value: string) => {
    const message: string = messageFrom(() =>
      bareEnvironmentFrom([...OIDC, SECRET, DATABASE, ['S3_BUCKET', 'uploads'], [name, value]]),
    )
    expect(message).toBe(
      'Invalid environment configuration:\n  - S3_ACCESS_KEY_ID and S3_SECRET_ACCESS_KEY must be set together or both left empty.',
    )
  })

  it('rejects an S3_ENDPOINT that is not a URL', () => {
    expect(messageFrom(() => environmentFrom([SECRET, DATABASE, ['S3_ENDPOINT', 'not a url']]))).toBe(
      'Invalid environment configuration:\n  - S3_ENDPOINT must be a valid URL when set.',
    )
  })
})

describe('email environment', () => {
  it('sends by SMTP to the server MAIL_SMTP_HOST names, on port 25 unless MAIL_SMTP_PORT names another', () => {
    expect(environmentFrom([SECRET, DATABASE, ['MAIL_SMTP_HOST', ' mail ']]).mail.smtp).toEqual({
      host: 'mail',
      port: 25,
    })
    expect(
      environmentFrom([SECRET, DATABASE, ['MAIL_SMTP_HOST', 'mail'], ['MAIL_SMTP_PORT', '1025']]).mail.smtp,
    ).toEqual({ host: 'mail', port: 1025 })
  })

  it('sends through Amazon SES when MAIL_SMTP_HOST is blank', () => {
    expect(environmentFrom([SECRET, DATABASE, ['MAIL_SMTP_HOST', ' ']]).mail).toEqual({
      from: 'no-reply@example.test',
      smtp: undefined,
    })
  })

  it('requires MAIL_FROM, and an address in it', () => {
    expect(messageFrom(() => environmentFrom([SECRET, DATABASE, ['MAIL_FROM', '']]))).toBe(
      'Invalid environment configuration:\n  - MAIL_FROM is required and must be non-empty.',
    )
    expect(
      messageFrom(() => environmentFrom([SECRET, DATABASE, ['MAIL_FROM', 'Starter <no-reply@example.test>']])),
    ).toBe('Invalid environment configuration:\n  - MAIL_FROM must be an email address, such as no-reply@example.test.')
  })

  it.each(['0', '65536', '25.5', '-25', 'smtp'])('rejects %s as MAIL_SMTP_PORT', (port: string) => {
    expect(messageFrom(() => environmentFrom([SECRET, DATABASE, ['MAIL_SMTP_PORT', port]]))).toBe(
      'Invalid environment configuration:\n  - MAIL_SMTP_PORT must be a port number between 1 and 65535 when set.',
    )
  })
})
