// What each `.**` entry of the access declarations covers, for a reader to check. Such an entry also covers a field
// added beneath it later, and no check can tell a field meant for editors from one meant for everybody unless its label or
// description says so.
import {
  type AccessReport,
  coveredFields,
  dataBearingGrants,
  type Granted,
  isSubtreeDeclaration,
} from './access-boundary.js'
import { type ConfiguredFields, PATH_SEPARATOR } from './configured-fields.js'
import type { AccessList, DeclaredAccess } from './payload-settings.js'

/** The fields beneath one field, by name. */
interface FieldTree {
  readonly [name: string]: FieldTree
}

/** Group paths by their first name, so the fields of one group, array or block stand together. */
const treeOf = (paths: readonly (readonly string[])[]): FieldTree => {
  const names: readonly string[] = [...new Set(paths.flatMap((path: readonly string[]): string[] => path.slice(0, 1)))]
  return Object.fromEntries(
    names.map((name: string): readonly [string, FieldTree] => [
      name,
      treeOf(
        paths
          .filter((path: readonly string[]): boolean => path[0] === name)
          .map((path: readonly string[]): readonly string[] => path.slice(1)),
      ),
    ]),
  )
}

/** Write a tree on one line: `hero.{title, image.alt}`. */
const written = (tree: FieldTree): string => {
  const names: readonly string[] = Object.entries(tree).map(([name, beneath]: readonly [string, FieldTree]): string =>
    Object.keys(beneath).length === 0 ? name : `${name}${PATH_SEPARATOR}${written(beneath)}`,
  )
  return names.length === 1 ? names.join('') : `{${names.join(', ')}}`
}

/**
 * The granted fields each `.**` entry of one list covers, one line per entry. It judges nothing: whether a field
 * among them is meant for the caller is the project's decision.
 * @param report the body of `/api/access` for the caller.
 * @param declared the entries of the list.
 * @param configured the fields of the built configuration, from `configuredFieldsIn`.
 * @param list the list the entries stand in, which a line names.
 * @returns one line per entry that covers a granted field, in declaration order.
 */
export const subtreeCoverage = (
  report: AccessReport,
  declared: readonly DeclaredAccess[],
  configured: ConfiguredFields,
  list: AccessList,
): readonly string[] => {
  const grants: readonly Granted[] = dataBearingGrants(report, configured)
  return declared.flatMap((entry: DeclaredAccess): readonly string[] =>
    (entry.fields ?? [])
      .filter((field: string): boolean => isSubtreeDeclaration(field))
      .flatMap((field: string): readonly string[] => {
        const covered: readonly string[] = coveredFields(grants, { ...entry, fields: [field] })
        const tree: string = written(treeOf(covered.map((path: string): string[] => path.split(PATH_SEPARATOR))))
        return covered.length === 0
          ? []
          : [`${list} entry "${entry.entity}.${entry.operation}.${field}" covers the granted ${tree}`]
      }),
  )
}
