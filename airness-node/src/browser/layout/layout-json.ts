// The text a measurement travels from the page as, and the value it carries back. JSON cannot spell undefined, -0,
// NaN or the infinities, and a measurement holds them, so each travels as an object holding only a mark and comes
// back as it was: an undefined property stays a property, as Playwright's own serialisation keeps it. A value that is
// not plain data fails rather than arriving changed.
import { isArray } from '#src/json-shapes'

/** The one key of the object that carries a value JSON cannot spell. */
export const TEXT_MARK: string = '__airnessValue'

/** An object that carries a value JSON cannot spell. */
type Marked = Readonly<Record<typeof TEXT_MARK, string>>

// The value travels as the one element of an array, so that a value JSON cannot spell is restored by its holder
// there too. A value with a `toJSON` method, such as a date, has been turned into plain data before the replacer sees
// it, so the check below does not reach it: the measurement types hold no such value.
/**
 * Write a value as the text it travels as. It runs in the page, so it names nothing outside its parameters.
 * @param value plain data: primitives, arrays and plain objects.
 * @param mark the key of the object that carries a value JSON cannot spell, `TEXT_MARK`.
 * @returns the JSON text.
 */
export const textInPage = (value: unknown, mark: string): string => {
  const marked = (spelling: string): Readonly<Record<string, string>> => ({ [mark]: spelling })
  const numberOf = (item: number): unknown => {
    if (Object.is(item, -0)) {
      return marked('-0')
    }
    return Number.isFinite(item) ? item : marked(String(item))
  }
  // Why an object cannot travel as it is, or nothing when it can.
  const objectRefusalOf = (item: object): string | undefined => {
    const prototype: unknown = Object.getPrototypeOf(item)
    const plain: unknown = Object.getPrototypeOf({})
    if (prototype !== null && prototype !== plain) {
      return `a measurement holds a ${item.constructor.name}, which is not plain data`
    }
    return Object.hasOwn(item, mark)
      ? `a measurement holds an object keyed ${mark}, which would come back as the value it marks`
      : undefined
  }
  // Why a value cannot travel as it is, or nothing when it can.
  const refusalOf = (item: unknown): string | undefined => {
    const isCode: boolean = ['function', 'symbol', 'bigint'].includes(typeof item)
    if (isCode) {
      return `a measurement holds a ${typeof item}, which cannot travel as JSON`
    }
    return typeof item === 'object' && item !== null && !Array.isArray(item) ? objectRefusalOf(item) : undefined
  }
  const checked = (item: unknown): unknown => {
    const refusal: string | undefined = refusalOf(item)
    if (refusal !== undefined) {
      throw new TypeError(refusal)
    }
    return item
  }
  const replaced = (item: unknown): unknown => {
    if (item === undefined) {
      return marked('undefined')
    }
    return typeof item === 'number' ? numberOf(item) : checked(item)
  }
  return JSON.stringify([value], (_key: string, item: unknown): unknown => replaced(item))
}

const isMarked = (item: unknown): item is Marked =>
  typeof item === 'object' &&
  item !== null &&
  !Array.isArray(item) &&
  Object.keys(item).length === 1 &&
  typeof Reflect.get(item, TEXT_MARK) === 'string'

const markedValue = (marked: Marked): number | undefined =>
  marked[TEXT_MARK] === 'undefined' ? undefined : Number(marked[TEXT_MARK])

// `JSON.parse` revives the innermost values first, so each object or array restores the marked values it holds, by
// assignment: a reviver that answered undefined for a property would delete it.
const revive = (_key: string, value: unknown): unknown => {
  if (typeof value === 'object' && value !== null) {
    for (const key of Object.keys(value)) {
      const item: unknown = Reflect.get(value, key)
      if (isMarked(item)) {
        Reflect.set(value, key, markedValue(item))
      }
    }
  }
  return value
}

/**
 * The value a text carries, as it was written.
 * @param text what `textInPage` wrote.
 * @returns the value.
 */
export const valueOfText = (text: string): unknown => {
  const parsed: unknown = JSON.parse(text, revive)
  return isArray(parsed) ? parsed[0] : undefined
}
