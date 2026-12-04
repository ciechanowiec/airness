import { describe, expect, it } from 'vitest'
import { findAbsentSecretAcceptances, findFailOpenSecretGuards } from '@/lint/source-security.js'
import type { SourceViolation } from '@/lint/source-violation.js'

const rulesOf = (source: string): readonly string[] =>
  findFailOpenSecretGuards(source).map((violation: SourceViolation): string => violation.rule)

const acceptancesOf = (source: string): readonly string[] =>
  findAbsentSecretAcceptances(source).map((violation: SourceViolation): string => violation.rule)

describe('no-fail-open-secret-guard', () => {
  it.each(['secret', 'cronSecret', 'authToken', 'apiKey', 'environment.CRON_SECRET'])(
    'reports a rejection guarded by %s truthiness',
    (credential: string) => {
      const source: string = [
        `if (${credential} && supplied !== ${credential}) {`,
        'return Response.json({}, { status: 401 })',
        '}',
      ].join(' ')
      expect(rulesOf(source)).toEqual(['no-fail-open-secret-guard'])
    },
  )

  // strict-boolean-expressions refuses bare truthiness on a `string | undefined`, so these are the
  // spellings a project actually writes; each skips the rejection exactly when the credential is unset.
  it.each([
    'secret !== undefined',
    'secret != undefined',
    'secret !== null',
    'secret != null',
    'undefined !== secret',
    'null != secret',
    "typeof secret === 'string'",
    'typeof secret == "string"',
    "typeof secret !== 'undefined'",
    "'string' === typeof secret",
    'Boolean(secret)',
    '!!secret',
    '! !secret',
    'secret.length > 0',
    'secret.length !== 0',
    'secret.length >= 1',
    'secret?.length > 0',
    '0 < secret.length',
    '(secret !== undefined)',
    "( /* configured */ typeof secret === 'string')",
    'environment.CRON_SECRET !== undefined',
    'environment?.CRON_SECRET != null',
  ])('reports a rejection guarded by the presence test %s', (presence: string) => {
    expect(rulesOf(`if (${presence} && supplied !== secret) { return unauthorized() }`)).toEqual([
      'no-fail-open-secret-guard',
    ])
  })

  it('reports a presence test that is not the first conjunct', () => {
    expect(rulesOf('if (enabled && secret !== undefined && supplied !== secret) { return unauthorized() }')).toEqual([
      'no-fail-open-secret-guard',
    ])
  })

  it('names the credential a presence comparison tests', () => {
    const findings: readonly SourceViolation[] = findFailOpenSecretGuards(
      'if (environment?.CRON_SECRET !== undefined && supplied !== environment.CRON_SECRET) { throw unauthorized() }',
    )
    expect(findings[0]?.reason).toContain('environment.CRON_SECRET')
  })

  it('reports a single-statement rejection as well as a block', () => {
    expect(rulesOf('if (secret && supplied !== secret) return unauthorized()')).toEqual(['no-fail-open-secret-guard'])
  })

  it('stops a single statement at its newline', () => {
    const source: string = ['if (secret && supplied !== secret) return unauthorized()', 'continueWork()'].join('\n')
    expect(rulesOf(source)).toEqual(['no-fail-open-secret-guard'])
  })

  it('reports a throwing rejection', () => {
    expect(rulesOf("if (authToken && supplied !== authToken) throw new Error('forbidden')")).toEqual([
      'no-fail-open-secret-guard',
    ])
  })

  it('reports the line on which the guard begins', () => {
    const findings: readonly SourceViolation[] = findFailOpenSecretGuards(
      ['const value = 1', 'if (secret && supplied !== secret) {', '  return unauthorized()', '}'].join('\n'),
    )
    expect(findings[0]?.line).toBe(2)
  })
})

describe('fail-closed and unrelated conditions', () => {
  it.each(['\n', '\r', '\u{2028}', '\u{2029}'])(
    'retains automatic semicolon insertion inside a comment: %j',
    (newline: string) => {
      expect(rulesOf(`if (secret && supplied !== secret) { return /*${newline}*/ true } return true`)).toEqual([
        'no-fail-open-secret-guard',
      ])
    },
  )

  it.each([
    'if (secret && supplied === secret) { return true } return false',
    'if (secret && supplied === secret) return true\nreturn false',
    'if (secret && supplied === secret) return true; return false',
    'if (secret && supplied === secret) { return /* accepted */ true; } return false',
  ])('accepts an explicit successful secret comparison: %s', (source: string) => {
    expect(rulesOf(source)).toEqual([])
  })

  it.each([
    'if (secret && supplied !== secret) { return false }',
    'if (secret && supplied !== secret) { return trueValue() }',
    'if (secret && supplied !== secret) { return true && rejects() }',
    'if (secret && supplied !== secret) { return\ntrue }',
    'if (secret && supplied !== secret) { return true\n&& rejects() }',
    'if (secret && supplied !== secret) return true\n&& rejects()\nreturn true',
    'if (secret && supplied !== secret) return true\n? false : true\nreturn true',
    'if (secret && supplied !== secret) return true &&\nrejects()\nreturn true',
    'if (secret && supplied !== secret) return true\nin permissions\nreturn true',
    'if (secret && supplied !== secret) return\nfalse\nreturn true',
    'function reject(secret, supplied) { if (secret && supplied !== secret) throw unauthorized() }',
    'if (secret && supplied !== secret) if (enabled) return true; else return false; return true',
    'if (secret && supplied !== secret) if (enabled) return true; else throw new Error(); return true',
    'if (secret && supplied !== secret) { if (enabled) return true; return false }',
    'if (secret && supplied !== secret) { if (enabled) return true; throw new Error() }',
  ])('retains a guarded rejection beside successful returns: %s', (source: string) => {
    expect(rulesOf(source)).toEqual(['no-fail-open-secret-guard'])
  })

  it('accepts a missing-secret rejection followed by a comparison', () => {
    const source: string = [
      'if (!secret) { return configurationError() }',
      'if (supplied !== secret) { return unauthorized() }',
    ].join('\n')
    expect(rulesOf(source)).toEqual([])
  })

  it.each([
    'if (secret === undefined && enabled) { return configurationError() }',
    'if (secret == null && enabled) { return configurationError() }',
    "if (typeof secret === 'undefined' && enabled) { return configurationError() }",
    "if (typeof secret !== 'string' && enabled) { return configurationError() }",
    'if (secret.length === 0 && enabled) { return configurationError() }',
    'if (!secret && enabled) { return configurationError() }',
  ])('accepts an explicit absence comparison: %s', (source: string) => {
    expect(rulesOf(source)).toEqual([])
  })

  it('accepts a presence comparison that stands alone, without a conjoined rejection', () => {
    expect(rulesOf('if (secret !== undefined) { return unauthorized() }')).toEqual([])
  })

  it('accepts a presence-tested credential followed by a successful comparison', () => {
    expect(rulesOf('if (secret !== undefined && supplied === secret) { return true } return false')).toEqual([])
  })

  it('does not mistake a compared length for a presence test of a credential', () => {
    expect(rulesOf('if (tokens.length > 0 && invalid) { return failure() }')).toEqual([])
  })

  it('does not mistake a token count for a credential', () => {
    expect(rulesOf('if (tokenCount && invalid) { return failure() }')).toEqual([])
  })

  it('does not report a conditional that performs work instead of rejecting', () => {
    expect(rulesOf('if (secret && enabled) { scheduleWork() }')).toEqual([])
  })

  it('does not report an unfinished condition another syntax gate rejects', () => {
    expect(rulesOf('if (secret && invalid')).toEqual([])
  })

  it('does not report a condition with no statement', () => {
    expect(rulesOf('if (secret && invalid)')).toEqual([])
  })

  it('does not report an unfinished block whose boundary is unknowable', () => {
    expect(rulesOf('if (secret && invalid) { return')).toEqual([])
  })

  it('does not report ordinary boolean conditions', () => {
    expect(rulesOf('if (enabled && invalid) { return failure() }')).toEqual([])
  })

  it('ignores the pattern inside a comment', () => {
    expect(rulesOf('// if (secret && invalid) return unauthorized()')).toEqual([])
  })

  it('ignores the pattern inside a string literal', () => {
    expect(rulesOf("const example = 'if (secret && invalid) return unauthorized()'")).toEqual([])
  })
})

describe('no-absent-secret-acceptance', () => {
  // The shape a real project shipped: absence tested two ways, and the answer to both is admission.
  it('reports an absence tested by comparison and by length that admits the caller', () => {
    const source: string = [
      'if (expectedSecret === undefined || expectedSecret.length === 0) {',
      'return true',
      '}',
    ].join('\n')
    expect(acceptancesOf(source)).toEqual(['no-absent-secret-acceptance'])
  })

  it.each(['secret', 'cronSecret', 'authToken', 'apiKey', 'environment.CRON_SECRET'])(
    'reports an acceptance guarded by the absence of %s',
    (credential: string) => {
      expect(acceptancesOf(`if (!${credential}) { return true }`)).toEqual(['no-absent-secret-acceptance'])
    },
  )

  it('reports a loose comparison against null', () => {
    expect(acceptancesOf('if (secret == null) { return true }')).toEqual(['no-absent-secret-acceptance'])
  })

  it('reports an optionally chained credential', () => {
    expect(acceptancesOf('if (!config?.apiKey) { return true }')).toEqual(['no-absent-secret-acceptance'])
  })

  it('reports a single-statement acceptance as well as a block', () => {
    expect(acceptancesOf('if (!secret) return true')).toEqual(['no-absent-secret-acceptance'])
  })

  it('reports the line on which the guard begins', () => {
    const findings: readonly SourceViolation[] = findAbsentSecretAcceptances(
      ['const value = 1', 'if (!secret) {', '  return true', '}'].join('\n'),
    )
    expect(findings[0]?.line).toBe(2)
  })

  it('names the credential in the finding, so the repair is unambiguous', () => {
    const findings: readonly SourceViolation[] = findAbsentSecretAcceptances('if (!cronSecret) { return true }')
    expect(findings[0]?.reason).toContain('cronSecret')
  })
})

describe('what no-absent-secret-acceptance leaves alone', () => {
  // The fail-closed repair, which must stay clean: the rule reads the returned VALUE, so a rejection
  // written the same way is not a finding. If this moves with the reporting cases, the rule is wrong.
  it('accepts an absence that refuses the caller', () => {
    expect(acceptancesOf('if (!secret) { return configurationError() }')).toEqual([])
  })

  it('accepts an absence that throws', () => {
    expect(acceptancesOf("if (!secret) { throw new Error('unconfigured') }")).toEqual([])
  })

  it('accepts the whole repaired guard, absence refused and then compared', () => {
    const source: string = [
      'if (expectedSecret === undefined || expectedSecret.length === 0) {',
      'return configurationError()',
      '}',
      'return providedSecret === expectedSecret',
    ].join('\n')
    expect(acceptancesOf(source)).toEqual([])
  })

  // A conjunction narrows the branch to a case the project chose, and it is the shape the sibling
  // rule's own tests pin as fail-closed. Refusing it structurally is what keeps the two disjoint.
  it('accepts a conjunction, which is not the pure-absence shape', () => {
    expect(acceptancesOf('if (secret === undefined && enabled) { return true }')).toEqual([])
  })

  it('does not report a disjunct that tests something other than absence', () => {
    expect(acceptancesOf('if (!secret || isDevelopment) { return true }')).toEqual([])
  })

  it('does not mistake a token count for a credential', () => {
    expect(acceptancesOf('if (!tokenCount) { return true }')).toEqual([])
  })

  it('does not report an absence that names no credential', () => {
    expect(acceptancesOf('if (!enabled) { return true }')).toEqual([])
  })

  it('does not report an acceptance of something that is not an absence test', () => {
    expect(acceptancesOf('if (secret) { return true }')).toEqual([])
  })

  it('does not report an unfinished condition another syntax gate rejects', () => {
    expect(acceptancesOf('if (!secret')).toEqual([])
  })

  it('does not report a condition with no statement', () => {
    expect(acceptancesOf('if (!secret)')).toEqual([])
  })

  it('ignores the pattern inside a comment', () => {
    expect(acceptancesOf('// if (!secret) { return true }')).toEqual([])
  })

  it('ignores the pattern inside a string literal', () => {
    expect(acceptancesOf("const example = 'if (!secret) { return true }'")).toEqual([])
  })
})

// The shipped TypeScript configuration sets `noPropertyAccessFromIndexSignature`, so a compliant project reads
// its environment as `process.env['CRON_SECRET']`. Every shape of both rules is judged in each quoting the
// language allows for that key.
describe('a credential read by a bracketed key', () => {
  const Keys: readonly string[] = [
    "process.env['CRON_SECRET']",
    'process.env["CRON_SECRET"]',
    'process.env[`CRON_SECRET`]',
  ]

  const PresenceShapes: readonly ((name: string) => string)[] = [
    (name: string): string => name,
    (name: string): string => `!!${name}`,
    (name: string): string => `Boolean(${name})`,
    (name: string): string => `${name} !== undefined`,
    (name: string): string => `${name} != null`,
    (name: string): string => `undefined !== ${name}`,
    (name: string): string => `typeof ${name} === 'string'`,
    (name: string): string => `${name}.length > 0`,
    (name: string): string => `${name}?.length > 0`,
    (name: string): string => `0 < ${name}.length`,
    (name: string): string => `(${name} !== undefined)`,
  ]

  const AbsenceShapes: readonly ((name: string) => string)[] = [
    (name: string): string => `!${name}`,
    (name: string): string => `${name} === undefined`,
    (name: string): string => `${name} == null`,
    (name: string): string => `${name}.length === 0`,
    (name: string): string => `${name} === undefined || ${name}.length === 0`,
  ]

  const cases = (shapes: readonly ((name: string) => string)[]): readonly string[] =>
    Keys.flatMap((key: string): readonly string[] =>
      shapes.map((shape: (name: string) => string): string => shape(key)),
    )

  it.each(cases(PresenceShapes))('reports a rejection guarded by the presence test %s', (presence: string) => {
    expect(rulesOf(`if (${presence} && supplied !== secret) { return unauthorized() }`)).toEqual([
      'no-fail-open-secret-guard',
    ])
  })

  it.each(cases(AbsenceShapes))('reports an acceptance guarded by the absence test %s', (absence: string) => {
    expect(acceptancesOf(`if (${absence}) { return true }`)).toEqual(['no-absent-secret-acceptance'])
  })

  it('names the credential as the source spells it', () => {
    const findings: readonly SourceViolation[] = findFailOpenSecretGuards(
      "if (process.env?.['CRON_SECRET'] !== undefined && supplied !== secret) { return unauthorized() }",
    )
    expect(findings[0]?.reason).toContain("process.env['CRON_SECRET']")
  })

  it('leaves a bracketed key that names no credential alone', () => {
    expect(rulesOf("if (process.env['CRON_SCHEDULE'] && supplied !== secret) { return unauthorized() }")).toEqual([])
    expect(acceptancesOf("if (!process.env['TOKEN_COUNT']) { return true }")).toEqual([])
  })

  it('leaves a key computed from an expression alone, since its name is not in the text', () => {
    expect(rulesOf('if (process.env[name] && supplied !== secret) { return unauthorized() }')).toEqual([])
    expect(acceptancesOf("if (!'secret') { return true }")).toEqual([])
  })
})
