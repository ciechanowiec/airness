import { describe, expect, it } from 'vitest'
import { documentProblems } from '@/browser/document-budget.js'
import { DOCUMENT_BUDGET_BYTES } from '@/settings-ceilings.js'

describe('documentProblems', () => {
  it('fails a document larger than the budget, naming the page and both sizes in KiB', () => {
    expect(documentProblems(DOCUMENT_BUDGET_BYTES + 1, DOCUMENT_BUDGET_BYTES, '/orders')).toEqual([
      expect.stringMatching(/^\/orders sends 513 KiB of HTML, more than 512 KiB; paginate /u),
    ])
  })

  it('passes a document as large as the budget allows, and an empty one', () => {
    expect(documentProblems(DOCUMENT_BUDGET_BYTES, DOCUMENT_BUDGET_BYTES, '/orders')).toEqual([])
    expect(documentProblems(0, DOCUMENT_BUDGET_BYTES, '/')).toEqual([])
  })

  it('holds a document to the lower budget a project sets', () => {
    expect(documentProblems(3000, 2048, '/')).toEqual([expect.stringMatching(/sends 3 KiB of HTML, more than 2 KiB/u)])
  })
})
