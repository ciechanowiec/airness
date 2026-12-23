import { describe, expect, it } from 'vitest'
import type { FieldFacts } from '@/browser/layout/layout-facts'
import { findUndeclaredFields } from '@/browser/layout/layout-fields'
import type { LayoutNode, LayoutSnapshot } from '@/browser/layout/layout-snapshot'
import type { CandidateFinding } from '@/browser/scan/browser-exemptions'
import { restingCandidates } from '@/browser/scan/browser-rules'
import { BODY, nodeOf, rect, snapshotOf } from '../../helpers/layout-fixture.js'

const page = (field: Partial<FieldFacts> | undefined, fields: Partial<LayoutNode> = {}): LayoutSnapshot =>
  snapshotOf([
    BODY,
    nodeOf({
      index: 1,
      parent: 0,
      label: 'input#field',
      tag: 'input',
      rects: [rect(10, 10, 300, 50)],
      field: field === undefined ? undefined : { type: 'text', name: '', id: '', autocomplete: '', ...field },
      ...fields,
    }),
  ])

const shown = (snapshot: LayoutSnapshot): readonly string[] =>
  findUndeclaredFields(snapshot).map((candidate: CandidateFinding): string => candidate.message)

const EMAIL: string =
  'a field no browser can fill collects an email address; state autocomplete="email", ' +
  'or "off" where it is not the reader\'s own: input#field'
const PHONE: string =
  'a field no browser can fill collects a phone number; state autocomplete="tel", ' +
  'or "off" where it is not the reader\'s own: input#field'
const PASSWORD: string =
  'a field no browser can fill collects a password; state autocomplete="current-password" ' +
  'or "new-password": input#field'

describe('a field that does not say what it collects', () => {
  it('is reported by its type', () => {
    expect(shown(page({ type: 'email' }))).toEqual([EMAIL])
    expect(shown(page({ type: 'tel' }))).toEqual([PHONE])
    expect(shown(page({ type: 'password' }))).toEqual([PASSWORD])
  })

  it.each(['email', 'e-mail', 'contactEmail', 'billing_email', 'emailAddress', 'user[email]', 'user.email'])(
    'is reported as an email address when a plain text field is named %s',
    (name: string) => {
      expect(shown(page({ name }))).toEqual([EMAIL])
      expect(shown(page({ id: name }))).toEqual([EMAIL])
    },
  )

  it.each(['phone', 'telephone', 'mobile', 'tel', 'phoneNumber', 'home_phone', 'contact[mobile-number]'])(
    'is reported as a phone number when a plain text field is named %s',
    (name: string) => {
      expect(shown(page({ name }))).toEqual([PHONE])
    },
  )

  it('is reported when it only turns filling on, which names no data', () => {
    expect(shown(page({ type: 'email', autocomplete: 'on' }))).toEqual([EMAIL])
    expect(shown(page({ type: 'password', autocomplete: 'on' }))).toEqual([PASSWORD])
  })

  it('is a candidate of the resting scan', () => {
    expect(
      restingCandidates(page({ type: 'email' })).map((candidate: CandidateFinding): string => candidate.rule),
    ).toEqual(['autofill-missing'])
  })
})

describe('a field that says what it collects, or asks for nothing', () => {
  it.each([
    ['an email field', { type: 'email', autocomplete: 'email' }],
    ['an email field that names the account', { type: 'email', autocomplete: 'section-login username' }],
    ['an email field for somebody else', { type: 'email', autocomplete: 'off' }],
    ['a phone field', { type: 'tel', autocomplete: 'tel-national' }],
    ['a sign-in password', { type: 'password', autocomplete: 'current-password webauthn' }],
    ['a chosen password', { type: 'password', autocomplete: 'new-password' }],
    ['a code typed as a password', { type: 'password', autocomplete: 'one-time-code' }],
    ['a password field that turns filling off, which paste-blocked reports', { type: 'password', autocomplete: 'off' }],
    ['a search box', { type: 'search', name: 'email' }],
    ['a field about something else', { name: 'emailSubject' }],
    ['a field whose name only contains the word', { name: 'hotel' }],
    ['a checkbox about email', { type: 'checkbox', name: 'email' }],
  ])('passes for %s', (_case: string, field: Partial<FieldFacts>) => {
    expect(shown(page(field))).toEqual([])
  })

  it('passes for an element that is no field, and for a field that is not rendered', () => {
    expect(shown(page(undefined))).toEqual([])
    expect(shown(page({ type: 'email' }, { rects: [] }))).toEqual([])
    expect(shown(page({ type: 'email' }, { visibility: 'hidden' }))).toEqual([])
  })
})
