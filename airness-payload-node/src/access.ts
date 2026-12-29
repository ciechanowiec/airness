// The facts the shipped access-boundary specification reads about the project it runs in: the permissions the
// project grants a stranger and every signed-in account on purpose, and the fields of its built
// configuration. The specification runs in a Playwright worker whose working directory is the member, so they are
// read from there. What the running application's answer means is decided in access-boundary.ts.
import path from 'node:path'
import { pathToFileURL } from 'node:url'
import { readKey } from '@airness/node/json-shapes'
import { readJson } from '@airness/node/project'
import { type ConfiguredFields, configuredFieldsIn } from './configured-fields.js'
import { payloadConfigPathOf } from './payload-defaults.js'
import { type AccessList, type DeclaredAccess, readPayloadSettings } from './payload-settings.js'

/**
 * The permissions the member declares in one list under `airnessPayload`.
 * @param list the list's name.
 * @returns the declared grants; none when the member declares none.
 */
export const declaredAccess = (list: AccessList): readonly DeclaredAccess[] => {
  const manifest: string = path.join(process.cwd(), 'package.json')
  return readPayloadSettings(readJson(manifest))[list]
}

/**
 * The fields of the member's built Payload configuration. One that cannot be read fails the specification, because
 * without it nothing names the fields beneath one a report collapsed, and an open one would pass unseen.
 * @returns the fields of each entity, keyed by slug.
 */
export const configuredFields = async (): Promise<ConfiguredFields> => {
  const root: string = process.cwd()
  const tsconfig: unknown = readJson(path.join(root, 'tsconfig.json'))
  const configModule: unknown = await import(pathToFileURL(path.join(root, payloadConfigPathOf(tsconfig))).href)
  // Awaited either way: `buildConfig` returns a promise, and a plain object is read the same.
  return configuredFieldsIn(await readKey(configModule, 'default'))
}
