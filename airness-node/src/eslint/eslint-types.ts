// The shapes the shipped ESLint configurations are composed from: a block, a rule table, a restricted-syntax
// setting and the composer. Every module that builds a block names them from here, so none has to import the
// configuration that assembles them.
import type { Linter } from 'eslint'
import type { RestrictedSyntax } from './eslint-security.js'

/**
 * One flat-config block, described by its shape rather than by the plugins' own declarations.
 *
 * Those declarations name symbols from deep inside the dependency tree - `Immutability` from
 * is-immutable-type, `RuleEnforcementComparator` from eslint-plugin-functional - which a declaration
 * file emitted beside this module cannot reference portably, and naming them would make each of those
 * packages resolvable-from-here a condition of consuming this one. A stack layer's configuration makes the
 * same decision for its own re-exports. A module that composes blocks and hands them to ESLint needs their
 * shape, not their provenance; ESLint validates the result it is given.
 */
export type FlatConfigBlock = Readonly<Record<string, unknown>>

/**
 * One rule table: a rule id against whatever that rule's own declaration accepts.
 *
 * ESLint's own type rather than a structural stand-in. `eslint` is a declared dependency of this
 * package - every plugin imported above requires it at runtime - so naming the real type costs nothing
 * and lets a caller spread this table into a config block without an assertion. That matters here
 * because an assertion is uncovered by the type coverage measurement this repository holds at 100%.
 */
export type RuleTable = Partial<Linter.RulesRecord>

/**
 * A whole `no-restricted-syntax` setting: the severity first, then the shapes.
 *
 * A tuple rather than an array, because that is what the rule's own declaration is. Typed as a plain
 * array, the severity in position zero is indistinguishable from an entry, and a caller spreading this
 * into a config block gets a type error it can only clear with an assertion.
 *
 * The severity is the literal rather than ESLint's own union: a warning severity does not exist in a
 * governed repository, which is the rule the escalation below enforces on every preset layer.
 */
export type RestrictedSyntaxSetting = readonly ['error', ...RestrictedSyntax[]]

/** Composes flat-config blocks into the array ESLint reads. */
export type Compose = (...blocks: readonly unknown[]) => readonly FlatConfigBlock[]
