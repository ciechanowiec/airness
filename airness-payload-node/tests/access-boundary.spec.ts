import { describe, expect, it } from 'vitest'
import { type AccessReport, undeclaredGrants } from '@/access-boundary.js'
import { accessOperationsFor } from '@/payload-defaults.js'
import type { PublicAccess } from '@/payload-settings.js'
import {
  declaring,
  declaringFields,
  NOTHING_DECLARED,
  OPEN,
  type ReportedPermission,
} from './helpers/access-reports.js'

const CONSTRAINED: ReportedPermission = {
  permission: true,
  where: { _status: { equals: 'published' } },
}

// Every grant a report makes, named as a finding names it: with nothing declared, every one is undeclared.
const grantsOf = (report: AccessReport): readonly string[] => undeclaredGrants(report, NOTHING_DECLARED)

const readGrantsOf = (read: ReportedPermission): readonly string[] => grantsOf({ collections: { pages: { read } } })

describe('undeclaredGrants over the verdict of one operation', () => {
  it('readsTheBareBooleanAnUnconstrainedGrantCollapsesTo', () => {
    expect(readGrantsOf(OPEN)).toEqual(['pages.read'])
  })

  it('readsThePermissionObjectAConstrainedGrantKeeps', () => {
    expect(readGrantsOf(CONSTRAINED)).toEqual(['pages.read'])
  })

  it('treatsAnAbsentOperationAsDenied', () => {
    expect(readGrantsOf(undefined)).toEqual([])
  })

  it('treatsAFalseBooleanAsDenied', () => {
    expect(readGrantsOf(false)).toEqual([])
  })

  it('treatsAPermissionObjectSayingFalseAsDenied', () => {
    expect(readGrantsOf({ permission: false })).toEqual([])
  })
})

describe('undeclaredGrants over every grant a report makes', () => {
  // The regression this module exists for: `read: anyone` reaches the sweep as a bare `true`, and a
  // reader that only understood the object shape reported the collection constrained to published
  // documents while staying silent on the one open to every stranger.
  it('reportsAnUnconstrainedGrantBesideAConstrainedOne', () => {
    const report: AccessReport = {
      collections: {
        media: { read: OPEN },
        pages: { read: CONSTRAINED },
      },
    }
    expect(grantsOf(report)).toEqual(['media.read', 'pages.read'])
  })

  it('readsGlobalsAsWellAsCollections', () => {
    const report: AccessReport = { globals: { configuration: { read: OPEN } } }
    expect(grantsOf(report)).toEqual(['configuration.read'])
  })

  it('reportsEveryOperationItJudgesAndNotOnlyRead', () => {
    const report: AccessReport = {
      collections: {
        pages: {
          create: OPEN,
          delete: OPEN,
          read: OPEN,
          readVersions: OPEN,
          unlock: OPEN,
          update: OPEN,
        },
      },
    }
    expect(grantsOf(report)).toEqual([
      'pages.create',
      'pages.read',
      'pages.update',
      'pages.delete',
      'pages.readVersions',
      'pages.unlock',
    ])
  })

  // A version is the whole document, so a read narrowed by a filter is undone by asking for a version
  // instead - and `readVersions: theSameHelperAsRead` reads as obviously right. Payload reports it
  // beside the four, and it was passing unlooked-at.
  it('reportsAnAnonymousVersionRead', () => {
    const report: AccessReport = { collections: { pages: { readVersions: OPEN } } }
    expect(grantsOf(report)).toEqual(['pages.readVersions'])
  })

  // Payload reports field-level entries beside the operations this sweep judges, and collapses a
  // fully-permitted `fields` map to a bare `true`. Reading every key would name entries no
  // `publicAccess` entry can be written against.
  it('ignoresKeysThatAreNotTheOperationsItJudges', () => {
    const report: AccessReport = {
      collections: { pages: { fields: OPEN, count: OPEN } },
    }
    expect(grantsOf(report)).toEqual([])
  })

  it('reportsNothingForAReportWithNeitherHalf', () => {
    expect(grantsOf({})).toEqual([])
  })

  // The joint between the two halves of the harness: an operation `payload-defaults` makes a config
  // DECIDE is an operation this sweep must JUDGE, or the project writes a rule nobody ever asks a
  // stranger about. Asserting the joint rather than the literal is what keeps the lists from drifting
  // apart the next time one of them grows.
  it('judgesEveryOperationAConfigIsMadeToDecide', () => {
    const owed: readonly string[] = [
      ...new Set([
        ...accessOperationsFor({ kind: 'collection', hasAuth: true, hasVersions: true }),
        ...accessOperationsFor({ kind: 'global', hasAuth: false, hasVersions: true }),
      ]),
    ]
    const report: AccessReport = {
      collections: { pages: Object.fromEntries(owed.map((operation: string): [string, boolean] => [operation, true])) },
    }
    expect(grantsOf(report)).toEqual(
      expect.arrayContaining(owed.map((operation: string): string => `pages.${operation}`)),
    )
  })
})

describe('undeclaredGrants over the fields an operation reaches', () => {
  it('namesAFieldGrantByTheEntityTheOperationAndTheField', () => {
    const report: AccessReport = {
      collections: { leaderboard: { read: OPEN, fields: { displayName: { read: OPEN } } } },
    }
    expect(grantsOf(report)).toEqual(['leaderboard.read', 'leaderboard.read.displayName'])
  })

  // The rule that keeps this free of findings nobody can answer. Payload reports a field's own verdict
  // whether or not the operation carrying it is reachable, so an auth collection that denies `read` to
  // a stranger still lists fields saying `read: true`. Those name no exposure.
  it('ignoresAFieldGrantOnAnOperationTheEntityItselfDenies', () => {
    const report: AccessReport = {
      collections: { users: { create: OPEN, fields: { email: { create: OPEN, read: OPEN } } } },
    }
    expect(grantsOf(report)).toEqual(['users.create', 'users.create.email'])
  })

  // An array field carries a field map of its own, and two arrays on one collection routinely share a
  // field name. The path is what tells `playerFleet.row` from `aiShots.row`.
  it('joinsANestedFieldOntoThePathThatReachesIt', () => {
    const report: AccessReport = {
      collections: {
        games: {
          create: OPEN,
          fields: { playerShots: { create: OPEN, fields: { row: { create: OPEN } } } },
        },
      },
    }
    expect(grantsOf(report)).toEqual(['games.create', 'games.create.playerShots', 'games.create.playerShots.row'])
  })

  // Payload collapses a fully permitted field map to a bare `true`, which says every field without
  // naming one. Reporting nothing there would make the most open case the least judged.
  it('namesACollapsedFieldMapAsEveryField', () => {
    const report: AccessReport = { collections: { pages: { read: OPEN, fields: true } } }
    expect(grantsOf(report)).toEqual(['pages.read', 'pages.read.*'])
  })

  it('readsAConstrainedFieldGrantAsPermittedJustAsAnEntityOne', () => {
    const report: AccessReport = {
      collections: { pages: { read: OPEN, fields: { body: { read: CONSTRAINED } } } },
    }
    expect(grantsOf(report)).toEqual(['pages.read', 'pages.read.body'])
  })
})

describe('undeclaredGrants', () => {
  it('reportsAGrantTheProjectHasNotRecorded', () => {
    const report: AccessReport = { collections: { media: { read: OPEN } } }
    expect(undeclaredGrants(report, NOTHING_DECLARED)).toEqual(['media.read'])
  })

  it('passesAGrantTheProjectRecordedWithAReason', () => {
    const report: AccessReport = { collections: { media: { read: OPEN } } }
    expect(undeclaredGrants(report, declaring('media', 'read'))).toEqual([])
  })

  it('holdsADeclarationToBothTheEntityAndTheOperation', () => {
    const report: AccessReport = { collections: { media: { delete: OPEN } } }
    expect(undeclaredGrants(report, declaring('media', 'read'))).toEqual(['media.delete'])
  })

  it('doesNotLetOneEntitysDeclarationCoverAnother', () => {
    const report: AccessReport = { collections: { users: { read: OPEN } } }
    expect(undeclaredGrants(report, declaring('media', 'read'))).toEqual(['users.read'])
  })
})

describe('undeclaredGrants over the field map', () => {
  const Leaderboard: AccessReport = {
    collections: {
      leaderboard: { read: OPEN, fields: { displayName: { read: OPEN }, player: { read: OPEN } } },
    },
  }

  it('passesAFieldTheProjectListed', () => {
    const declared: readonly PublicAccess[] = declaringFields('leaderboard', 'read', ['displayName', 'player'])
    expect(undeclaredGrants(Leaderboard, declared)).toEqual([])
  })

  // The defect this whole half exists for: the entity grant was declared and correct, and the field
  // beneath it exposed the account behind every row with nothing to say so.
  it('reportsAFieldTheProjectDidNotList', () => {
    const declared: readonly PublicAccess[] = declaringFields('leaderboard', 'read', ['displayName'])
    expect(undeclaredGrants(Leaderboard, declared)).toEqual(['leaderboard.read.player'])
  })

  it('doesNotLetAnEntityDeclarationAloneCoverItsFields', () => {
    expect(undeclaredGrants(Leaderboard, declaring('leaderboard', 'read'))).toEqual([
      'leaderboard.read.displayName',
      'leaderboard.read.player',
    ])
  })

  // `*` is a path Payload produced, not a wildcard a project may write for itself: it matches the
  // collapsed grant and nothing else, so no declaration can stand in for a field added later.
  it('doesNotLetAStarDeclarationStandForANamedField', () => {
    const declared: readonly PublicAccess[] = declaringFields('leaderboard', 'read', ['*'])
    expect(undeclaredGrants(Leaderboard, declared)).toEqual(['leaderboard.read.displayName', 'leaderboard.read.player'])
  })

  it('passesTheCollapsedGrantWhenTheProjectDeclaredEveryField', () => {
    const report: AccessReport = { collections: { pages: { read: OPEN, fields: true } } }
    const declared: readonly PublicAccess[] = declaringFields('pages', 'read', ['*'])
    expect(undeclaredGrants(report, declared)).toEqual([])
  })

  it('holdsAFieldDeclarationToItsOperation', () => {
    const report: AccessReport = {
      collections: { media: { create: OPEN, read: OPEN, fields: { alt: { create: OPEN } } } },
    }
    const declared: readonly PublicAccess[] = [
      ...declaringFields('media', 'read', ['alt']),
      ...declaring('media', 'create'),
    ]
    expect(undeclaredGrants(report, declared)).toEqual(['media.create.alt'])
  })
})

// The one pattern a project may write. An upload collection with eight renditions reports fifty-seven
// paths beneath `sizes`, so a trailing `.**` declares the group and everything under it at once. It is
// bounded rather than a wildcard: only a trailing `.**` on a star-free prefix is honoured, it stops at
// the dot boundary, and every other spelling is a literal that matches nothing - the safe direction.
describe('undeclaredGrants over a declared subtree', () => {
  const Media: AccessReport = {
    collections: {
      media: {
        read: OPEN,
        fields: {
          alt: { read: OPEN },
          sizes: {
            read: OPEN,
            fields: {
              thumbnail: { read: OPEN, fields: { url: { read: OPEN }, width: { read: OPEN } } },
            },
          },
          sizesLegacy: { read: OPEN, fields: { url: { read: OPEN } } },
        },
      },
    },
  }

  it('coversEveryFieldBeneathADeclaredSubtree', () => {
    const declared: readonly PublicAccess[] = declaringFields('media', 'read', [
      'alt',
      'sizes.**',
      'sizesLegacy',
      'sizesLegacy.url',
    ])
    expect(undeclaredGrants(Media, declared)).toEqual([])
  })

  it('coversTheGroupASubtreeDeclarationNames', () => {
    const declared: readonly PublicAccess[] = declaringFields('media', 'read', ['sizes.**'])
    expect(undeclaredGrants(Media, declared)).not.toContain('media.read.sizes')
  })

  it('coversAMapPayloadCollapsedBeneathADeclaredSubtree', () => {
    const report: AccessReport = {
      collections: { media: { read: OPEN, fields: { sizes: { read: OPEN, fields: true } } } },
    }
    const declared: readonly PublicAccess[] = declaringFields('media', 'read', ['sizes.**'])
    expect(undeclaredGrants(report, declared)).toEqual([])
  })

  it('doesNotLetASubtreeDeclarationReachAFieldBesideTheGroup', () => {
    const declared: readonly PublicAccess[] = declaringFields('media', 'read', ['sizes.**'])
    expect(undeclaredGrants(Media, declared)).toContain('media.read.alt')
  })

  it('doesNotLetASubtreeDeclarationReachASiblingSharingItsPrefix', () => {
    const declared: readonly PublicAccess[] = declaringFields('media', 'read', ['alt', 'sizes.**'])
    expect(undeclaredGrants(Media, declared)).toEqual(['media.read.sizesLegacy', 'media.read.sizesLegacy.url'])
  })

  it('readsABareDoubleStarAsALiteralName', () => {
    const declared: readonly PublicAccess[] = declaringFields('media', 'read', ['**'])
    expect(undeclaredGrants(Media, declared)).toEqual(undeclaredGrants(Media, declaring('media', 'read')))
  })

  it('readsADoubleStarMidPathAsALiteralName', () => {
    const declared: readonly PublicAccess[] = declaringFields('media', 'read', ['sizes.**.url'])
    expect(undeclaredGrants(Media, declared)).toContain('media.read.sizes.thumbnail.url')
  })

  it('readsADoubleStarOnAStarPrefixAsALiteralName', () => {
    const report: AccessReport = { collections: { pages: { read: OPEN, fields: true } } }
    const declared: readonly PublicAccess[] = declaringFields('pages', 'read', ['*.**'])
    expect(undeclaredGrants(report, declared)).toEqual(['pages.read.*'])
  })

  it('doesNotLetASingleStarBeneathAPrefixStandForNamedFields', () => {
    const declared: readonly PublicAccess[] = declaringFields('media', 'read', ['sizes.*'])
    expect(undeclaredGrants(Media, declared)).toContain('media.read.sizes.thumbnail')
  })

  it('holdsASubtreeDeclarationToItsOperation', () => {
    const declared: readonly PublicAccess[] = declaringFields('media', 'create', ['sizes.**'])
    expect(undeclaredGrants(Media, declared)).toContain('media.read.sizes.thumbnail.url')
  })
})
