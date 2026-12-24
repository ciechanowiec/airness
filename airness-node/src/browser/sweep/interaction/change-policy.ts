// The verdicts on two changes a reader did not ask for or was not told of: a page a field loads as soon as it changes,
// and a view a link opens in place under the title of the one before.

/** The document a changed field asked for. */
export interface RequestedPage {
  readonly address: string
  /** Its `lang`, or empty where it states none or could not be read. */
  readonly language: string
}

const LANGUAGE: RegExp = /<html\b[^>]*\slang\s*=\s*["']?([\w-]+)/iu

/**
 * The language a document states.
 * @param html the document.
 * @returns the `lang` of its root element, or empty.
 */
export const languageOf = (html: string): string => LANGUAGE.exec(html)?.[1] ?? ''

const REDIRECT: number = 300
const CLIENT_ERROR: number = 400

/**
 * Where an answer sends its reader on, as long as that is the same site: a redirect may lead anywhere, and the sweep
 * asks nothing of anybody but the application.
 * @param address the address that answered.
 * @param status the status of the answer.
 * @param location its `Location`, if any.
 * @returns the address to ask next, or undefined where the answer is final or leads away.
 */
export const redirectWithin = (address: string, status: number, location: string | undefined): string | undefined => {
  if (location === undefined || status < REDIRECT || status >= CLIENT_ERROR || !URL.canParse(location, address)) {
    return undefined
  }
  const next: URL = new URL(location, address)
  return next.origin === new URL(address).origin ? next.href : undefined
}

/**
 * Whether a page a field loaded by itself is one its reader did not ask for. A list of languages that applies at once
 * is what readers know, so the same page in another language is not judged.
 * @param requested the document the field asked for, or undefined where it asked for none.
 * @param language the `lang` of the page the field stands on.
 * @returns true where the change is to be reported.
 */
export const isUnasked = (requested: RequestedPage | undefined, language: string): boolean =>
  requested !== undefined && (requested.language === '' || requested.language.toLowerCase() === language.toLowerCase())

/** The titles around a view a link opened in place. */
export interface ViewTitles {
  /** The title before the link was followed. */
  readonly before: string
  /** The title once the view had changed. */
  readonly after: string
  /** The title the same address has when it is loaded. */
  readonly loaded: string
}

/**
 * Whether a view kept the title of the one before it, although its address has another.
 * @param titles the titles.
 * @param titles.before the title before the link was followed.
 * @param titles.after the title once the view had changed.
 * @param titles.loaded the title the address has when it is loaded.
 * @returns true where the title is stale.
 */
export const isStale = ({ before, after, loaded }: ViewTitles): boolean => after === before && loaded !== after
