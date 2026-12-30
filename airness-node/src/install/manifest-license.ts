// The license a package.json states, in any of the forms npm has read.
import { asRecord, asText, isArray } from '#src/json-shapes'

/**
 * The license expression a manifest declares. `license` is an SPDX expression, or an object in an old manifest, and
 * `licenses` is the older list form.
 * @param manifest the parsed package.json.
 * @returns the expression, empty when the manifest declares none.
 */
export const licenseOf = (manifest: unknown): string => {
  const record: Record<string, unknown> = asRecord(manifest)
  const declared: unknown = record['license']
  if (typeof declared === 'string') {
    return declared
  }
  if (declared !== undefined) {
    return asText(asRecord(declared)['type'])
  }
  const licenses: unknown = record['licenses']
  return (isArray(licenses) ? licenses : [])
    .map((entry: unknown): string => asText(asRecord(entry)['type']))
    .filter((type: string): boolean => type.length > 0)
    .join(' OR ')
}
