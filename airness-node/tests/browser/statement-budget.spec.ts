import { describe, expect, it } from 'vitest'
import { statementProblems } from '@/browser/statement-budget.js'

// The header the swept copy of a Spring Boot archive reports a page's statements in, as Playwright names it.
const HEADER: string = 'airness-statements'

describe('statementProblems', () => {
  it('fails a page that runs more statements than the budget, naming the page and its count', () => {
    expect(statementProblems({ [HEADER]: '61' }, '/orders')).toEqual([
      expect.stringMatching(/^\/orders ran 61 statements, more than 40; /u),
    ])
    expect(statementProblems({ [HEADER]: '41' }, '/orders')).toHaveLength(1)
  })

  it('passes a page that runs as many statements as the budget allows', () => {
    expect(statementProblems({ [HEADER]: '40' }, '/orders')).toEqual([])
    expect(statementProblems({ [HEADER]: '0' }, '/')).toEqual([])
  })

  it('leaves an answer that reports no count alone', () => {
    expect(statementProblems({ 'content-type': 'text/html' }, '/orders')).toEqual([])
    expect(statementProblems({ [HEADER]: 'many' }, '/orders')).toEqual([])
  })
})
