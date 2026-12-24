import { describe, expect, it } from 'vitest'
import { isStale, isUnasked, languageOf, redirectWithin } from '@/browser/sweep/interaction/change-policy'

describe('languageOf', () => {
  it.each([
    ['<!doctype html><html lang="de"><head>', 'de'],
    ['<html class="dark" lang=\'pt-BR\'>', 'pt-BR'],
    ['<HTML LANG=ca>', 'ca'],
    ['<html data-lang="de">', ''],
    ['<p lang="de">', ''],
  ])('reads %s', (html: string, language: string) => {
    expect(languageOf(html)).toBe(language)
  })
})

describe('redirectWithin', () => {
  const asked: string = 'http://127.0.0.1:3000/language?to=de'

  it.each([
    [302, '/de', 'http://127.0.0.1:3000/de'],
    [308, 'home?a=1', 'http://127.0.0.1:3000/home?a=1'],
    [303, 'http://127.0.0.1:3000/de', 'http://127.0.0.1:3000/de'],
  ])('follows %i to %s', (status: number, location: string, next: string) => {
    expect(redirectWithin(asked, status, location)).toBe(next)
  })

  it.each([
    [302, 'https://example.com/de'],
    [302, '//example.com/de'],
    [302, 'http://127.0.0.1:4000/de'],
    [302, 'https://169.254.169.254/latest'],
    [302, 'https://['],
    [302, undefined],
    [200, '/de'],
    [404, '/de'],
  ])('stays at an answer of %i that names %s', (status: number, location: string | undefined) => {
    expect(redirectWithin(asked, status, location)).toBeUndefined()
  })
})

describe('isUnasked', () => {
  it('reports a page a field loads by itself, unless it is in another language', () => {
    expect(isUnasked({ address: '/orders?size=50', language: 'en' }, 'EN')).toBe(true)
    expect(isUnasked({ address: '/orders', language: '' }, 'en')).toBe(true)
    expect(isUnasked({ address: '/de/orders', language: 'de' }, 'en')).toBe(false)
    expect(isUnasked(undefined, 'en')).toBe(false)
  })
})

describe('isStale', () => {
  it('reports the title of the page before, unless the address has it as well', () => {
    expect(isStale({ before: 'Home', after: 'Home', loaded: 'Orders' })).toBe(true)
    expect(isStale({ before: 'Home', after: 'Home', loaded: 'Home' })).toBe(false)
    expect(isStale({ before: 'Home', after: 'Orders', loaded: 'Orders (3)' })).toBe(false)
  })
})
