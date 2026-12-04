// Validated server environment - the single, audited entry point for reading `process.env`.
//
// Every environment variable the application depends on is declared, validated, and narrowed here, then
// passed down as plain typed values.
// The validation core is pure: `loadServerEnvironment` reads the live `process.env` by default, and the
// tests hand it a source of their own, so it is tested without depending on the ambient environment.
//
// Design note: validation and construction happen in a SINGLE pass via a discriminated result, so there
// is no unreachable "re-narrow after validating" branch that no test could ever cover.

/** The validated, narrowed server environment passed down to the rest of the application. */
export interface ServerEnvironment {
  /** Signing secret for Payload tokens. Required; never has a default. */
  readonly payloadSecret: string
  /** Postgres connection string. Required; never has a default. */
  readonly databaseUrl: string
  /**
   * Public base URL of the site. Required in a production build, where it is the only CORS and CSRF origin;
   * outside one it defaults to the local development server.
   */
  readonly serverUrl: string
  /** Where uploaded files are stored. */
  readonly storage: StorageEnvironment
  /** The identity provider every user signs in through. */
  readonly oidc: OidcEnvironment
  /** Where the application's email comes from and how it leaves. */
  readonly mail: MailEnvironment
}

/** An SMTP server that takes the application's email without signing in, as Mailpit on a developer's machine does. */
export interface SmtpServer {
  readonly host: string
  readonly port: number
}

/** Where the application's email comes from and how it leaves. */
export interface MailEnvironment {
  /** The address every email comes from, on a domain the service it leaves through accepts. Required. */
  readonly from: string
  /**
   * The SMTP server every email is sent to. Unset, every email goes through the Amazon SES API, signed by the AWS SDK's
   * default credential chain, such as the role of the ECS task, in the region `AWS_REGION` names.
   */
  readonly smtp: SmtpServer | undefined
}

/** The OpenID Connect provider users sign in through, and this application's client registration there. */
export interface OidcEnvironment {
  /**
   * The issuer, as a browser reaches it and as the tokens name it. A production server asks it only over HTTPS, unless
   * it runs on the loopback interface (see `src/auth/oidc-client.ts`).
   */
  readonly issuer: string
  /** The client ID registered at the provider. */
  readonly clientId: string
  /** The client secret registered at the provider. Required; never has a default. */
  readonly clientSecret: string
  /**
   * The origin this server reaches the issuer at, when it differs from the one a browser uses, as inside a container
   * network. Unset, the server reaches the issuer where a browser does.
   */
  readonly internalOrigin: string | undefined
  /** The ID-token claim that holds the roles: `roles` unless set, `cognito:groups` for Amazon Cognito. */
  readonly rolesClaim: string
  /**
   * Where the provider signs a person out, for a provider whose discovery document names no end-session endpoint, as
   * Amazon Cognito's does not. Unset, a sign-out ends at the provider only through its end-session endpoint.
   */
  readonly logoutUrl: string | undefined
}

/** The key pair storage requests are signed with. */
interface StorageCredentials {
  readonly accessKeyId: string
  readonly secretAccessKey: string
}

/** The S3 bucket uploads are stored in, on Amazon S3 or on an S3-compatible service. */
export interface StorageEnvironment {
  /** The endpoint of an S3-compatible service, such as RustFS. Unset, the bucket is on Amazon S3. */
  readonly endpoint: string | undefined
  /** The bucket uploads are written to. Required. */
  readonly bucket: string
  /** The region requests are signed for. Defaults to us-east-1, which RustFS accepts. */
  readonly region: string
  /**
   * The key pair requests are signed with. Unset, the AWS SDK finds credentials of its own, such as the role of the
   * ECS task the server runs in. Never has a default.
   */
  readonly credentials: StorageCredentials | undefined
}

// `NODE_ENV` is the framework's variable rather than this project's, so it is read with a dot: the bracketed
// reads below are the project's own configuration, each documented in the example file.
type EnvironmentSource = Readonly<Record<string, string | undefined>> & { readonly NODE_ENV?: string | undefined }

type FieldResult = { readonly value: string } | { readonly issue: string }

type EnvironmentResult =
  | { readonly ok: true; readonly environment: ServerEnvironment }
  | { readonly ok: false; readonly issues: readonly string[] }

const DEFAULT_SERVER_URL: string = 'http://localhost:3000'
const DEFAULT_S3_REGION: string = 'us-east-1'
const DEFAULT_ROLES_CLAIM: string = 'roles'
const DEFAULT_SMTP_PORT: number = 25
const HIGHEST_PORT: number = 65_535
// An address with one @ and no space or angle bracket: what a mail server takes as a sender, without a display name.
const ADDRESS: RegExp = /^[^\s<>@]+@[^\s<>@]+$/u
// A port written as digits alone, so neither a sign, a fraction nor an exponent reads as one.
const DIGITS: RegExp = /^\d+$/u

const isNonEmpty = (value: string | undefined): value is string => value !== undefined && value.trim().length > 0

const hasIssue = (result: FieldResult): result is { readonly issue: string } => 'issue' in result

// A required variable: present and non-empty, or it contributes an issue.
const required = (value: string | undefined, name: string): FieldResult =>
  isNonEmpty(value) ? { value } : { issue: `${name} is required and must be non-empty.` }

// A required URL variable: present, non-empty and parseable, or it contributes an issue.
const requiredUrl = (value: string | undefined, name: string): FieldResult => {
  const present: FieldResult = required(value, name)
  if (hasIssue(present)) {
    return present
  }
  return URL.canParse(present.value) ? present : { issue: `${name} must be a valid URL.` }
}

// An optional URL variable: falls back to the default when unset, but a SET value must parse.
const optionalUrl = (value: string | undefined, name: string, fallback: string): FieldResult => {
  if (!isNonEmpty(value)) {
    return { value: fallback }
  }
  return URL.canParse(value) ? { value } : { issue: `${name} must be a valid URL when set.` }
}

const WEB_PROTOCOLS: ReadonlySet<string> = new Set(['https:', 'http:'])

// An optional address a browser is sent to: unset, or an http or https URL, never a scheme a browser would run.
const optionalWebUrl = (value: string | undefined, name: string): FieldResult => {
  if (!isNonEmpty(value)) {
    return { value: '' }
  }
  return URL.canParse(value) && WEB_PROTOCOLS.has(new URL(value).protocol)
    ? { value }
    : { issue: `${name} must be an http or https URL when set.` }
}

// An optional variable: the default when unset or blank, the value otherwise.
const optional = (value: string | undefined, fallback: string): string => (isNonEmpty(value) ? value : fallback)

type StorageResult =
  | { readonly ok: true; readonly storage: StorageEnvironment }
  | { readonly ok: false; readonly issues: readonly string[] }

const issuesOf = (results: readonly FieldResult[]): readonly string[] =>
  results.filter(hasIssue).map((result: { readonly issue: string }): string => result.issue)

type SectionResult = { readonly ok: true } | { readonly ok: false; readonly issues: readonly string[] }

// The issues of the sections that were refused, in the order given.
const sectionIssues = (results: readonly SectionResult[]): readonly string[] =>
  results.flatMap((result: SectionResult): readonly string[] => (result.ok ? [] : result.issues))

type CredentialsResult =
  | { readonly ok: true; readonly credentials: StorageCredentials | undefined }
  | { readonly ok: false; readonly issues: readonly string[] }

// The key pair is set whole or not at all: one key alone signs nothing, and leaving the other to the SDK's own search
// would mix two sources of credentials.
const readStorageCredentials = (source: EnvironmentSource): CredentialsResult => {
  const accessKeyId: string | undefined = source['S3_ACCESS_KEY_ID']
  const secretAccessKey: string | undefined = source['S3_SECRET_ACCESS_KEY']
  if (isNonEmpty(accessKeyId) && isNonEmpty(secretAccessKey)) {
    return { ok: true, credentials: { accessKeyId, secretAccessKey } }
  }
  if (isNonEmpty(accessKeyId) || isNonEmpty(secretAccessKey)) {
    return { ok: false, issues: ['S3_ACCESS_KEY_ID and S3_SECRET_ACCESS_KEY must be set together or both left empty.'] }
  }
  return { ok: true, credentials: undefined }
}

// The upload storage, validated the same way: the bucket present, the optional endpoint a URL, and the key pair whole
// or absent.
const readStorageEnvironment = (source: EnvironmentSource): StorageResult => {
  const endpoint: FieldResult = optionalUrl(source['S3_ENDPOINT'], 'S3_ENDPOINT', '')
  const bucket: FieldResult = required(source['S3_BUCKET'], 'S3_BUCKET')
  const credentials: CredentialsResult = readStorageCredentials(source)
  if (hasIssue(endpoint) || hasIssue(bucket) || !credentials.ok) {
    return { ok: false, issues: [...issuesOf([endpoint, bucket]), ...(credentials.ok ? [] : credentials.issues)] }
  }
  return {
    ok: true,
    storage: {
      endpoint: endpoint.value === '' ? undefined : endpoint.value,
      bucket: bucket.value,
      region: optional(source['S3_REGION'], DEFAULT_S3_REGION),
      credentials: credentials.credentials,
    },
  }
}

type MailResult =
  | { readonly ok: true; readonly mail: MailEnvironment }
  | { readonly ok: false; readonly issues: readonly string[] }

type PortResult = { readonly port: number } | { readonly issue: string }

// The SMTP port: 25 when unset, otherwise a whole number of a port.
const readSmtpPort = (value: string | undefined): PortResult => {
  if (!isNonEmpty(value)) {
    return { port: DEFAULT_SMTP_PORT }
  }
  const port: number = Number(value.trim())
  return DIGITS.test(value.trim()) && port > 0 && port <= HIGHEST_PORT
    ? { port }
    : { issue: `MAIL_SMTP_PORT must be a port number between 1 and ${String(HIGHEST_PORT)} when set.` }
}

// The email, validated the same way: the sender present and an address, and the SMTP port a port when it is set.
const readMailEnvironment = (source: EnvironmentSource): MailResult => {
  const present: FieldResult = required(source['MAIL_FROM'], 'MAIL_FROM')
  const from: FieldResult =
    hasIssue(present) || ADDRESS.test(present.value.trim())
      ? present
      : { issue: 'MAIL_FROM must be an email address, such as no-reply@example.test.' }
  const host: string | undefined = source['MAIL_SMTP_HOST']
  const port: PortResult = readSmtpPort(source['MAIL_SMTP_PORT'])
  if (hasIssue(from) || 'issue' in port) {
    return { ok: false, issues: [...issuesOf([from]), ...('issue' in port ? [port.issue] : [])] }
  }
  return {
    ok: true,
    mail: { from: from.value.trim(), smtp: isNonEmpty(host) ? { host: host.trim(), port: port.port } : undefined },
  }
}

type OidcResult =
  | { readonly ok: true; readonly oidc: OidcEnvironment }
  | { readonly ok: false; readonly issues: readonly string[] }

// The identity provider, validated the same way: the issuer, the client ID and the client secret present, the issuer,
// the optional internal origin and the optional logout URL URLs.
const readOidcEnvironment = (source: EnvironmentSource): OidcResult => {
  const issuer: FieldResult = requiredUrl(source['OIDC_ISSUER'], 'OIDC_ISSUER')
  const clientId: FieldResult = required(source['OIDC_CLIENT_ID'], 'OIDC_CLIENT_ID')
  const clientSecret: FieldResult = required(source['OIDC_CLIENT_SECRET'], 'OIDC_CLIENT_SECRET')
  const internalOrigin: FieldResult = optionalUrl(source['OIDC_INTERNAL_ORIGIN'], 'OIDC_INTERNAL_ORIGIN', '')
  const logoutUrl: FieldResult = optionalWebUrl(source['OIDC_LOGOUT_URL'], 'OIDC_LOGOUT_URL')
  const fields: readonly FieldResult[] = [issuer, clientId, clientSecret, internalOrigin, logoutUrl]
  if (
    hasIssue(issuer) ||
    hasIssue(clientId) ||
    hasIssue(clientSecret) ||
    hasIssue(internalOrigin) ||
    hasIssue(logoutUrl)
  ) {
    return { ok: false, issues: issuesOf(fields) }
  }
  return {
    ok: true,
    oidc: {
      issuer: issuer.value,
      clientId: clientId.value,
      clientSecret: clientSecret.value,
      internalOrigin: internalOrigin.value === '' ? undefined : new URL(internalOrigin.value).origin,
      rolesClaim: optional(source['OIDC_ROLES_CLAIM'], DEFAULT_ROLES_CLAIM).trim(),
      logoutUrl: logoutUrl.value === '' ? undefined : logoutUrl.value,
    },
  }
}

// The public origin. A production build has to be told it: falling back to the development address there would
// make localhost the only CORS and CSRF origin, and Payload then ignores the session cookie of every admin request
// from the real origin, so each save fails as unauthenticated with nothing saying why.
const readServerUrl = (source: EnvironmentSource): FieldResult =>
  source.NODE_ENV === 'production'
    ? requiredUrl(source['NEXT_PUBLIC_SERVER_URL'], 'NEXT_PUBLIC_SERVER_URL')
    : optionalUrl(source['NEXT_PUBLIC_SERVER_URL'], 'NEXT_PUBLIC_SERVER_URL', DEFAULT_SERVER_URL)

// Validate and construct in one pass. The `||` guard narrows every field to its success variant for
// the type-checker; the parallel `issues` list carries the human-readable problems.
const readServerEnvironment = (source: EnvironmentSource): EnvironmentResult => {
  const secret: FieldResult = required(source['PAYLOAD_SECRET'], 'PAYLOAD_SECRET')
  const database: FieldResult = required(source['DATABASE_URL'], 'DATABASE_URL')
  const server: FieldResult = readServerUrl(source)
  const storage: StorageResult = readStorageEnvironment(source)
  const oidc: OidcResult = readOidcEnvironment(source)
  const mail: MailResult = readMailEnvironment(source)

  if (hasIssue(secret) || hasIssue(database) || hasIssue(server) || !storage.ok || !oidc.ok || !mail.ok) {
    const issues: readonly string[] = [...issuesOf([secret, database, server]), ...sectionIssues([storage, oidc, mail])]
    return { ok: false, issues }
  }

  return {
    ok: true,
    environment: {
      payloadSecret: secret.value,
      databaseUrl: database.value,
      serverUrl: server.value,
      storage: storage.storage,
      oidc: oidc.oidc,
      mail: mail.mail,
    },
  }
}

/**
 * Read, validate, and narrow the server environment, throwing an aggregated error that lists EVERY
 * problem at once rather than failing on the first.
 * @param source the variables to read, `process.env` unless a caller such as a test names others.
 * @returns the validated environment.
 */
export const loadServerEnvironment = (source: EnvironmentSource = process.env): ServerEnvironment => {
  const result: EnvironmentResult = readServerEnvironment(source)
  if (!result.ok) {
    const detail: string = result.issues.map((issue: string): string => `  - ${issue}`).join('\n')
    throw new Error(`Invalid environment configuration:\n${detail}`)
  }
  return result.environment
}

/**
 * Whether the application is running outside a production build.
 *
 * Separate from {@link ServerEnvironment} on purpose. The proxy (`src/proxy.ts`), the session cookie and the
 * front page read it, and the proxy runs on every request: routing it through {@link loadServerEnvironment}
 * would make a missing `PAYLOAD_SECRET` fail every request rather than the one boot that should have caught
 * it. `NODE_ENV` is not part of the validated contract (see `EnvironmentSource`).
 * @returns true unless NODE_ENV names a production build.
 */
export const isDevelopment = (): boolean => process.env.NODE_ENV !== 'production'
