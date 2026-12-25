// Framework-neutral lint policy shared by this repository and the configurations shipped to consumers.

import path from 'node:path'
import js from '@eslint/js'
import comments from '@eslint-community/eslint-plugin-eslint-comments/configs'
import type { Linter } from 'eslint'
import { defineConfig } from 'eslint/config'
import prettier from 'eslint-config-prettier'
import jsdoc from 'eslint-plugin-jsdoc'
import regexp from 'eslint-plugin-regexp'
import sonarjs from 'eslint-plugin-sonarjs'
import unicorn from 'eslint-plugin-unicorn'
import globals from 'globals'
import tseslint from 'typescript-eslint'
import { hasExtension, JAVASCRIPT_EXTENSIONS, matchesRole, type RolePattern } from '#src/file-roles'
import { PROJECT_SETUP_FILE } from '#src/settings'
import { guidelineRules, SMALL_WHOLE_NUMBERS } from './eslint-guideline-rules.js'
import { immutabilityPlugin as functional } from './eslint-immutability.js'
import { javaScriptParser } from './eslint-javascript-parser.js'
import type { FlatConfigBlock, RuleTable } from './eslint-types.js'

// Narrowing rather than a property read: `rules` arrives as `unknown` out of the index signature of a block,
// and a layer that carries none is passed through untouched.
const isRuleTable = (value: unknown): value is RuleTable => typeof value === 'object' && value !== null

/**
 * Re-exported so a caller declares no plugin version of its own.
 *
 * `defineConfig` rather than `tseslint.config`, which typescript-eslint deprecated in favour of it: the
 * composition of flat-config blocks is ESLint's own concern now, and this is where a governed project
 * reaches it. `eslint` is declared as a dependency of this package for the same reason - every plugin
 * imported above already requires it at runtime, and resolving it out of whatever the consumer happens
 * to have hoisted is a resolution this package should not depend on.
 *
 * Typed against `FlatConfigBlock` rather than against `defineConfig`'s own parameter type, for the
 * reason that alias exists. This assertion is the single place the widening happens: every caller then
 * composes blocks without one of its own, and a block's shape is still checked by ESLint, which is the
 * only thing that can validate a rule's options anyway.
 */
export const compose: typeof defineConfig = defineConfig

/** Formatting is Biome's job; this disables every conflicting stylistic rule and must stay last. */
export const prettierLast: FlatConfigBlock = {
  ...prettier,
  rules: {
    ...prettier.rules,
    // Biome owns layout, including JSDoc indentation and leading blank lines. These Unicorn rules
    // are newer than the formatter compatibility preset and must not impose a second format.
    'unicorn/no-asterisk-prefix-in-documentation-comments': 'off',
    'unicorn/no-leading-empty-lines': 'off',
  },
}

// A warning severity does not exist in a governed repository: a check has two verdicts, and a finding
// that prints and exits 0 is neither. Several presets ship rules at `warn` anyway - 31 of jsdoc's, 6
// of regexp's, and 14 of the 22 in Next's own core-web-vitals preset, as of this writing - so every
// finding they report was invisible to the build.
//
// The list of which rules those are is NOT written down here. It would be a copy of what the presets
// declare, and it would go stale on the next upgrade in the one direction that fails open. Each layer's
// own declarations are re-read instead and raised to `error`, options intact. A rule a preset turns
// `off` stays off: that is a decision about whether the rule runs, not about how loudly it speaks.
const isOff = (severity: unknown): boolean => severity === 'off' || severity === 0

const escalate = (setting: unknown): unknown => {
  if (!Array.isArray(setting)) {
    return isOff(setting) ? setting : 'error'
  }
  // Re-bound through `unknown[]`: `Array.isArray` narrows an `unknown` to `any[]`, and reading an
  // element out of that would put an `any` back into the rule table this function exists to keep honest.
  const declared: readonly unknown[] = setting
  return isOff(declared[0]) ? setting : ['error', ...declared.slice(1)]
}

// `object` and `Reflect.get`, rather than an indexable type and a property read. Each preset layer
// arrives as the plugin's own declared interface, and an interface carries no index signature, so
// naming one here would force an assertion at every call site - which the type coverage measurement
// counts as uncovered. What this function needs is one property, read the way an unknown shape is read.
//
// Exported because the application config mounts a framework preset of its own that arrives with the
// same defect, and a second copy of this escalation there would be the drift this file exists to stop.
/** The same layer with every rule it declares raised to `error`; a rule it turns off stays off. */
export const withoutWarnings = (layer: unknown): FlatConfigBlock => {
  // A preset a plugin no longer ships resolves to nothing, which is a broken harness rather than an empty layer.
  if (typeof layer !== 'object' || layer === null) {
    throw new TypeError('an ESLint preset layer resolved to no configuration block')
  }
  const rules: unknown = Reflect.get(layer, 'rules')
  return isRuleTable(rules)
    ? {
        ...layer,
        rules: Object.fromEntries(
          Object.entries(rules).map(([id, setting]: readonly [string, unknown]): readonly [string, unknown] => [
            id,
            escalate(setting),
          ]),
        ),
      }
    : { ...layer }
}

/** The preset layers every governed project runs, none of which may report at `warn`. */
export const baseLayers: readonly FlatConfigBlock[] = [
  js.configs.recommended,
  ...tseslint.configs.strictTypeChecked,
  ...tseslint.configs.stylisticTypeChecked,
  sonarjs.configs?.['recommended'],
  unicorn.configs.recommended,
  // The plugin's own error-severity variant of the same preset. The escalation above would raise it
  // anyway; naming the variant states the intent where a reader of the layer list will see it.
  jsdoc.configs['flat/recommended-typescript-error'],
  comments.recommended, // disciplined eslint-disable comments (scoped + justified)
  regexp.configs['flat/recommended'], // regex correctness and safety
].map((layer: unknown): FlatConfigBlock => withoutWarnings(layer))

/**
 * Type-aware parsing, with the caller supplying the parser options its layout needs.
 * @param parserOptions the typescript-eslint parser options.
 * @returns a flat-config block.
 */
export const typeAwareParsing = (parserOptions: Readonly<Record<string, unknown>>): FlatConfigBlock => ({
  languageOptions: { parserOptions },
})

/** One entry of a flat-config `files` list: a glob, or a function ESLint calls with a file's absolute path. */
export type FileMatcher = string | ((filePath: string) => boolean)

/**
 * The files a project's JavaScript allowlist admits, as a `files` matcher.
 *
 * The conventions gate lets an allowlisted file be JavaScript, so the same list decides which files are
 * linted as JavaScript; otherwise the type-aware parser, which knows only the TypeScript project, fails
 * on every file the allowlist admits. ESLint passes the absolute path, and the member's own patterns are
 * written relative to the member, the directory ESLint runs in.
 * @param allowlist the javascriptAllowlist patterns of the member.
 * @param memberDirectory the directory the patterns are relative to.
 * @returns a matcher that is true for an allowlisted file.
 */
export const allowlistedJavaScript =
  (allowlist: readonly RolePattern[], memberDirectory: string): ((filePath: string) => boolean) =>
  (filePath: string): boolean =>
    hasExtension(filePath, JAVASCRIPT_EXTENSIONS) &&
    matchesRole(path.relative(memberDirectory, filePath).split(path.sep).join('/'), allowlist)

/**
 * The same contract, applied to a file that is JavaScript rather than TypeScript.
 *
 * A check a repository implements itself is source code of that repository, so the programs that
 * implement one are held to the code rules like anything else - and a build script or a runtime shim
 * cannot be TypeScript, because the tool that loads it reads it as JavaScript. The rule list is not
 * restated here: it is the same object, minus the four rules that ask for syntax a JavaScript file
 * cannot carry, and with the bare-number ban expressed through the base rule because the typed variant
 * reads type information such a file does not have. The allowlist it reads is the same one.
 * @param files the glob patterns and matchers this block governs.
 * @returns a flat-config block.
 */
export const javascriptBlock = (files: readonly FileMatcher[]): FlatConfigBlock => ({
  files,
  plugins: { functional },
  extends: [tseslint.configs.disableTypeChecked],
  // Declared rather than inferred. `no-undef` is off for every TypeScript file here because the
  // compiler decides that question; on a JavaScript file the rule is live, and it has to be told which
  // names the runtime supplies. These programs run on node without a CommonJS wrapper.
  languageOptions: { globals: globals.nodeBuiltin, parser: javaScriptParser() },
  rules: {
    ...guidelineRules,
    'functional/no-let': 'error',
    'functional/immutable-data': immutableData([]),
    // Re-applied AFTER the rule list above. `extends` places the disabling block BEFORE the block's own
    // rules. JavaScript gets inferred types for mutation analysis, while the checks that demand
    // authored TypeScript types remain disabled.
    ...tseslint.configs.disableTypeChecked.rules,
    // A JavaScript file has nowhere to write a return type, a parameter type, or a variable annotation.
    '@typescript-eslint/explicit-function-return-type': 'off',
    '@typescript-eslint/explicit-module-boundary-types': 'off',
    '@typescript-eslint/typedef': 'off',
    // The typed variant understands enums and type indexes, which is why it is the one TypeScript reads;
    // here there are none, and the base rule expresses the same allowlist.
    '@typescript-eslint/no-magic-numbers': 'off',
    'no-magic-numbers': [
      'error',
      {
        ignore: SMALL_WHOLE_NUMBERS,
        ignoreDefaultValues: true,
        ignoreClassFieldInitialValues: true,
        enforceConst: true,
        detectObjects: false,
      },
    ],
  },
})

// The verdict a program returns, which is the process rather than the program's own data.
//
// Assigning it is the ONLY spelling of that verdict this config leaves legal: `unicorn/no-process-exit`
// arrives on by preset, so `process.exit()` is banned too, and with no carve-out here a Node entry point
// cannot report a non-zero exit at all. Every governed `scripts/` therefore paid a suppression for the
// one line it exists to end on - a harness package's own `bin.ts` among them, which is how this was found.
const PROCESS_VERDICT: string = 'process.exitCode'

// The environment, exempt in the setup file alone, because configuring the process before any spec reads
// it is that file's whole job.
//
// The harness once exempted its OWN setup file from this rule and shipped no equivalent, while closing every
// sanctioned alternative a project had: `vi.stubEnv` is banned outright by `NO_MOCK_PROPERTIES`, the
// Vitest config must be a bare re-export so `test.env` cannot be added, and the `tests` gate runs the
// runner directly rather than through a package script that could carry the assignment. A rule that
// reports the only remaining door is aimed at the wrong thing.
const PROCESS_ENVIRONMENT: string = 'process.env.*'

// The global object, exempt in the setup file alone, so a project can supply an API its test runtime
// does not implement.
//
// The harness MANDATES jsdom for `tests/component/**` - the suite table in `vitest.ts` is not a project's
// to change - and jsdom implements no `matchMedia`, no `ResizeObserver`, no `IntersectionObserver`. A
// component that reads one cannot be rendered until something supplies it, and every way of supplying
// it was closed: `vi.stubGlobal` by `NO_MOCK_PROPERTIES`, `test.environmentOptions` by the Vitest
// config having to be a bare re-export, and both spellings of an assignment by the rules below. The
// harness required an environment and then reported the only means of completing it.
//
// Written WITHOUT a trailing `.*`, which is the whole of the precision here rather than an oversight.
// An accessor pattern matches the path being written, and for `Object.defineProperty(globalThis, ...)`
// that path is the bare argument - so `globalThis` admits the call, while `globalThis.matchMedia = fn`
// keeps the path `globalThis.matchMedia`, matches nothing, and stays reported. That leaves exactly one
// legal spelling, and it is the one `unicorn/no-global-object-property-assignment` already demands: the
// two rules were pointing at each other, one banning the assignment and naming `defineProperty` as its
// fix, the other banning `defineProperty`. Same shape as the `void` marker, resolved the same way.
const RUNTIME_GLOBALS: string = 'globalThis'

// One constructor rather than an option object written at each site. A block that sets this rule REPLACES
// its options rather than adding to them, so the setup file's block has to restate the base carve-out to
// keep it - and restating it by hand is exactly how it would be dropped.
//
// An accessor pattern normalises computed access, so this covers `process.env['TZ']` as well as
// `process.env.TZ`, and neither reaches an unrelated `object.property`.
const immutableData = (accessors: readonly string[]): Linter.RuleEntry => [
  'error',
  { ignoreAccessorPattern: [PROCESS_VERDICT, ...accessors] },
]

/** No `let`, no in-place mutation. The caller supplies the files and the generated-role exemptions. */
export const immutabilityBlock = (files: readonly string[], ignores: readonly string[]): FlatConfigBlock => ({
  files,
  ignores,
  plugins: { functional },
  rules: {
    'functional/no-let': 'error',
    'functional/immutable-data': immutableData([]),
  },
})

/**
 * The setup file's role, which is to configure the process rather than to hold program logic.
 *
 * A block of its own rather than a whole-file entry in `immutabilityBlock`'s `ignores`, so the file is
 * still held to `no-let` and to every mutation that is not the environment. The harness's own exemption is
 * whole-file because installing a guard on `net.Socket.prototype` IS mutation of an existing object; a
 * consumer's setup file needs the environment and nothing more.
 */
export const processConfigBlock = (): FlatConfigBlock => ({
  files: [PROJECT_SETUP_FILE],
  // Mounted here rather than inherited. A setup file sits at the project ROOT, which the source globs of
  // the block above need not reach - this repository's own do not - and a rule whose plugin no matching
  // block defines makes ESLint reject the entire config. The plugin belongs in the block that states the
  // rules naming it, which is the same reason `eslint-library.ts` mounts the Vitest plugin where it does.
  plugins: { functional },
  rules: {
    'functional/immutable-data': immutableData([PROCESS_ENVIRONMENT, RUNTIME_GLOBALS]),
  },
})

/**
 * A spec's need to VARY the environment, which the setup file's carve-out does not cover.
 *
 * The block above admits `process.env` at `vitest.setup.ts`, which configures the process once, before
 * any spec reads it. That is not the same permission a spec needs: a branch taken only when a variable
 * is unset, and another taken only when it is set, cannot both be observed from a value fixed for the
 * whole run. Varying it per case was the missing half, and every mechanism for doing so was banned -
 * `vi.stubEnv` by the mock ban, `test.env` by the Vitest config having to be a bare re-export, and a
 * direct assignment by this rule. Three bans meeting over one need, while the coverage floor still
 * required the branch. Found by a consumer whose endpoint returns 503 with no API key configured, which
 * no legal test could reach.
 *
 * The exemption is the environment and nothing else, so `no-let` and every other in-place mutation still
 * apply to a spec - and it is `tests/**` in both shipped configs rather than the Vitest globs alone,
 * because two configs that disagree about one path are what `eslint-process-scope.spec.ts` exists to
 * catch.
 */
export const specEnvironmentBlock = (): FlatConfigBlock => ({
  files: ['tests/**'],
  // Mounted for the reason the block above states: a rule whose plugin no matching block defines makes
  // ESLint reject the entire config.
  plugins: { functional },
  rules: {
    'functional/immutable-data': immutableData([PROCESS_ENVIRONMENT]),
  },
})

/** The shared selectors, re-exported so a scoped block can spread rather than restate them. */
export { NO_INHERITANCE } from './eslint-guideline-rules.js'
export type { RestrictedProperty } from './eslint-mocks.js'
export type { RestrictedSyntax } from './eslint-security.js'
export {
  NO_FAST_CHECK_SEED,
  NO_LITERAL_ASSERTIONS,
  NO_NETWORK_GUARD_ESCAPE,
  NO_RECORDED_EXPECTATIONS,
  NO_TEST_ORDER_ESCAPE,
  NO_TEST_RETRY,
} from './eslint-test-rules.js'

/** CommonJS exports initialize the module interface; mutations of exported values remain governed. */
export const commonJavaScriptBlock = (allowlist: readonly RolePattern[], directory: string): FlatConfigBlock => ({
  files: [(file: string): boolean => file.endsWith('.cjs') && allowlistedJavaScript(allowlist, directory)(file)],
  languageOptions: { sourceType: 'commonjs', globals: globals.node },
  plugins: { functional },
  rules: { '@typescript-eslint/no-require-imports': 'off' },
})

/** Typed CommonJS modules use import-equals so imports retain their declared types. */
export const commonTypeScriptBlock = (): FlatConfigBlock => ({
  files: ['**/*.cts'],
  languageOptions: { sourceType: 'commonjs' },
  rules: { '@typescript-eslint/no-require-imports': ['error', { allowAsImport: true }] },
})

/** The shapes, the guideline rules and the test rule tables, re-exported where every configuration reaches the core. */
export { guidelineRules } from './eslint-guideline-rules.js'
export { NO_MOCK_PROPERTIES, NO_MOCK_SYNTAX } from './eslint-mocks.js'
export type { ESLintPlugin } from './eslint-test-rules.js'
export {
  testIdiomPlugins,
  testIdiomRules,
  testIntegrityRules,
  testOutcomeRules,
  testSuiteSyntaxRules,
  vitestPlugin,
} from './eslint-test-rules.js'
export type { Compose, FlatConfigBlock, RestrictedSyntaxSetting, RuleTable } from './eslint-types.js'
