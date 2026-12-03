// The access-control half of the Payload rules: who a collection or a global lets in, and what it
// leaves to the framework's defaults.
//
// These rules are separated from the Local API rules in `payload-policy.ts` because they share a
// question the others do not ask - "which object literal IS this config" - and because together the two
// halves passed the file size cap. Every one of them is a security decision that Payload will silently
// make on the project's behalf if the project does not make it first.

import {
  balancedArguments,
  type Folded,
  NOT_FOUND,
  type ScanStep,
  scanDelimited,
  topLevelKeys,
  topLevelSlice,
} from '@airness/node/source-text'
import { escapeForRegex } from '@airness/node/text-escapes'
import { type FoundPayloadConfig, type PayloadConfigKind, payloadConfigsIn } from './payload-configs.js'
import { READ_VERSIONS_OPERATION, UNLOCK_OPERATION } from './payload-defaults.js'
import {
  configBody,
  DRAFTS_ENABLED,
  depthOneBlockKeys,
  depthOneValue,
  type PayloadViolation,
} from './payload-source.js'

const eachConfig = (
  source: string,
  judge: (kind: PayloadConfigKind, found: FoundPayloadConfig) => readonly PayloadViolation[],
): readonly PayloadViolation[] =>
  payloadConfigsIn(source).flatMap((found: FoundPayloadConfig): readonly PayloadViolation[] => judge(found.kind, found))

const DEPTH_ONE_SPREAD: RegExp = /\.\.\.\s*([a-z_$][\w$]*)/giu

const spreadNamesOf = (found: FoundPayloadConfig): readonly string[] =>
  [...topLevelSlice(found.body).matchAll(DEPTH_ONE_SPREAD)].map((match: RegExpExecArray): string => match[1] ?? '')

// A literal that spreads another config and writes no `access` of its own carries that config's access
// unchanged - a plugin that only replaces `fields` is the usual case. When the spread value is declared in
// this file as the same kind of config, its own literal is where the access was decided and judged, so the
// copy is not reported again. A spread of anything else stays unreadable and is judged as missing access.
const carriesCopiedAccess = (source: string, kind: PayloadConfigKind, found: FoundPayloadConfig): boolean => {
  const names: readonly string[] = spreadNamesOf(found)
  return (
    depthOneValue(found.body, 'access') === undefined &&
    names.some((name: string): boolean =>
      new RegExp(String.raw`\b${escapeForRegex(name)}\s*:\s*${kind.label}\b`, 'u').test(source),
    )
  )
}

// Payload fills the missing operations in during sanitisation, so a partial access block is invisible
// the moment the app boots - and its default admits every signed-in user to every operation. Checking
// that the word `access` appears somewhere in the file, which is what this rule used to do, accepted a
// block that declared one operation out of four.
export const findUndeclaredAccess = (source: string): readonly PayloadViolation[] =>
  eachConfig(source, (kind: PayloadConfigKind, found: FoundPayloadConfig): readonly PayloadViolation[] => {
    if (carriesCopiedAccess(source, kind, found)) {
      return []
    }
    const declared: readonly string[] = depthOneBlockKeys(found.body, 'access')
    const missing: readonly string[] = kind.operations.filter(
      (operation: string): boolean => !declared.includes(operation),
    )
    return missing.length === 0
      ? []
      : [
          {
            line: found.line,
            rule: 'require-complete-access',
            reason:
              `a ${kind.label} must declare access for ${kind.operations.join(', ')}; ` +
              `${missing.join(', ')} ${missing.length === 1 ? 'is' : 'are'} left to Payload's ` +
              'default, which admits every signed-in user',
          },
        ]
  })

// Where a block's own braces close, so a search inside it cannot run past them into the next key.
const blockEnd = (access: string, open: number): number => {
  const body: string | undefined = configBody(access.slice(open), 0, false)
  return body === undefined ? access.length : open + body.length
}

// Native login is banned: an application signs its users in through an identity provider and keeps the session
// it then issues with a strategy of its own. `disableLocalStrategy` is the switch, and only the literal `true`
// turns the password route off whole. The object form keeps the password and hash fields on the collection, and
// an identifier or an absent key cannot be read as off, so each of them is reported. `auth: false` is no auth
// collection at all.
const LOCAL_STRATEGY_SWITCH: string = 'disableLocalStrategy'

const COLLECTION: string = 'CollectionConfig'

const DISABLED: RegExp = /^\s*true\s*(?=[,}]|$)/u

const OBJECT_FORM: RegExp = /^\s*\{/u

// The auth block alone, cut where its own braces close, so a key of a later block never answers for it; a value
// that is not an inline object, `auth: true` or an imported constant, has no switch this file can read.
const authBlockOf = (value: string): string | undefined => {
  const open: number = value.indexOf('{')
  return OBJECT_FORM.test(value) ? value.slice(open, blockEnd(value, open)) : undefined
}

const localStrategyDetail = (block: string | undefined, switchValue: string | undefined): string => {
  if (block === undefined) {
    return 'the auth value is not an inline object, so no disabled local strategy can be read from this file'
  }
  if (switchValue === undefined) {
    return `${LOCAL_STRATEGY_SWITCH} is not set, so Payload signs users in with an email and a password`
  }
  return OBJECT_FORM.test(switchValue)
    ? `the object form of ${LOCAL_STRATEGY_SWITCH} keeps the password and hash fields`
    : `${LOCAL_STRATEGY_SWITCH} is not the literal true`
}

const localStrategyIn = (found: FoundPayloadConfig): readonly PayloadViolation[] => {
  const value: string | undefined = depthOneValue(found.body, 'auth')
  if (value === undefined || /^\s*false\b/u.test(value)) {
    return []
  }
  const block: string | undefined = authBlockOf(value)
  const switchValue: string | undefined = block === undefined ? undefined : depthOneValue(block, LOCAL_STRATEGY_SWITCH)
  if (switchValue !== undefined && DISABLED.test(switchValue)) {
    return []
  }
  return [
    {
      line: found.line,
      rule: 'forbid-local-strategy',
      reason:
        `native login is banned: an auth collection must set ${LOCAL_STRATEGY_SWITCH}: true and sign users ` +
        `in through an identity provider with a strategy in auth.strategies; ${localStrategyDetail(block, switchValue)}`,
    },
  ]
}

/** Report an auth collection that keeps Payload's native email and password login. */
export const findLocalStrategy = (source: string): readonly PayloadViolation[] =>
  eachConfig(source, (kind: PayloadConfigKind, found: FoundPayloadConfig): readonly PayloadViolation[] =>
    kind.label === COLLECTION ? localStrategyIn(found) : [],
  )

// `unlock` is one of the operations Payload fills the access block with during sanitisation, and its default
// admits every signed-in user. With native login banned no lockout exists to clear, and the operation refuses
// itself, but Payload still reports it through `/api/access` for every auth collection; deciding it keeps that
// answer the project's own instead of a default. Advisory GHSA-jg8r-5jh2-v2xj is this default, reported against
// Payload itself.
const unlockableAuthIn = (found: FoundPayloadConfig): readonly PayloadViolation[] => {
  if (depthOneValue(found.body, 'auth') === undefined) {
    return []
  }
  const declared: readonly string[] = depthOneBlockKeys(found.body, 'access')
  return declared.includes(UNLOCK_OPERATION)
    ? []
    : [
        {
          line: found.line,
          rule: 'require-unlock-access',
          reason:
            `an auth collection must declare access for ${UNLOCK_OPERATION}; Payload fills it with ` +
            'a default that admits every signed-in user, and reports it through /api/access',
        },
      ]
}

/** Report an auth collection that leaves the unlock operation to Payload's default. */
export const findUnlockableAuth = (source: string): readonly PayloadViolation[] =>
  eachConfig(source, (kind: PayloadConfigKind, found: FoundPayloadConfig): readonly PayloadViolation[] =>
    kind.label === COLLECTION ? unlockableAuthIn(found) : [],
  )

// A draft is unpublished content. With versions.drafts enabled, `?draft=true` serves it to whoever the
// read rule admits - so a read that is unconditionally true publishes every draft to anyone.
//
// The inline always-true read.
//
// The return type is optional in the pattern and effectively mandatory in a governed project, which is
// the whole reason it appears here. `explicit-function-return-type` makes a conforming project write
// `read: (): boolean => true`, and a pattern demanding `()` immediately before `=>` matched none of
// those - so this rule reported nothing on the only spelling the harness permits. `[^=]*` cannot run
// past the arrow it precedes, which keeps the optional part from swallowing the match.
const ALWAYS_TRUE_READ: RegExp = /read\s*:\s*\(\s*\)\s*(?::[^=]*)?=>\s*true/

// The read is looked for inside the access block alone. `depthOneValue` returns everything from the
// key's colon to the end of the enclosing literal, so testing it whole meant a FIELD-level
// `read: () => true` - which grants nothing beyond that one field - was reported as though the
// collection itself were open to anyone.
//
// Only the inline form is decidable here, and the lint pass forbids that form in a config file, so a
// conforming project writes `read: anyone` and this rule stays silent on it. This rule therefore
// reaches only a config declared outside the linted directories.
//
// What covers the conforming case is `findUnconstrainedDraftReads` in payload-defaults.ts, which asks
// the built configuration's own read rule what it answers a stranger and reads the constraint it hands
// back. The anonymous sweep does NOT cover it: the sweep separates a grant carrying a query constraint
// from one that does not, and never opens the constraint, so a read filtered by audience and not by
// status passed it. That gap was open for as long as this comment claimed the sweep closed it.
const isDraftExposed = (body: string): boolean => {
  const versions: string | undefined = depthOneValue(body, 'versions')
  if (versions === undefined || !DRAFTS_ENABLED.test(versions)) {
    return false
  }
  const access: string | undefined = depthOneValue(body, 'access')
  if (access === undefined) {
    return false
  }
  const open: number = access.indexOf('{')
  return open !== NOT_FOUND && ALWAYS_TRUE_READ.test(access.slice(0, blockEnd(access, open)))
}

/** Report a config whose drafts are readable by an unauthenticated client. */
export const findAnonymousDraftReads = (source: string): readonly PayloadViolation[] =>
  eachConfig(source, (kind: PayloadConfigKind, found: FoundPayloadConfig): readonly PayloadViolation[] =>
    isDraftExposed(found.body)
      ? [
          {
            line: found.line,
            rule: 'no-anonymous-draft-reads',
            reason:
              `a ${kind.label} with drafts enabled must not grant an unconditionally true read; ` +
              'an unauthenticated client would fetch unpublished drafts through ?draft=true',
          },
        ]
      : [],
  )

// The read rule, bypassed by asking a different question. A version carries the whole document, and
// `readVersions` is the one access operation Payload never fills in - for a collection or a global - so
// an undeclared rule is not absent but open: `executeAccess` falls through to "any signed-in user" when
// it is handed nothing. A read narrowed to an audience by a `Where` filter therefore still hands every
// stored version of every document to anyone signed in. This is asked wherever versions are kept rather
// than only where drafts are, because the versions route exists either way.
const VERSIONS_DISABLED: RegExp = /^\s*false\s*(?=[,}])/

const carriesVersions = (body: string): boolean => {
  const versions: string | undefined = depthOneValue(body, 'versions')
  return versions !== undefined && !VERSIONS_DISABLED.test(versions)
}

/** Report a config that keeps versions and leaves who may read them to Payload's fall-through. */
export const findUndeclaredVersionReads = (source: string): readonly PayloadViolation[] =>
  eachConfig(source, (kind: PayloadConfigKind, found: FoundPayloadConfig): readonly PayloadViolation[] =>
    carriesVersions(found.body) && !depthOneBlockKeys(found.body, 'access').includes(READ_VERSIONS_OPERATION)
      ? [
          {
            line: found.line,
            rule: 'require-version-read-access',
            reason:
              `a ${kind.label} that keeps versions must declare access for ` +
              `${READ_VERSIONS_OPERATION}; Payload leaves it undeclared and then admits every ` +
              'signed-in user, so a scoped read is bypassed by asking for a version of a document ' +
              'instead of the document',
          },
        ]
      : [],
  )

// `mimeTypes` defaults to undefined, so an upload collection takes whatever a client sends until the
// project says otherwise. Served from the application's own origin, an uploaded SVG is script that runs
// as the site, which is why the restriction is required rather than advised. No size cap is asked for
// here: Payload takes that at the config root rather than on the collection.
const UPLOAD_RESTRICTION: string = 'mimeTypes'

const unrestrictedUploadIn = (found: FoundPayloadConfig): readonly PayloadViolation[] => {
  const value: string | undefined = depthOneValue(found.body, 'upload')
  if (value === undefined) {
    return []
  }
  const declared: readonly string[] = value.trimStart().startsWith('{') ? topLevelKeys(value, 0) : []
  return declared.includes(UPLOAD_RESTRICTION)
    ? []
    : [
        {
          line: found.line,
          rule: 'require-upload-restrictions',
          reason:
            `an upload collection must declare ${UPLOAD_RESTRICTION}; left undeclared it accepts ` +
            'any file, and an SVG served from this origin is script that runs as the site',
        },
      ]
}

/** Report an upload collection that accepts whatever file type Payload's defaults allow. */
export const findUnrestrictedUploads = (source: string): readonly PayloadViolation[] =>
  eachConfig(source, (kind: PayloadConfigKind, found: FoundPayloadConfig): readonly PayloadViolation[] =>
    kind.label === COLLECTION ? unrestrictedUploadIn(found) : [],
  )

// An upload collection that admits SVG and has not decided how the file is served.
//
// Payload adds `Content-Security-Policy: script-src 'none'` to an SVG file response, and refuses an SVG
// whose text carries a script - but only on the branch where content detection found nothing and fell
// back to the extension. An SVG that opens with an XML declaration is detected as XML, retyped as SVG,
// and skips that check entirely. So a collection that admits SVG must decide the headers itself, through
// `modifyResponseHeaders`, or through a `handlers` entry, which answers before the headers hook runs and
// is therefore the same decision. Admission is read the way Payload reads it in `validateMimeType`: an
// entry loses its first `*` and must be a prefix of the file's type, and an empty list admits everything.
//
// A list this reader cannot see - an imported constant, a spread, a call, a template with a
// substitution - is treated as admitting SVG, because a rule whose silence means "safe" cannot be silent
// where it cannot read. The repair is cheap either way: write the list inline, or declare the headers,
// which cost an image nothing.
const SVG_MIME_TYPE: string = 'image/svg+xml'
const RESPONSE_HEADER_KEYS: readonly string[] = ['modifyResponseHeaders', 'handlers']
const ARRAY_OPEN: string = '['
const EMPTY_LIST: string = '[]'
// A quoted string with nothing that could be a substitution inside it; a MIME type carries no quote.
const STRING_LITERAL: RegExp = /^(['"`])([^'"`$]*)\1$/
// The group of STRING_LITERAL that holds the text between the quotes.
const LITERAL_TEXT: number = 2

type SvgAdmission =
  | { readonly verdict: 'admitted'; readonly entry: string }
  | { readonly verdict: 'excluded' }
  | { readonly verdict: 'unreadable' }

// The upload block alone, cut where its own braces close. `depthOneValue` runs to the end of the
// collection literal, so a depth-one key looked for in that slice would also be found in the NEXT
// block: `admin: { mimeTypes: ... }` would answer for `upload`.
const uploadBlockOf = (found: FoundPayloadConfig): string | undefined => {
  const value: string | undefined = depthOneValue(found.body, 'upload')
  if (value === undefined) {
    return undefined
  }
  const open: number = value.indexOf('{')
  return value.trimStart().startsWith('{') ? value.slice(open, blockEnd(value, open)) : undefined
}

const coversSvg = (entry: string): boolean => SVG_MIME_TYPE.startsWith(entry.replace('*', ''))

// The depth-zero elements of an array's inner text. `topLevelSlice` cannot serve here: the scanner
// jumps a string literal whole, so that slice drops exactly the characters this rule reads.
const arrayElements = (inner: string): readonly string[] => {
  const commas: readonly number[] = scanDelimited<readonly number[]>(
    inner,
    0,
    (found: readonly number[], step: ScanStep): Folded<readonly number[]> => ({
      state: step.character === ',' && step.depth === 0 ? [...found, step.index] : found,
      stop: false,
    }),
    [],
  )
  const bounds: readonly number[] = [-1, ...commas, inner.length]
  return bounds
    .slice(0, -1)
    .map((start: number, position: number): string =>
      inner.slice(start + 1, bounds[position + 1] ?? inner.length).trim(),
    )
    .filter((element: string): boolean => element.length > 0)
}

const literalOf = (element: string): string | undefined => STRING_LITERAL.exec(element)?.[LITERAL_TEXT]

// A provable admission outranks an unreadable neighbour, so `[...IMAGE_TYPES, 'image/svg+xml']` is
// reported for the entry that can be named rather than for the spread that cannot.
const svgAdmissionOf = (raw: string): SvgAdmission => {
  if (!raw.trimStart().startsWith(ARRAY_OPEN)) {
    return { verdict: 'unreadable' }
  }
  const inner: string | undefined = balancedArguments(raw, raw.indexOf(ARRAY_OPEN))
  if (inner === undefined) {
    return { verdict: 'unreadable' }
  }
  const elements: readonly string[] = arrayElements(inner)
  if (elements.length === 0) {
    return { verdict: 'admitted', entry: EMPTY_LIST }
  }
  const literals: readonly (string | undefined)[] = elements.map((element: string): string | undefined =>
    literalOf(element),
  )
  const admitting: string | undefined = literals.find(
    (literal: string | undefined): boolean => literal !== undefined && coversSvg(literal),
  )
  if (admitting !== undefined) {
    return { verdict: 'admitted', entry: admitting }
  }
  return {
    verdict: literals.every((literal: string | undefined): boolean => literal !== undefined)
      ? 'excluded'
      : 'unreadable',
  }
}

const SVG_REPAIR: string =
  'set Content-Disposition: attachment and Content-Security-Policy: sandbox in modifyResponseHeaders'
const SVG_HAZARD: string = 'an SVG served from this origin is script that runs as the site'

const svgReason = (admission: Exclude<SvgAdmission, { readonly verdict: 'excluded' }>): string => {
  const preamble: string = `an upload collection admitting SVG must declare ${RESPONSE_HEADER_KEYS.join(' or ')}; `
  if (admission.verdict === 'unreadable') {
    return (
      `${preamble}mimeTypes here is not an inline list of string literals, so whether it admits ` +
      `${SVG_MIME_TYPE} cannot be read from this file, and ${SVG_HAZARD}; write the list inline, or ${SVG_REPAIR}`
    )
  }
  const admits: string =
    admission.entry === EMPTY_LIST
      ? `the empty mimeTypes list admits every type, ${SVG_MIME_TYPE} included`
      : `the mimeTypes entry '${admission.entry}' admits ${SVG_MIME_TYPE}`
  return (
    `${preamble}${admits}, ${SVG_HAZARD}, and Payload's own scripted-SVG check skips a file that ` +
    `opens with an XML declaration; ${SVG_REPAIR}, or drop the entry`
  )
}

const undecidedSvgHeadersIn = (found: FoundPayloadConfig): readonly PayloadViolation[] => {
  const block: string | undefined = uploadBlockOf(found)
  if (block === undefined) {
    return []
  }
  const keys: readonly string[] = topLevelKeys(block, 0)
  // An absent list is the restriction rule's finding, so one collection never carries both.
  if (!keys.includes(UPLOAD_RESTRICTION) || RESPONSE_HEADER_KEYS.some((key: string): boolean => keys.includes(key))) {
    return []
  }
  const admission: SvgAdmission = svgAdmissionOf(depthOneValue(block, UPLOAD_RESTRICTION) ?? '')
  return admission.verdict === 'excluded'
    ? []
    : [{ line: found.line, rule: 'require-svg-response-headers', reason: svgReason(admission) }]
}

/** Report an upload collection that admits SVG, or may, without deciding the headers it is served with. */
export const findUndecidedSvgHeaders = (source: string): readonly PayloadViolation[] =>
  eachConfig(source, (kind: PayloadConfigKind, found: FoundPayloadConfig): readonly PayloadViolation[] =>
    kind.label === COLLECTION ? undecidedSvgHeadersIn(found) : [],
  )
