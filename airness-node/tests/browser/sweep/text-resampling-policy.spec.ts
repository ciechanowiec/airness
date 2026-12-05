// How the rendering pass judges text drawn through a transform at rest: a transform within a hair of none, or a
// perspective with no tilt left in it, resamples the text and shows nothing else, while none, a translation and a
// transform large enough to see pass. Each element is stated as the computed values the page reads off it, in each
// spelling a browser computes: a `matrix()`, a `matrix3d()`, and the `rotate` and `scale` properties.
import { describe, expect, it } from 'vitest'
import { type TransformFacts, textResampledMessage } from '@/browser/sweep/text-resampling-policy'

const transformed = (fields: Partial<TransformFacts>): TransformFacts => ({
  index: 0,
  transform: 'none',
  rotate: 'none',
  scale: 'none',
  ...fields,
})

// `perspective(1000px) rotateX(0deg)`, as Chromium computes it: the perspective term alone.
const PERSPECTIVE_ONLY: string = 'matrix3d(1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, -0.001, 0, 0, 0, 1)'

// `perspective(1000px) rotateX(0.2deg)`, as Chromium computes it, a term in exponent notation.
const PERSPECTIVE_HAIR: string =
  'matrix3d(1, 0, 0, 0, 0, 0.999994, 0.00349065, -3.49065e-06, 0, -0.00349065, 0.999994, -0.000999994, 0, 0, 0, 1)'

// `perspective(1000px) rotateX(-20deg)`.
const PERSPECTIVE_TILT: string =
  'matrix3d(1, 0, 0, 0, 0, 0.939693, -0.34202, 0.00034202, 0, 0.34202, 0.939693, -0.000939693, 0, 0, 0, 1)'

// `translateZ(5px)`, which moves nothing on a flat screen without a perspective.
const DEPTH_ONLY: string = 'matrix3d(1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 5, 1)'

const messageOf = (fields: Partial<TransformFacts>): string | undefined =>
  textResampledMessage('div.card', transformed(fields))

describe('text drawn through a transform at rest', () => {
  it('fails a perspective with no tilt left in it, which still draws the text through a projection', () => {
    expect(messageOf({ transform: PERSPECTIVE_ONLY })).toBe(
      `div.card keeps transform: ${PERSPECTIVE_ONLY} at rest, which turns, scales or tips it by almost nothing yet ` +
        'draws its text through the transform, so the text is resampled and soft; once the motion ends, set the ' +
        'transform to none rather than to a value close to it',
    )
  })

  it('fails a tilt a hair short of level, as a matrix3d', () => {
    expect(messageOf({ transform: PERSPECTIVE_HAIR })).toContain(`keeps transform: ${PERSPECTIVE_HAIR} at rest`)
  })

  it('fails a scale a hair off one, as a matrix', () => {
    expect(messageOf({ transform: 'matrix(1.001, 0, 0, 1.001, 0, 0)' })).toContain(
      'keeps transform: matrix(1.001, 0, 0, 1.001, 0, 0) at rest',
    )
  })

  it('fails a turn a hair off none, as a matrix', () => {
    expect(messageOf({ transform: 'matrix(0.999986, 0.00523596, -0.00523596, 0.999986, 0, 0)' })).toContain(
      'keeps transform: matrix(0.999986, 0.00523596, -0.00523596, 0.999986, 0, 0) at rest',
    )
  })

  it('fails the scale property a hair off one, with one factor or with two', () => {
    expect(messageOf({ scale: '1.002' })).toContain('keeps scale: 1.002 at rest')
    expect(messageOf({ scale: '1 0.998' })).toContain('keeps scale: 1 0.998 at rest')
    expect(messageOf({ scale: '100.2%' })).toContain('keeps scale: 100.2% at rest')
  })

  it('fails the rotate property a hair off none, about the z axis, a named axis or an axis of three components', () => {
    expect(messageOf({ rotate: '0.3deg' })).toContain('keeps rotate: 0.3deg at rest')
    expect(messageOf({ rotate: 'x 0.3deg' })).toContain('keeps rotate: x 0.3deg at rest')
    expect(messageOf({ rotate: 'y 0.005rad' })).toContain('keeps rotate: y 0.005rad at rest')
    expect(messageOf({ rotate: '0 1 0 0.3deg' })).toContain('keeps rotate: 0 1 0 0.3deg at rest')
    expect(messageOf({ rotate: '0.001turn' })).toContain('keeps rotate: 0.001turn at rest')
  })

  it('names every property that takes part', () => {
    expect(messageOf({ transform: PERSPECTIVE_ONLY, scale: '1.001' })).toContain(
      `keeps transform: ${PERSPECTIVE_ONLY}; scale: 1.001 at rest`,
    )
  })

  it('fails what the properties compose to a hair off none, though each alone is visible', () => {
    expect(
      messageOf({ rotate: '5deg', transform: 'matrix(0.996637, -0.0819345, 0.0819345, 0.996637, 0, 0)' }),
    ).toContain('keeps transform: matrix(0.996637, -0.0819345, 0.0819345, 0.996637, 0, 0); rotate: 5deg at rest')
  })

  it('passes properties that cancel each other out', () => {
    expect(
      messageOf({ rotate: '5deg', transform: 'matrix(0.996195, -0.0871557, 0.0871557, 0.996195, 0, 0)' }),
    ).toBeUndefined()
  })

  it('passes no transform at all', () => {
    expect(messageOf({})).toBeUndefined()
  })

  it('passes a translation, a fractional one and one in depth included, which moves the text whole', () => {
    expect(messageOf({ transform: 'matrix(1, 0, 0, 1, 12.5, 3)' })).toBeUndefined()
    expect(messageOf({ transform: 'matrix(1, 0, 0, 1, -195.5, 0)' })).toBeUndefined()
    expect(messageOf({ transform: DEPTH_ONLY })).toBeUndefined()
  })

  it('passes a tilt, a turn and a scale large enough to see', () => {
    expect(messageOf({ transform: PERSPECTIVE_TILT })).toBeUndefined()
    expect(messageOf({ transform: 'matrix(0.8, 0, 0, 0.8, 0, 0)' })).toBeUndefined()
    expect(messageOf({ rotate: '-6deg' })).toBeUndefined()
    expect(messageOf({ rotate: 'x 12deg' })).toBeUndefined()
    expect(messageOf({ scale: '1.05' })).toBeUndefined()
  })

  it('passes a scale in depth alone, which changes nothing of a flat element', () => {
    expect(messageOf({ scale: '1 1 2' })).toBeUndefined()
  })

  it('fails a turn about an axis of no length as a turn about the z axis', () => {
    expect(messageOf({ rotate: '0 0 0 0.3deg' })).toContain('keeps rotate: 0 0 0 0.3deg at rest')
  })

  it('passes a value it cannot read as none, rather than guessing at it', () => {
    expect(messageOf({ transform: '', rotate: '', scale: '' })).toBeUndefined()
    expect(messageOf({ transform: 'matrix(1.001, 0, 0)' })).toBeUndefined()
    expect(messageOf({ transform: 'matrix3d(1.001, 0, 0, 0)' })).toBeUndefined()
    expect(messageOf({ transform: 'translate(2px)' })).toBeUndefined()
    expect(messageOf({ rotate: '0.3' })).toBeUndefined()
  })
})
