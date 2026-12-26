// The rules that carry the governing standard into every TypeScript file a governed project lints: the caps, the
// explicitness rules, the bans and the mock ban. eslint-core.ts mounts them and derives the JavaScript block from
// them; the spec blocks of eslint-test-rules.ts add the test idiom beside them.

import { LOCALE_RESTRICTIONS } from './eslint-locale.js'
import { NO_MOCK_PROPERTIES, NO_MOCK_SYNTAX, NO_MOCKS_MESSAGE } from './eslint-mocks.js'
import { SECURITY_RESTRICTIONS } from './eslint-security.js'
import { TIME_ZONE_RESTRICTIONS } from './eslint-time-zone.js'
import type { RestrictedSyntaxSetting, RuleTable } from './eslint-types.js'

const COMPLEXITY_MAX: number = 8
const MAX_PARAMS: number = 4
const MAX_DEPTH: number = 3
const MAX_LINES_PER_FILE: number = 500
export const MAX_LINES_PER_FUNCTION: number = 50
const MIN_NAME_LENGTH: number = 2
// The small whole numbers the governing standard excepts from its ban on bare numbers.
export const SMALL_WHOLE_NUMBERS: readonly number[] = [-1, 0, 1]

// The third-party mocking libraries, banned build-wide beside Vitest's own entry points.
const MOCKING_PACKAGES: readonly string[] = [
  'sinon',
  'testdouble',
  'jest-mock',
  '@jest/globals',
  'proxyquire',
  'nock',
  'msw',
]

// No simulated web layer. A test-only imitation of a framework's request handling answers a request
// without the server, the serialization and the error handling a real one passes through, so a test
// written against it proves the handler ran rather than that the endpoint works.
//
// What is NOT listed here matters as much as what is. The framework's OWN request pipeline - the code a
// live request actually runs, reached in process - is a real component as the governing standard defines one,
// and driving an endpoint through it is the intended way to assert on a real response. `supertest` is
// absent for the same kind of reason: it binds a real ephemeral port, which is exactly what the rule
// asks for. And like the mock ban above, this names the cases it knows; a hand-rolled imitation is
// still a violation that an inspection decides.
const WEB_SIMULATION_MESSAGE: string =
  'No simulated web layer. Drive the endpoint through the real request pipeline, or a real server ' +
  'on a local port, instead (see AGENTS.md).'
const WEB_SIMULATION_PACKAGES: readonly string[] = ['node-mocks-http', 'light-my-request']

// Collection/global/field/block configs are declarative wiring: importing one already satisfies its
// coverage, so a function inlined there has no unit-test seam and can sit untested. This rule bans
// inline functions in those files, forcing extraction into the unit-tested src/access and src/lib
// modules, then reference by name. Identifier references (`read: anyone`) pass; inline functions do not.
// A flat-config block that sets `no-restricted-syntax` REPLACES the setting rather than adding to it, so
// a scoped block would silently drop these. Spread into every such array instead of restating them.
const INHERITANCE_MESSAGE: string =
  'Add behavior by composing objects, not by inheriting. Inherit only from a base the ' +
  'language or a dependency requires.'
// The mock ban lives in `eslint-mocks.ts` as ENTRIES rather than as a finished rule setting, for the
// reason the comment above `NO_INHERITANCE` gives: a scoped block that sets `no-restricted-properties`
// REPLACES this rather than adding to it. `eslint.js` set that key for `src/**` to the process.env rule
// alone, which switched the build-wide mock ban off across a project's whole source tree without a word
// anywhere saying so. Its syntax half rides in every `no-restricted-syntax` setting the same way.

export const NO_INHERITANCE: RestrictedSyntaxSetting = [
  'error',
  {
    selector: 'ClassDeclaration[superClass]:not([superClass.name="Error"])',
    message: INHERITANCE_MESSAGE,
  },
  {
    selector: 'ClassExpression[superClass]:not([superClass.name="Error"])',
    message: INHERITANCE_MESSAGE,
  },
]

/** The maximum-explicit rule set: the caps, the explicitness rules, the bans, the mock ban. */
export const guidelineRules: RuleTable = {
  // Explicitness - types must be written, not just inferred at boundaries.
  '@typescript-eslint/explicit-function-return-type': 'error',
  '@typescript-eslint/explicit-module-boundary-types': 'error',
  // Require an explicit type annotation on every `const`/`let` (not just boundaries), so the
  // declared type is written rather than left to inference. Arrow-function consts are exempt -
  // their signature is already covered by explicit-function-return-type.
  '@typescript-eslint/typedef': ['error', { variableDeclaration: true, variableDeclarationIgnoreFunction: true }],
  // Generic construction must preserve the variable annotation required above, including after fixes.
  '@typescript-eslint/consistent-generic-constructors': ['error', 'type-annotation'],
  // Conflicts with the explicit philosophy: typedef requires annotations, this rule would strip
  // the "trivially inferable" ones (e.g. `const x: string = '...'`). We want them written.
  '@typescript-eslint/no-inferrable-types': 'off',
  // The same conflict, one type narrower, and unsatisfiable rather than merely contrary. For a
  // constant that must carry a string LITERAL type - a discriminant, or a key a typed API indexes by -
  // all three spellings are rejected: `const X: 'a' = 'a'` by this rule, `const X = 'a' as const` and
  // `const X = 'a'` by typedef. There is no legal declaration left, so this one gives way. It arrives
  // from the typescript-eslint preset rather than from this table, which is why it outlived the audit
  // that turned off the rule above.
  '@typescript-eslint/prefer-as-const': 'off',
  '@typescript-eslint/no-non-null-assertion': 'error',
  // The rule that WRITES what the line above forbids, which is why it sits here rather than anywhere
  // else. `non-nullable-type-assertion-style` arrives from `stylisticTypeChecked` and mandates `x!`
  // wherever `x as T` only strips null or undefined; Biome refuses `!` outright, explicitly through
  // `noNonNullAssertion` in `biome-core.json` and again through `noNonNullAssertedOptionalChain` in the
  // recommended preset it enables.
  //
  // The two meet inside a single `airness-node format`, which runs Biome and then the ESLint fixers: the
  // fixer rewrites the cast to `x!`, and the next `verify` fails on the character the harness itself
  // just wrote. Nothing the author typed was wrong, no third spelling satisfies both tools, and the
  // suggested repair the developer is left holding is a suppression.
  //
  // This one yields, in the direction the harness already settles a style disagreement: the formatter
  // casts the deciding vote, so one tool owns the question and the other defers. Nothing is lost by
  // it - the ban on `!` is unchanged and now belongs to Biome alone, and the cast the rule wanted to
  // shorten remains legal, explicit, and type-checked.
  '@typescript-eslint/non-nullable-type-assertion-style': 'off',
  '@typescript-eslint/strict-boolean-expressions': 'error',
  '@typescript-eslint/switch-exhaustiveness-check': 'error',
  '@typescript-eslint/no-unnecessary-condition': 'error',
  // Defect patterns - bugs the type-checker can prove.
  '@typescript-eslint/no-floating-promises': 'error',
  // The rule above accepts exactly four spellings of a deliberately-discarded promise, and three of
  // them are unavailable in the shape that most often needs one: an async function handed to a
  // SYNCHRONOUS Node callback, which is every `net`/`http` connection listener, `process.on`, and
  // `setInterval`. `await` is impossible in a synchronous callback; `.catch()` and
  // `.then(undefined, fn)` are both reported by `unicorn/prefer-await`, which arrives on by preset.
  // That leaves `void`, which `no-floating-promises` names in its own error text as the marker to
  // use - and Biome's `noVoid` banned it, so a governed project had NO legal spelling at all.
  // `airness-node format` drove a project into the wall rather than around it: ESLint's autofix inserts
  // `void`, and the next Biome pass rejected what it had just written.
  //
  // So `noVoid` is gone from `biome-core.json` and the ban is stated here instead, where it can carry
  // the one exemption that resolves the contradiction. `allowAsStatement` permits `void promise()`
  // standing alone as a statement - the discard position, and the only one the other rule mandates -
  // while `void 0` as an EXPRESSION stays banned, which is the obfuscation both tools were aimed at.
  // A whole rule was not turned off; a rule was narrowed to what it meant, in the tool that can say so.
  'no-void': ['error', { allowAsStatement: true }],
  '@typescript-eslint/no-misused-promises': 'error',
  '@typescript-eslint/default-param-last': 'error',
  // Arithmetic and comparison on an `any`, which the compiler lets through whatever the value turns out to be.
  '@typescript-eslint/no-unsafe-operand': 'error',
  // A function whose result is discarded: one that returns a value where the caller expects none loses that value,
  // and one that returns a promise there loses its rejection.
  '@typescript-eslint/strict-void-return': 'error',
  // An assertion to a narrower type is a claim the compiler does not check. A type guard makes the same claim and
  // tests it. The specs are exempt in testIdiomRules, where a fixture stands in for part of a type on purpose.
  '@typescript-eslint/no-unsafe-type-assertion': 'error',
  // An inner name that hides an outer one reads as the outer one.
  '@typescript-eslint/no-shadow': 'error',
  // A loop that cannot run twice, and a condition nothing in the loop changes, which ends at once or never.
  'no-unreachable-loop': 'error',
  'no-unmodified-loop-condition': 'error',
  '@typescript-eslint/require-array-sort-compare': ['error', { ignoreStringArrays: true }],
  // Ban calls into APIs marked `@deprecated` - yours or a framework's (Next/React or a CMS). The
  // type-checker reads the JSDoc tag and fails the build at the call site, so deprecated usage is
  // caught statically rather than at runtime. (AI models especially reach for deprecated APIs from
  // stale training data; this stops that at the gate.)
  '@typescript-eslint/no-deprecated': 'error',
  // Naming - ban the "plumbing" type-name suffixes (`Service`/`Manager`/`Handler`/`Provider`/
  // `Util`): a type is a noun of the domain, or the operation belongs to the domain type that owns
  // it (mask on `MaskedToken`, not a `TokenMasker`). Scoped to type declarations, so a domain
  // property like `packageManager` or a framework import like `NextIntlClientProvider` is untouched.
  '@typescript-eslint/naming-convention': [
    'error',
    {
      selector: ['class', 'interface', 'typeAlias', 'enum'],
      format: null,
      custom: { regex: '(Service|Manager|Handler|Provider|Util)$', match: false },
    },
  ],

  // Suppressions must be deliberate: every eslint-disable needs a reason, and dead ones fail.
  '@eslint-community/eslint-comments/require-description': ['error', { ignore: [] }],
  '@eslint-community/eslint-comments/no-unused-disable': 'error',

  // Complexity caps - keep every unit small, flat and testable.
  complexity: ['error', COMPLEXITY_MAX],
  'sonarjs/cognitive-complexity': ['error', COMPLEXITY_MAX],
  'max-params': ['error', MAX_PARAMS],
  'max-depth': ['error', MAX_DEPTH],
  // The guideline counts a line as a physical line of the file, blank and comment lines included, as the Java
  // checks count it.
  'max-lines': ['error', { max: MAX_LINES_PER_FILE, skipBlankLines: false, skipComments: false }],
  'max-lines-per-function': ['error', { max: MAX_LINES_PER_FUNCTION, skipBlankLines: false, skipComments: false }],

  // Bare numbers. The governing standard bans a number without a name that says what it means,
  // and excepts "small whole numbers, such as 0 and 1". -1 earns its place beside them as the
  // indexOf/findIndex sentinel, which marks an absent position rather than a quantity.
  // The @typescript-eslint variant, not the base rule: only it understands enums, numeric literal
  // types, and type indexes, all of which a framework project has. Biome's noMagicNumbers is
  // deliberately NOT enabled alongside it - that rule has no allowlist option, so it cannot express
  // the carve-out the standard grants, and it would double-report every finding across two gates.
  '@typescript-eslint/no-magic-numbers': [
    'error',
    {
      ignore: SMALL_WHOLE_NUMBERS,
      ignoreDefaultValues: true,
      ignoreClassFieldInitialValues: true,
      ignoreEnums: true,
      ignoreNumericLiteralTypes: true,
      ignoreReadonlyClassProperties: true,
      enforceConst: true,
      detectObjects: false,
    },
  ],

  // One-character names. `maskedToken` says what `m` hides. `_` is exempt because it is the
  // placeholder the language reserves for an unused value, which TypeScript's noUnusedParameters
  // already honours. Object properties are exempt because a key is frequently an external API's
  // vocabulary rather than a name anyone chose.
  'id-length': ['error', { min: MIN_NAME_LENGTH, properties: 'never', exceptions: ['_'] }],

  // The two deferred-work markers this rule's own options name are banned outright, and the unicorn
  // rule disabled beneath it arrives ON from the recommended preset and contradicts that: its whole
  // premise is that such a marker is acceptable once it carries an expiry date. The ban has no such
  // exception, so that rule is turned off rather than left to license what this one forbids.
  //
  // Neither marker, and neither is the disabled rule's name, is spelled in this comment. `location:
  // 'anywhere'` scans comment text, so a comment explaining the ban would otherwise report itself -
  // the same self-reference `banned-typography.ts` answers by naming characters as code points.
  'no-warning-comments': ['error', { terms: ['todo', 'fixme'], location: 'anywhere' }],
  'unicorn/expiring-todo-comments': 'off',

  // Composition over inheritance. A type inherits only from a base the language or a dependency
  // requires, and the error base is the one such base that appears in ordinary code. Beside it, the
  // output-boundary restrictions and date formatting that names its time zone.
  'no-restricted-syntax': [
    ...NO_INHERITANCE,
    ...SECURITY_RESTRICTIONS,
    ...TIME_ZONE_RESTRICTIONS,
    ...LOCALE_RESTRICTIONS,
    ...NO_MOCK_SYNTAX,
  ],

  // Control-flow clarity.
  eqeqeq: ['error', 'always'],
  curly: ['error', 'all'],
  'default-case': 'error',
  'no-else-return': ['error', { allowElseIf: false }],

  // Unicorn tuned for the reality of the frameworks a project builds on.
  'unicorn/prevent-abbreviations': 'off', // req/params/props/config are intentional here.
  // The typography check bans characters such as the right single quotation mark and the en dash from source
  // files, so authored text can only escape them. This rule reports each escape and asks for a constant, which
  // turns a readable sentence into a chain of names.
  'unicorn/no-magic-escape-sequences': 'off',
  // Calls `row?.group === selected` always false when both sides may hold the same string, although
  // `prefer-optional-chain` demands that very spelling of a nullable comparison. TypeScript reports a comparison
  // of types that do not overlap (TS2367).
  'sonarjs/different-types-comparison': 'off',
  // Keep the sibling name-replacements rule ON (it catches genuine abbreviations like refs/dev), but
  // exempt the words the frameworks mandate verbatim: `params` (the Next.js App Router route prop and
  // its `generateStaticParams` export) and `req`/`doc` (the fixed hook/endpoint argument names of a CMS -
  // every hook, access function, and endpoint handler of one receives `req`, and change/read hooks
  // receive `doc`). `repository` is exempt for the same kind of reason one layer up: it is the domain
  // term the scope model is built from - a repository holds members, and a rule is repository-scope or
  // package-scope - so every comment, type name and finding string says it. Shortening the identifiers
  // to `repo` would leave the code disagreeing with the prose that explains it.
  // `: false` removes only those replacements; every other abbreviation is still reported.
  'unicorn/name-replacements': [
    'error',
    { replacements: { params: false, req: false, doc: false, repository: false } },
  ],
  // A predicate named as a third-person verb - `matchesAny`, `reachesThreshold`, `declaresKey` -
  // already says plainly what it does, which is what the naming rule asks for. Rewriting those as
  // `isMatchingAny` would make them read worse, so the verb forms are allowed alongside the default
  // prefixes. Every other boolean still has to announce itself as one.
  'unicorn/consistent-boolean-name': [
    'error',
    {
      prefixes: {
        // React mandates it. A hook MUST begin with `use` or React's own rules of hooks do not apply to
        // it, so a boolean-returning hook cannot be renamed to satisfy this rule - the only move left
        // was a suppression on every such hook, spending a project's ceiling on a decision React made.
        use: true,
        matches: true,
        reaches: true,
        opens: true,
        declares: true,
        ends: true,
        exists: true,
        contains: true,
        starts: true,
        carries: true,
        covers: true,
      },
    },
  ],
  // These three propose methods that the declared `lib` target does not carry: Iterator#toArray,
  // Array#toSorted, and Set#union are all newer than the platform this contract compiles against. Their
  // autofixes produce code that does not compile, which is worse than the pattern they replace. None of
  // them carries a rule of the governing standard - they are style preferences about newer syntax.
  // `reduce` is how a fold is written without a mutable accumulator, which is precisely what the
  // immutability rule above requires. Banning it would leave no way to satisfy both, and the governing
  // standard says nothing about which array method expresses a fold.
  // Omitting a key by destructuring binds a name precisely so it can be dropped; that binding is
  // deliberately unused and is the idiomatic alternative to `delete`, which mutates.
  '@typescript-eslint/no-unused-vars': [
    'error',
    {
      ignoreRestSiblings: true,
      varsIgnorePattern: '^_',
      argsIgnorePattern: '^_',
      caughtErrorsIgnorePattern: '^_',
    },
  ],
  'sonarjs/no-unused-vars': 'off', // the typed rule above decides this, with the project's options.
  // SonarJS owns ignored built-in results with type information; Unicorn overlaps on array methods.
  'unicorn/no-unused-builtin-method-return': 'off',
  // A local function with only known callers owns a conversion every caller repeats.
  'unicorn/no-repeated-call-wrappers': 'error',
  // Kept from the recommended set unicorn 80 removed it from. An async finally callback that rejects replaces the
  // outcome of the promise it was meant only to clean up after; cleanup that handles its own errors awaits it in a
  // try block instead.
  'unicorn/no-async-promise-finally': 'error',
  // A caught error rethrown under a changed message loses the message it was thrown with; a new error with the caught
  // one as its cause keeps both. Outside unicorn's recommended set.
  'unicorn/no-caught-error-message-rewrite': 'error',
  // Explicit arguments document behavior even when they match today's dependency defaults.
  'unicorn/no-unnecessary-default-arguments': 'off',
  // The harness exists to invoke analyzers, and it invokes them by name so the project's own installed
  // version is the one that runs. Resolving each to an absolute path would pin the harness to one
  // layout and defeat that. The governing standard says nothing about PATH.
  'sonarjs/no-os-command-from-path': 'off',
  'unicorn/no-array-reduce': 'off',
  'unicorn/prefer-iterator-to-array': 'off',
  // Iterator.zip is absent from Node 26 and the ES2022 library this contract compiles against.
  'unicorn/prefer-iterator-zip': 'off',
  'unicorn/no-array-sort': 'off',
  'unicorn/prefer-set-methods': 'off',
  'unicorn/no-null': 'off', // React and the frameworks above it use `null` deliberately.
  // Defaults handle undefined only; this syntax-only rule also proposes them for nullish fallbacks.
  'unicorn/prefer-default-parameters': 'off',
  'unicorn/no-keyword-prefix': 'off',
  // Reads any trailing parameter of a record type as an options object and asks every optional parameter before it
  // to move inside. An injected port after an optional context, and a helper taking two partial records, are both
  // reported, and folding one argument into the other changes what each one means rather than naming it.
  'unicorn/prefer-options-parameter': 'off',
  // A DIRECT contradiction rather than a preference. Biome's `useNumberNamespace` requires
  // `Number.NaN` and `Number.POSITIVE_INFINITY`; this rule requires the bare globals, so no source
  // text satisfies both linters and the only escapes are a suppression or contorting the code to
  // avoid the constant. Biome decides, for the reason it already decides formatting: the two must
  // never disagree about the same character, so one of them owns style and the other defers.
  'unicorn/prefer-global-number-constants': 'off',
  // The sibling contradiction, resolved the OTHER way, and the difference is worth the paragraph.
  //
  // Building a list by a sequential scan - each entry deciding what it becomes from what the previous
  // ones did - has four spellings, and this harness rejected all of them but one. `[...accumulator,
  // one]` inside a `reduce` is Biome's `noAccumulatingSpread`. `accumulator.concat([one])` is
  // `unicorn/prefer-spread`, which does not merely permit the spread form but MANDATES it over
  // `concat`. `collected.push(one)` is `functional/immutable-data`, and the mutable binding a loop
  // needs is `functional/no-let`. What survived was recursion, which is a poor thing to be steered
  // into: it trades the copying `noAccumulatingSpread` objects to for a hard stack-depth limit, so the
  // rule set was answering a performance question with a correctness cliff.
  //
  // The rule above says Biome decides when the two disagree. That rule is about STYLE - which spelling
  // of a constant, where both spellings do the same thing and the only cost of choosing wrongly is
  // inconsistency. This is not that. `noAccumulatingSpread` is a claim about algorithmic cost, and
  // this harness has already answered that question everywhere else: `functional/no-let` and
  // `functional/immutable-data` price immutability above copying, in every module, by design. A rule
  // penalising the immutable form is arguing with a decision the rule set already made - and
  // `unicorn/no-array-reduce` is off a few lines above precisely because `reduce` is the idiom that
  // decision leaves. So `noAccumulatingSpread` is gone from `biome-core.json`.
  //
  // The lists a governed project accumulates this way are a day's diary entries or a quote's line
  // items. The copying is real and is measured in microseconds; the stack limit is not.
  //
  // `prefer-spread` used to stay as the narrower cut, and it no longer does, for a reason that is not
  // about accumulation at all. See the entry that follows.
  // A THIRD contradiction, and the first one where the fixer is the thing that breaks the code.
  //
  // `unicorn/prefer-spread` mandates `[...value]` over `Array.from(value)` and over `value.split('')`,
  // and it is not type-aware, so it says that about a string too. `@typescript-eslint/no-misused-spread`
  // - from `strictTypeChecked`, and type-aware - bans spreading a string, because `...` iterates code
  // points and decomposes an emoji into its parts. Neither rule can see the other's case, and the
  // unicorn rule has no option to exclude a string.
  //
  // What makes this different from a disagreement is that they meet inside a single `eslint --fix`.
  // The fixer rewrites `Array.from(label)` to `[...label]`, and the same run then reports the text it
  // just wrote. `airness-node format` therefore hands a developer a file it authored and rejects, on a
  // line they did not write, with a message whose suggested repair is a suppression. A contradiction
  // a person can walk around by choosing a different spelling is one thing; one the harness walks
  // INTO on their behalf is another, and it is why this could not be left as guidance.
  //
  // `prefer-spread` yields, and the direction follows the accumulation paragraph above rather than the
  // `Number.NaN` rule before it. That one was about style, where the two spellings do the same thing
  // and only consistency is at stake. This is not: one rule is making a correctness claim about text a
  // CMS stores - a name, a title, an editor's paragraph - out of type information the other one does
  // not have. The uninformed rule does not get to overrule the informed one, and it certainly does not
  // get to do so through a fixer.
  //
  // WHAT THIS COSTS, stated plainly because it reopens a door another spec was built to hold shut.
  // `accumulator.concat([one])` is legal again, so the fold `immutable-accumulation.spec.ts` leaves
  // open is now one good spelling of a sequential scan rather than the only one. The other three doors
  // that spec names are unaffected: `functional/immutable-data` still rejects `push`,
  // `functional/no-let` still rejects the loop binding, and Biome still does not re-ban the fold. The
  // trade is a style guarantee for a correctness one, taken deliberately and in that direction.
  'unicorn/prefer-spread': 'off',
  // The same shape again, one layer down: two fixers that assume the browser's DOM.
  //
  // `prefer-dom-node-append` rewrites `parent.appendChild(child)` to `parent.append(child)` and
  // `prefer-dom-node-remove` rewrites `parent.removeChild(child)` to `child.remove()`. Both are correct
  // in a browser, where every node has both spellings, and neither rule is type-aware, so they say the
  // same about any object with a method of that name. A server application has one: an XML parser such as
  // `@xmldom/xmldom`, which a project reaches for to sanitise an uploaded SVG - the very thing the
  // upload rules ask of it - implements the older methods and not the newer ones. The fixer therefore
  // wrote `append` and `remove` into a file whose types have neither, and `airness-node format` handed the
  // project code the `types` gate then rejected. A React component loses nothing: the browser DOM
  // carries both spellings, and Biome's own rules still hold the markup.
  'unicorn/prefer-dom-node-append': 'off',
  'unicorn/prefer-dom-node-remove': 'off',
  // `dom-node-dataset` rewrites `element.setAttribute('data-pick', value)` to `element.dataset.pick = value`
  // and suggests the same dotted read for `getAttribute`. `DOMStringMap` is an index signature, and the shipped
  // `noPropertyAccessFromIndexSignature` refuses a dotted read of one, so `airness-node format` wrote code the
  // `types` gate then rejected. No option makes the fixer write `dataset['pick']`, the one form both accept,
  // so the attribute methods and the bracketed `dataset` read both stay legal.
  'unicorn/dom-node-dataset': 'off',
  // Two more fixers that write what another gate then rejects, so `airness-node format` left a project
  // failing on code it had just produced.
  //
  // `prefer-ternary` folds `if (allowed) { return true } return rule(user)` into
  // `allowed ? true : rule(user)`, which `prefer-logical-operator-over-ternary` reports and cannot fix.
  // The guard clause it started from is the clearer spelling of an access decision, and the logical
  // form stays required wherever a ternary is written by hand.
  //
  // `no-useless-concat` joins two literals once Biome has placed them on one line. Biome does that
  // whenever the halves fit, and then cannot break the joined template literal, so a string an author
  // split to stay inside the line cap became one line past it, which the `editorconfig` gate rejects.
  'unicorn/prefer-ternary': 'off',
  'unicorn/no-useless-concat': 'off',
  // New in unicorn 73. It would expand every concise one-line `/** ... */` export doc into a
  // three-line block, and would also rewrite the `GENERATED AUTOMATICALLY` /
  // `DO NOT MODIFY` headers a framework writes into the scaffolding it generates.
  'unicorn/single-line-block-comment-style': 'off',
  'unicorn/filename-case': ['error', { cases: { camelCase: true, pascalCase: true, kebabCase: true } }],

  // JSDoc: require a doc *block* on public helpers (below), but never the per-`@param root0`
  // ceremony that destructured arrow signatures produce. Keep the correctness checks on.
  'jsdoc/require-jsdoc': 'off',
  'jsdoc/require-param': 'off',
  'jsdoc/require-returns': 'off',
  // And require that a block which exists SAYS something. `require-jsdoc` asks only whether a block is
  // present, so `/**\n *\n */` satisfied it while documenting nothing - a check nothing could fail,
  // sitting under a rule whose whole purpose is a documenting comment. A consuming project shipped
  // exactly that stub on a hook and it survived every gate until the file was rewritten for other
  // reasons. This visits blocks that already exist rather than demanding new ones, so it closes the
  // hole without widening the set of symbols that must be documented.
  'jsdoc/require-description': 'error',

  // No mocks - ban the mocking entry points and libraries build-wide.
  'no-restricted-properties': ['error', ...NO_MOCK_PROPERTIES],
  // One setting carries both bans, because this key REPLACES rather than merges: a second
  // `no-restricted-imports` anywhere would drop whichever list it did not restate.
  'no-restricted-imports': [
    'error',
    {
      paths: [
        ...MOCKING_PACKAGES.map((name) => ({ name, message: NO_MOCKS_MESSAGE })),
        ...WEB_SIMULATION_PACKAGES.map((name) => ({ name, message: WEB_SIMULATION_MESSAGE })),
      ],
    },
  ],
}
