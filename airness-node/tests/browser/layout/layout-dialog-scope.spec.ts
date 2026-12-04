import { describe, expect, it } from 'vitest'
import { isAboutOpenedDialog } from '@/browser/layout/layout-defects.js'
import type { LayoutNode } from '@/browser/layout/layout-snapshot.js'
import { nodeOf } from '../../helpers/layout-fixture.js'

describe('the defects a dialog held open owns', () => {
  const inside: LayoutNode = nodeOf({ index: 1, parent: 0, label: 'p.inside', isInOpenedDialog: true })
  const beneath: LayoutNode = nodeOf({ index: 2, parent: 0, label: 'p.beneath', isInOpenedDialog: false })
  const unmeasured: LayoutNode = nodeOf({ index: 3, parent: 0, label: 'p.unmeasured' })

  it('owns a defect of an element inside the dialog', () => {
    expect(isAboutOpenedDialog({ rule: 'offscreen-text', subjects: [inside], message: '' })).toBe(true)
  })

  it('owns text of the dialog overlapping the page beneath it', () => {
    expect(isAboutOpenedDialog({ rule: 'text-overlap', subjects: [beneath, inside], message: '' })).toBe(true)
  })

  it('leaves the page beneath, and a defect naming no element, to the passes that judge the page at rest', () => {
    expect(isAboutOpenedDialog({ rule: 'clipped-text', subjects: [beneath, unmeasured], message: '' })).toBe(false)
    expect(isAboutOpenedDialog({ rule: 'overflow', subjects: [], message: '' })).toBe(false)
  })
})
