// The rules a test suite is linted with beside the guideline rules: Vitest's integrity rules, the test idiom the
// production rules were never aimed at, the judgement an assertion owes, and the restricted syntax every spec
// block spreads. eslint-core.ts re-exports them, so a configuration reaches them where it reaches the rest.
import vitest from '@vitest/eslint-plugin'
import type { Linter } from 'eslint'
import { existenceOnlyTest } from './eslint-existence-assertions.js'
import { MAX_LINES_PER_FUNCTION, NO_INHERITANCE } from './eslint-guideline-rules.js'
import { LOCALE_RESTRICTIONS } from './eslint-locale.js'
import { NO_MOCK_SYNTAX } from './eslint-mocks.js'
import { type RestrictedSyntax, SECURITY_RESTRICTIONS } from './eslint-security.js'
import { specFunctionLength } from './eslint-spec-length.js'
import { TIME_ZONE_RESTRICTIONS } from './eslint-time-zone.js'
import type { RuleTable } from './eslint-types.js'

// An assertion whose operands are literals alone cannot fail when the code under test changes, so it
// reports as passing while judging nothing. This catches that form alone. Whether a test fails once the
// behaviour it verifies is removed is not statically decidable, so that rule of the standard binds by inspection.
//
// Anchored on the FIRST argument, which is the operand. Written as a child combinator over the whole
// call - `CallExpression[callee.name='expect'] > Literal` - it matched a literal in ANY argument
// position, and `expect` takes a second one: the message Vitest prints when the assertion fails. So the
// rule rejected `expect(parsed, 'the value that got through')`, which is not an assertion over a
// literal at all, and rejected it with a message describing a defect the line does not have. What
// survived was the one spelling neither this rule nor `vitest/valid-expect` happened to catch, a
// template literal carrying a substitution - and every shipped spec in `packages/assets` uses it,
// which is why nothing here ever reported the hole.
const LITERAL_ASSERTION_MESSAGE: string =
  'An assertion over a literal cannot fail when the code under test changes. Assert an observable outcome.'
const EXPECT_CALL: string = "CallExpression[callee.name='expect']"
export const NO_LITERAL_ASSERTIONS: readonly RestrictedSyntax[] = [
  {
    selector: `${EXPECT_CALL}[arguments.0.type='Literal']`,
    message: LITERAL_ASSERTION_MESSAGE,
  },
  {
    selector: `${EXPECT_CALL}[arguments.0.type='TemplateLiteral'][arguments.0.expressions.length=0]`,
    message: LITERAL_ASSERTION_MESSAGE,
  },
  {
    selector:
      `${EXPECT_CALL}[arguments.0.type='UnaryExpression'][arguments.0.operator='-']` +
      "[arguments.0.argument.type='Literal']",
    message: LITERAL_ASSERTION_MESSAGE,
  },
]

// Test integrity. In AI-driven development with little human review, the cheapest way to make a suite
// lie is to quietly stop a test from running or asserting: `.only` skips every other test, `.skip` and a
// commented-out spec remove one while it still reads as present, and a test with no assertion drives the
// code without judging what it produced. These make each of those a build failure.
//
// It lived only in the shipped config, so the harness published the check and was not measured by it -
// the same asymmetry that put the caps and the naming bans in this file.
/**
 * The plugin the block below needs, re-exported so a caller declares no version of its own.
 *
 * Typed as a PLUGIN rather than as a `FlatConfigBlock`, because it is not one: a plugin object carries
 * `meta`, `configs` and `environments`, and ESLint rejects an entire config the moment one of those
 * appears as a top-level entry. Calling it a block is what let `eslint-library.ts` spread it into
 * `compose(...)`, and that config crashed on load for every consumer that used it. The type is derived
 * from the field it has to be assigned to, so it cannot drift from what ESLint accepts there.
 */
export type ESLintPlugin = NonNullable<Linter.Config['plugins']>[string]

export const vitestPlugin: ESLintPlugin = vitest

/** The Vitest half of the test-integrity block, shared by every config that lints a Vitest suite. */
export const testIntegrityRules: RuleTable = {
  'vitest/no-focused-tests': 'error', // ban `.only` - it skips the rest of the suite.
  'vitest/no-disabled-tests': 'error', // ban `.skip` / `xit` / `xdescribe`.
  'vitest/no-commented-out-tests': 'error', // a commented-out test is a deleted test that looks present.
  // a fast-check fc.assert property counts as the assertion too.
  'vitest/expect-expect': ['error', { assertFunctionNames: ['expect', 'fc.assert'] }],
  // vitest/expect-expect (above) is the assertion-presence gate here and understands fc.assert.
  // sonarjs/assertions-in-tests is a less-configurable duplicate that does not, so it defers in
  // this scope.
  'sonarjs/assertions-in-tests': 'off',
  // `expect` is called correctly (awaited, matcher present). `maxArgs: 2` because Vitest's second
  // argument is the message it prints when the assertion fails, and in a loop or a table-driven case
  // that message is the difference between knowing a case failed and knowing WHICH input broke it. The
  // plugin's default of 1 already waves through a string or template literal there, so what it
  // actually rejected was the identifier form - the one a table-driven case needs.
  'vitest/valid-expect': ['error', { maxArgs: 2 }],
  'vitest/no-standalone-expect': 'error', // assertions must live inside a test.
  'vitest/no-conditional-expect': 'error', // an assertion behind an `if` may never execute.
  'vitest/no-conditional-tests': 'error', // tests must not be defined conditionally.
  'vitest/no-identical-title': 'error', // duplicate titles hide one test behind another.
  'vitest/valid-title': 'error',
  'vitest/no-import-node-test': 'error', // use the Vitest API, not node:test.
  'vitest/consistent-test-it': ['error', { fn: 'it' }],
  'vitest/prefer-hooks-on-top': 'error', // setup before assertions, so reading order matches run order.
}

/**
 * The framework idiom a spec is written in, which the production rules were never aimed at.
 *
 * Only idiom is relaxed. Every rule that carries a rule of the governing standard - the explicitness
 * rules, the ban on a non-null assertion, the unsafe-any family, and every size cap but one - stays ON,
 * because the standard applies its code rules to test code as it does to production code. A
 * relaxation that made a test easier to write by making it less checked would exempt the suite from the
 * contract it exists to enforce.
 *
 * The function-length cap is measured by a rule of this package rather than by the core one, and it is a
 * role distinction rather than a relaxation: the cap bounds a unit of logic, and a `describe` body is a
 * list of independent declarations. Every test, hook and helper is still held to the cap, and the file cap
 * still applies. See the entry itself for the argument. A block that mounts these rules mounts
 * {@link testIdiomPlugins} beside them.
 *
 * Shared by every shipped config rather than stated in each, because what earns the exemption is being a
 * SPEC rather than being an application's spec. Stated twice it drifted: a library consumer's
 * tests were held to the bare-number ban an application consumer's were not, and neither config was wrong
 * read on its own, which is why nothing found it for as long as it stood.
 */
export const testIdiomRules: RuleTable = {
  // A test's expected value IS its specification. Naming it moves the specification away from the
  // assertion that reads it, which makes the test harder to check by eye rather than easier - the
  // opposite of what the bare-number ban exists to achieve. This is a role distinction, not a
  // convenience: production code names its constants, and a spec states its literals.
  '@typescript-eslint/no-magic-numbers': 'off',
  // A fixture often stands in for the part of a type the code under test reads.
  '@typescript-eslint/no-unsafe-type-assertion': 'off',
  'unicorn/no-magic-escape-sequences': 'off', // the escape is the input or the expected value itself.
  'sonarjs/no-duplicate-string': 'off', // fixture data repeats by nature; naming each is noise.
  'unicorn/no-top-level-assignment-in-function': 'off', // the standard vitest beforeAll pattern.
  'unicorn/max-nested-calls': 'off', // expect(fn(arg(value))) assertions are idiomatic.
  'unicorn/numeric-separators-style': 'off', // fixtures use code points (0x2026); ungrouped reads better.
  // A `describe` body is a list of independent declarations rather than a unit of logic: nothing flows
  // between its tests, so reading the twelfth needs none of the first eleven, and the cognitive load the
  // cap bounds does not accumulate. Splitting one to satisfy the cap invents a group name that marks a
  // linter boundary rather than a real one. The core rule cannot tell that body from the test inside it,
  // so it is replaced by one that holds every other function of a spec to the same cap. A spec file that
  // genuinely IS too long is still caught, by `max-lines`, which stays on.
  'max-lines-per-function': 'off',
  'airness-specs/function-length': 'error',
}

/**
 * The judgement a test's assertions owe, which a Vitest spec and a Playwright spec owe alike.
 *
 * The presence rules, `vitest/expect-expect` and `playwright/expect-expect`, ask only that a test reach an
 * assertion. One that asks no more than whether a value exists passes that, and passes whatever the code under
 * test produced, so a test whose every assertion is `toBeDefined()`, `toBeTruthy()` or another spelling of
 * either fails here. A table of its own rather than an entry of the Vitest-only {@link testIntegrityRules},
 * because the end-to-end block mounts Playwright's presence rule in place of Vitest's and needs this one too.
 */
export const testOutcomeRules: RuleTable = {
  'airness-specs/no-existence-only-test': 'error',
}

/**
 * The plugin {@link testIdiomRules} and {@link testOutcomeRules} name, which every block mounting those rules
 * mounts beside them.
 */
export const testIdiomPlugins: Readonly<Record<string, unknown>> = {
  'airness-specs': {
    rules: {
      'function-length': specFunctionLength(MAX_LINES_PER_FUNCTION),
      'no-existence-only-test': existenceOnlyTest,
    },
  },
}

// Property tests must stay deterministic: one seed decides the whole suite, and a per-call override
// reintroduces a gate whose verdict changes between two runs of an unchanged repository, which is the
// one thing a check may never do.
//
// Setting that global seed is the project's job, in its own `vitest.setup.ts`. It cannot be done from
// the shipped setup file: that file lives inside node_modules, and a `fast-check` reached from there is
// a different module record from the one the suite loads, so configuring it would configure nothing. The
// message therefore says whose job it is rather than claiming the harness has already done it.
export const NO_FAST_CHECK_SEED: readonly RestrictedSyntax[] = [
  {
    selector:
      "CallExpression[callee.object.name='fc'][callee.property.name='assert'] > " +
      "ObjectExpression > Property[key.name='seed']",
    message:
      'Do not set a per-call fast-check seed. Set one global seed in vitest.setup.ts, so a failing ' +
      'property is reproducible by rerunning.',
  },
]

// The two determinism mechanisms the shipped Vitest config installs, and the ways a spec could reach
// past them. Neither is a substitute for the mechanism: the network guard is installed non-configurable
// and the sequence block is out of a project's reach entirely. Raw datagrams and a new process or worker
// do not pass through the patched runtime, so those entry points are refused statically instead of being
// wrapped incompletely. The selectors make every escape attempt a finding before the suite runs.
export const NO_NETWORK_GUARD_ESCAPE: readonly RestrictedSyntax[] = [
  {
    selector: 'ImportDeclaration[source.value=/^(?:node:)?(?:child_process|cluster|dgram|worker_threads)$/]',
    message:
      'Tests may not import datagram, process, or worker APIs, because they run outside the network ' +
      'guard. Use a real component on this machine from the guarded test runtime.',
  },
  {
    selector: 'ImportExpression[source.value=/^(?:node:)?(?:child_process|cluster|dgram|worker_threads)$/]',
    message:
      'Tests may not dynamically import datagram, process, or worker APIs, because they run outside ' +
      'the network guard.',
  },
  {
    selector:
      "CallExpression[callee.name='require']" +
      '[arguments.0.value=/^(?:node:)?(?:child_process|cluster|dgram|worker_threads)$/]',
    message: 'Tests may not require datagram, process, or worker APIs, because they run outside the network guard.',
  },
  {
    selector:
      "CallExpression[callee.object.name='process'][callee.property.name='getBuiltinModule']" +
      '[arguments.0.value=/^(?:node:)?(?:child_process|cluster|dgram|worker_threads)$/]',
    message: 'Tests may not load datagram, process, or worker builtins, because they run outside the network guard.',
  },
  {
    selector: 'NewExpression[callee.name=/^(?:SharedWorker|Worker)$/]',
    message: 'Tests may not create a worker, because its isolated runtime does not carry the network guard.',
  },
  {
    selector: "AssignmentExpression[left.object.property.name='prototype'][left.property.name='connect']",
    message:
      'Do not reinstall a socket method. A test reaches no network beyond the machine it runs on, ' +
      "and the guard that decides that is the harness's.",
  },
  {
    selector: "AssignmentExpression[left.object.name='globalThis'][left.property.name='fetch']",
    message: 'Do not replace the global fetch. Point the test at a real component on this machine instead.',
  },
  // The bare assignment is not the only way to replace it, and it is the least likely one to be
  // reached for by someone working around the guard on purpose. `globalThis.fetch` is the one property
  // the guard leaves configurable - a DOM environment swaps the globals between files and a frozen
  // fetch would break that - so these three routes to it are named as well.
  {
    selector:
      "CallExpression[callee.object.name='Object'][callee.property.name='defineProperty']" +
      "[arguments.0.name='globalThis'][arguments.1.value='fetch']",
    message: 'Do not redefine the global fetch. Point the test at a real component on this machine instead.',
  },
  {
    selector:
      "CallExpression[callee.object.name='Reflect'][callee.property.name='set']" +
      "[arguments.0.name='globalThis'][arguments.1.value='fetch']",
    message: 'Do not replace the global fetch. Point the test at a real component on this machine instead.',
  },
  {
    selector: "AssignmentExpression[left.object.name='global'][left.property.name='fetch']",
    message: 'Do not replace the global fetch. Point the test at a real component on this machine instead.',
  },
]

// Ordering is decided once, by the shipped sequence block. A per-test escape reintroduces exactly the
// coupling the shuffle exists to find, and `vi.setConfig` reintroduces the per-run seed.
// `describe.shuffle` is deliberately absent from this list: it only strengthens.
export const NO_TEST_ORDER_ESCAPE: readonly RestrictedSyntax[] = [
  {
    selector: "MemberExpression[object.name=/^(?:it|test|describe|suite)$/][property.name='sequential']",
    message:
      'Do not pin one test to declaration order. A test reaches its verdict whatever order the suite ' +
      'runs in; if this one cannot, the coupling is the defect.',
  },
  {
    selector: "MemberExpression[object.name=/^(?:it|test|describe|suite)$/][property.name='concurrent']",
    message:
      'Do not run tests concurrently. Interleaving makes order-coupling harder to see rather than ' +
      'impossible to have.',
  },
  {
    selector: "CallExpression[callee.object.name='vi'][callee.property.name='setConfig']",
    message: "Do not reconfigure the runner from a spec. The sequence and its seed are the harness's.",
  },
]

// A matcher whose expected value a tool records from the code's own output rather than a person writing it. The
// first run accepts whatever the code produced, wrong output included, and one command accepts the next change, so
// nobody ever decides the recorded value is right. Matched on the member name, so `.not`, `.resolves`,
// `expect.soft` and a bracketed name are all caught, in Vitest and Playwright specs alike.
const RECORDED_MATCHER: string =
  '/^(?:toMatchSnapshot|toMatchInlineSnapshot|toMatchFileSnapshot|toThrowErrorMatchingSnapshot|' +
  'toThrowErrorMatchingInlineSnapshot|toHaveScreenshot|toMatchAriaSnapshot)$/'

export const NO_RECORDED_EXPECTATIONS: readonly RestrictedSyntax[] = [
  {
    selector: `MemberExpression:matches([property.name=${RECORDED_MATCHER}], [property.value=${RECORDED_MATCHER}])`,
    message:
      'Do not assert against a recorded snapshot or screenshot. Its expected value is whatever the code ' +
      'produced when it was recorded, so wrong output passes forever. Write the expected value in the spec.',
  },
]

// A test, a suite or a whole Playwright file that turns retries on hides a flaky test instead of fixing it: the
// run passes as soon as one attempt does. Vitest takes `retry` in a test's or suite's options, either before or
// after its body, also through `.each(...)` or a modifier, and Playwright `retries` in `test.describe.configure`.
const TEST_FUNCTION: string = '/^(?:it|test|describe|suite)$/'

const RETRY_KEY: string = '/^retr(?:y|ies)$/'

export const NO_TEST_RETRY: readonly RestrictedSyntax[] = [
  {
    selector:
      `CallExpression:matches([callee.name=${TEST_FUNCTION}], [callee.object.name=${TEST_FUNCTION}], ` +
      `[callee.object.object.name=${TEST_FUNCTION}], [callee.callee.name=${TEST_FUNCTION}], ` +
      `[callee.callee.object.name=${TEST_FUNCTION}]) > ObjectExpression > ` +
      `Property:matches([key.name=${RETRY_KEY}], [key.value=${RETRY_KEY}])`,
    message:
      'Do not retry a test. A retry passes a test that fails some of the time, which hides the flake rather ' +
      'than fixing it. Make the test reach the same verdict on every run.',
  },
]

/**
 * Everything a Vitest spec is guarded against, as ONE table.
 *
 * Assembled here rather than at each call site because a block that sets `no-restricted-syntax`
 * REPLACES the setting rather than adding to it. A config listing four of these five has not weakened a
 * rule anybody can read; it has silently dropped the fifth. The library config listed none of them and
 * kept only the inheritance ban it inherited from the guideline layer, so a library's specs could assert
 * a literal against itself, pin their own order, seed a property test per-call, and open a transport the
 * network guard cannot reach - seventeen selectors, none of them framework-specific.
 *
 * A table rather than the bare setting, so a call site spreads it as it spreads every other table here.
 * Handed out as a setting it has to be re-wrapped under its key at each call site, and that re-wrapping
 * is the replacement - the one move this constant exists to stop anybody making by hand.
 */
export const testSuiteSyntaxRules: RuleTable = {
  'no-restricted-syntax': [
    ...NO_INHERITANCE,
    ...SECURITY_RESTRICTIONS,
    ...TIME_ZONE_RESTRICTIONS,
    ...LOCALE_RESTRICTIONS,
    ...NO_MOCK_SYNTAX,
    ...NO_LITERAL_ASSERTIONS,
    ...NO_FAST_CHECK_SEED,
    ...NO_TEST_ORDER_ESCAPE,
    ...NO_NETWORK_GUARD_ESCAPE,
    ...NO_RECORDED_EXPECTATIONS,
    ...NO_TEST_RETRY,
  ],
}
