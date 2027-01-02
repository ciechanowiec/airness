// A field the project opens to a stranger although the panel tells its editors the field is not for one.
//
// An entry of `publicAccess` names a field by its path, and a path such as `seo.title` says nothing of whom the field is
// for. Its label and its description do, because they are written for the editor who fills it in: `Title (for editors)`
// beside a public read is a note that left the panel. Only such a caption is read, so a field without one is still the
// project's to judge, and the coverage of each `.**` entry is still printed for that.
import { type AccessReport, coveredFields, dataBearingGrants, type Granted } from './access-boundary.js'
import { type ConfiguredField, type ConfiguredFields, PATH_SEPARATOR } from './configured-fields.js'
import type { DeclaredAccess } from './payload-settings.js'

// What a caption says of a field that is not for the public. The word `internal` counts as a mark of its own or before what
// an editor keeps for themselves: an internal link leads to a page of the same site, internal medicine is a subject, and
// notes to editors close a press release.
const INTERNAL_CAPTIONS: readonly RegExp[] = [
  /(?:^|[([:;,.\u{2013}\u{2014}-]\s*)internal\s*(?:$|[)\]:;,.!])/iu,
  /\binternal\s+(?:code|comment|description|id|identifier|info|information|label|memo|name)s?\b/iu,
  /\binternal\s+(?:note|only|remark|summary|text|title|use)s?\b/iu,
  /\bfor\s+internal\b/iu,
  /\b(?:kept|only|read|seen|shown|used|visible)\s+internally\b/iu,
  /\binternally\s+only\b/iu,
  /\b(?:for|(?:known|only|shown|visible)\s+to)\s+(?:(?:our|the|your)\s+)?editors?\b/iu,
  /\beditors?[\s-]+only\b/iu,
  /\bonly\s+(?:to\s+)?(?:the\s+)?editors?\b/iu,
]

const internalCaption = (field: ConfiguredField): string | undefined =>
  field.captions.find((caption: string): boolean =>
    INTERNAL_CAPTIONS.some((pattern: RegExp): boolean => pattern.test(caption)),
  )

const PLAIN: RegExp = /[\p{L}\p{N}_$]/u

// Whether a text holds a name that is no part of a longer word, nor the end of a longer path.
const containsName = (text: string, name: string): boolean => {
  const at: number = text.indexOf(name)
  return (
    at !== -1 &&
    (!(
      PLAIN.test(text.charAt(at - 1)) ||
      text.charAt(at - 1) === PATH_SEPARATOR ||
      PLAIN.test(text.charAt(at + name.length))
    ) ||
      containsName(text.slice(at + 1), name))
  )
}

const ownName = (path: string): string => path.slice(path.lastIndexOf(PATH_SEPARATOR) + 1)

// A reason names a field by its path, or by its own name where no other field the entry covers has the same: a reason
// that speaks of the title of a page says nothing of the `title` in `seo`.
const isNamedIn = (reason: string, path: string, covered: readonly string[]): boolean =>
  containsName(reason, path) ||
  (covered.filter((other: string): boolean => ownName(other) === ownName(path)).length === 1 &&
    containsName(reason, ownName(path)))

/**
 * The fields the entries open to a stranger whose label or description says they are internal or for editors, but for
 * those the reason of the entry names, since a reason that names the field was written knowing it.
 * @param report the body of `/api/access` for a stranger.
 * @param declared the entries of `publicAccess`.
 * @param configured the fields of the built configuration, from `configuredFieldsIn`.
 * @returns one finding per entry and field, in declaration order.
 */
export const internalDeclarations = (
  report: AccessReport,
  declared: readonly DeclaredAccess[],
  configured: ConfiguredFields,
): readonly string[] => {
  const grants: readonly Granted[] = dataBearingGrants(report, configured)
  return declared.flatMap((entry: DeclaredAccess): readonly string[] =>
    coveredFields(grants, entry)
      .filter(
        (path: string, _index: number, covered: readonly string[]): boolean => !isNamedIn(entry.reason, path, covered),
      )
      .flatMap((path: string): readonly string[] => {
        const captions: readonly string[] = (configured[entry.entity] ?? [])
          .filter((field: ConfiguredField): boolean => field.path === path)
          .flatMap((field: ConfiguredField): readonly string[] => {
            const caption: string | undefined = internalCaption(field)
            return caption === undefined ? [] : [caption]
          })
        return captions
          .slice(0, 1)
          .map(
            (caption: string): string =>
              `publicAccess entry "${entry.entity}.${entry.operation}" opens the field "${path}", which the admin ` +
              `panel describes as "${caption}"`,
          )
      }),
  )
}
