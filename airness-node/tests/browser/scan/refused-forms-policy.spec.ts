// A form repeated in every row of a list is one kind of form, whatever record each names.
import { describe, expect, it } from 'vitest'
import { distinctForms, formTemplate, type PostedForm } from '@/browser/scan/refused-forms-policy.js'

describe('the kind of a form', () => {
  it('leaves out what names one record', () => {
    expect(formTemplate('/orders/12/notes/3f2b8c1e-7a4d-4e0b-9c55-0d1e2f3a4b5c')).toBe('/orders/*/notes/*')
    expect(formTemplate('/orders?page=2')).toBe('/orders')
  })
})

describe('the forms to send', () => {
  it('takes the first form of each kind and keeps other actions apart', () => {
    const first: PostedForm = { index: 0, address: '/orders/12' }
    const other: PostedForm = { index: 2, address: '/orders/12/pay' }
    expect(distinctForms([first, { index: 1, address: '/orders/13' }, other])).toEqual([first, other])
  })

  it('takes none from a page without any', () => {
    expect(distinctForms([])).toEqual([])
  })
})
