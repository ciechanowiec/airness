// What the rendering pass holds text that a transform draws to (rule `text-resampled`): a transform an element
// keeps at rest either does what it is there for, visibly, or is `none`. Everything that decides the verdict is
// here; the page reads the facts in `sweep-text-resampling`.
//
// WHY A TRANSFORM CLOSE TO NONE IS A DEFECT. A browser lays text out on the pixel grid and draws each glyph sharp
// to it. An element under a transform is drawn through that transform instead: its text is painted once and then
// mapped onto the screen, where a turn, a scale or a perspective that is not exactly none lands each glyph between
// pixels, and a composited element is resampled as a picture of itself, so its text turns soft. A motion that
// tips, turns or scales an element and eases it back level, as a scroll-linked reveal does, often ends a hair
// short of none, as `rotateX(-0.1deg)`, or keeps a perspective with no tilt left in it, as `perspective(1000px)
// rotateX(0)`, which still draws the element through a projection. A reader sees nothing of the transform itself,
// only the soft text. A turn, a scale or a tilt large enough to see is the author's intent and is left alone, and
// so is a translation, which moves the element whole without changing its shape.

/** The rule's name. */
export const TEXT_RESAMPLED_RULE: string = 'text-resampled'

/** What the page reads of an element that sets text and holds a transform at rest. */
export interface TransformFacts {
  /** The index the page marked the element with, which finds it again. */
  readonly index: number
  /** The computed `transform`: `none`, a `matrix()` or a `matrix3d()`. */
  readonly transform: string
  /** The computed `rotate`: `none`, an angle, or an axis and an angle. */
  readonly rotate: string
  /** The computed `scale`: `none`, or one to three factors. */
  readonly scale: string
}

// A 4x4 matrix as rows: x, y and depth, then the row a perspective sets. A point is a column it multiplies.
type Matrix = readonly (readonly number[])[]

/** Three components of a direction: x, y and depth. */
type Triple = readonly [number, number, number]

// The three spatial axes, x, y and depth, and the fourth row and column of a matrix, which follow them.
const AXES: number = 3
const SIDE: number = AXES + 1
const DEPTH: number = AXES - 1
const PERSPECTIVE_ROW: number = AXES
const POSITIONS: readonly number[] = Array.from(
  { length: SIDE },
  (_unused: unknown, position: number): number => position,
)

const identityTerm = (row: number, column: number): number => (row === column ? 1 : 0)

const IDENTITY: Matrix = POSITIONS.map((row: number): readonly number[] =>
  POSITIONS.map((column: number): number => identityTerm(row, column)),
)

// How far a shape term may lie from the identity's before the transform is visible: 1.5% of a scale, or a turn
// of about 0.86 degrees. Beyond it the transform is there to be seen.
const VISIBLE_TERM: number = 0.015

// Below this a term is the identity's: a computed value keeps six significant digits, so what cancels out leaves less.
const ZERO_TERM: number = 1e-5

const MATRIX: RegExp = /^matrix(3d)?\((.*)\)$/u

// The six terms of a 2D `matrix()`.
const PLANE_TERMS: number = 6

const DEGREES_PER_TURN: number = 360
const GRADIANS_PER_TURN: number = 400
const HALF_TURN_DEGREES: number = 180

const DEGREES_PER_UNIT: Readonly<Record<string, number>> = {
  deg: 1,
  grad: DEGREES_PER_TURN / GRADIANS_PER_TURN,
  rad: HALF_TURN_DEGREES / Math.PI,
  turn: DEGREES_PER_TURN,
}

const ANGLE: RegExp = /^([\d.e+-]+)(deg|grad|rad|turn)$/u

const PERCENT: number = 100

const Z_AXIS: Triple = [0, 0, 1]

const NAMED_AXES: Readonly<Record<string, Triple>> = {
  x: [1, 0, 0],
  y: [0, 1, 0],
  z: Z_AXIS,
}

const termOf = (matrix: Matrix, row: number, column: number): number => matrix[row]?.[column] ?? 0

/**
 * The product of two matrices, which applies `right` first and `left` after it.
 * @param left the matrix applied second.
 * @param right the matrix applied first.
 * @returns the composed matrix.
 */
const multiply = (left: Matrix, right: Matrix): Matrix =>
  POSITIONS.map((row: number): readonly number[] =>
    POSITIONS.map((column: number): number =>
      POSITIONS.reduce(
        (sum: number, inner: number): number => sum + termOf(left, row, inner) * termOf(right, inner, column),
        0,
      ),
    ),
  )

// The rows of a `matrix3d()`, whose terms CSS lists a column at a time.
const spatialRows = (terms: readonly number[]): Matrix =>
  POSITIONS.map((row: number): readonly number[] =>
    POSITIONS.map((column: number): number => terms[column * SIDE + row] ?? identityTerm(row, column)),
  )

// The rows of a `matrix(a, b, c, d, e, f)`, which maps x to `a x + c y + e` and y to `b x + d y + f`.
const planeRows = (terms: readonly number[]): Matrix => {
  const [scaleX, skewY, skewX, scaleY, moveX, moveY] = terms
  return [
    [scaleX ?? 1, skewX ?? 0, 0, moveX ?? 0],
    [skewY ?? 0, scaleY ?? 1, 0, moveY ?? 0],
    [0, 0, 1, 0],
    [0, 0, 0, 1],
  ]
}

const matrixOf = (transform: string): Matrix => {
  const [, spatial, values] = MATRIX.exec(transform.trim()) ?? []
  const terms: readonly number[] = (values ?? '').split(',').map(Number)
  if (spatial !== undefined && terms.length === SIDE * SIDE) {
    return spatialRows(terms)
  }
  return values !== undefined && terms.length === PLANE_TERMS ? planeRows(terms) : IDENTITY
}

const degreesOf = (angle: string): number => {
  const [, amount, unit] = ANGLE.exec(angle) ?? []
  return Number(amount ?? 0) * (DEGREES_PER_UNIT[unit ?? ''] ?? 0)
}

// The unit axis a computed `rotate` names before its angle: none for z, a named axis, or three components.
const axisOf = (words: readonly string[]): Triple => {
  if (words.length !== AXES) {
    return NAMED_AXES[words[0] ?? 'z'] ?? Z_AXIS
  }
  const [axisX = 0, axisY = 0, axisZ = 0] = words.map(Number)
  const length: number = Math.hypot(axisX, axisY, axisZ)
  return length === 0 ? Z_AXIS : [axisX / length, axisY / length, axisZ / length]
}

const isUnset = (words: readonly string[]): boolean => words[0] === 'none' || words[0] === ''

/**
 * The matrix of a computed `rotate`: a turn about the z axis, a named axis, or an axis of three components.
 * @param rotate the computed value.
 * @returns the matrix of the turn, as CSS `rotate3d()` defines it.
 */
const rotationOf = (rotate: string): Matrix => {
  const words: readonly string[] = rotate.trim().split(/\s+/u)
  if (isUnset(words)) {
    return IDENTITY
  }
  const [axisX, axisY, axisZ] = axisOf(words.slice(0, -1))
  const radians: number = (degreesOf(words.at(-1) ?? '') * Math.PI) / HALF_TURN_DEGREES
  const sine: number = Math.sin(radians)
  const turn: number = 1 - Math.cos(radians)
  return [
    [
      1 - turn * (axisY * axisY + axisZ * axisZ),
      turn * axisX * axisY - sine * axisZ,
      turn * axisX * axisZ + sine * axisY,
      0,
    ],
    [
      turn * axisX * axisY + sine * axisZ,
      1 - turn * (axisX * axisX + axisZ * axisZ),
      turn * axisY * axisZ - sine * axisX,
      0,
    ],
    [
      turn * axisX * axisZ - sine * axisY,
      turn * axisY * axisZ + sine * axisX,
      1 - turn * (axisX * axisX + axisY * axisY),
      0,
    ],
    [0, 0, 0, 1],
  ]
}

const factorOf = (word: string): number => (word.endsWith('%') ? Number(word.slice(0, -1)) / PERCENT : Number(word))

/**
 * The matrix of a computed `scale`: one factor scales both axes, two scale x and y, three add depth.
 * @param scale the computed value.
 * @returns the matrix of the scale.
 */
const scalingOf = (scale: string): Matrix => {
  const words: readonly string[] = scale.trim().split(/\s+/u)
  if (isUnset(words)) {
    return IDENTITY
  }
  const [alongX = 1, alongY = alongX, alongZ = 1] = words.map((word: string): number => factorOf(word))
  return [
    [alongX, 0, 0, 0],
    [0, alongY, 0, 0],
    [0, 0, alongZ, 0],
    [0, 0, 0, 1],
  ]
}

// The matrix an element is drawn through, apart from its translation, which never changes its shape: its `rotate`,
// then its `scale`, then its `transform`, in the order CSS applies them.
const shapeMatrixOf = (facts: TransformFacts): Matrix =>
  multiply(rotationOf(facts.rotate), multiply(scalingOf(facts.scale), matrixOf(facts.transform)))

const SPATIAL: readonly number[] = POSITIONS.slice(0, AXES)

// How far the terms that turn, scale or tip the element lie from the identity's, apart from the depth's own scale,
// which moves nothing of a flat element.
const shapeDeviationOf = (matrix: Matrix): number =>
  Math.max(
    ...SPATIAL.flatMap((row: number): readonly number[] =>
      SPATIAL.filter((column: number): boolean => row !== DEPTH || column !== DEPTH).map((column: number): number =>
        Math.abs(termOf(matrix, row, column) - identityTerm(row, column)),
      ),
    ),
  )

// Whether the row a perspective sets draws the element through a projection.
const hasPerspective = (matrix: Matrix): boolean =>
  SPATIAL.some((column: number): boolean => Math.abs(termOf(matrix, PERSPECTIVE_ROW, column)) > ZERO_TERM)

// Whether every term that turns, scales or tips the element lies within 1.5% of none, while the transform still
// turns, scales or tips it, or draws it through a perspective.
const isNearlyNone = (facts: TransformFacts): boolean => {
  const matrix: Matrix = shapeMatrixOf(facts)
  const deviation: number = shapeDeviationOf(matrix)
  return deviation <= VISIBLE_TERM && (deviation > ZERO_TERM || hasPerspective(matrix))
}

const UNSET_VALUES: ReadonlySet<string> = new Set<string>(['none', ''])

const spelledTransform = (facts: TransformFacts): string =>
  [
    ['transform', facts.transform],
    ['rotate', facts.rotate],
    ['scale', facts.scale],
  ]
    .filter(([, value = '']: readonly string[]): boolean => !UNSET_VALUES.has(value))
    .map(([name = '', value = '']: readonly string[]): string => `${name}: ${value}`)
    .join('; ')

/**
 * What is wrong with an element that sets text under a transform at rest (rule `text-resampled`).
 * @param label the element, as a finding names it.
 * @param facts what the page read of it.
 * @returns the message, or undefined when its transform is none, a translation or large enough to see.
 */
export const textResampledMessage = (label: string, facts: TransformFacts): string | undefined =>
  isNearlyNone(facts)
    ? `${label} keeps ${spelledTransform(facts)} at rest, which turns, scales or tips it by almost nothing yet ` +
      'draws its text through the transform, so the text is resampled and soft; once the motion ends, set the ' +
      'transform to none rather than to a value close to it'
    : undefined
