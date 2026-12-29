// The Payload half of the source rules: the Local API used in a way that neither over-fetches nor skips access
// control, every collection and global deciding its access, and every schema change recorded as a migration.
// The language half, which holds in any package, is the node layer's source-rules gate.
import { existsSync, readdirSync } from 'node:fs'
import path from 'node:path'
import type { SpecSource } from '@airness/node/axe-coverage'
import { failed, type GateResult, notApplicable, passed } from '@airness/node/gate-result'
import { stripComments } from '@airness/node/source-text'
import { findMisplacedEndpoints } from '#src/endpoint-placement'
import { findBootstrapWrites } from '#src/payload-bootstrap'
import {
  declaredMigrationDirectoryIn,
  declaresPushingAdapter,
  findMissingMigrations,
  type MigrationDirectory,
  type MigrationEvidence,
  migrationDirectoriesFor,
} from '#src/payload-database'
import type { PayloadMember } from '#src/payload-member'
import { findEndpointViolations, findPayloadViolations } from '#src/payload-policy'
import { findReachedEndpointViolations } from '#src/payload-reached-endpoints'
import type { PayloadViolation } from '#src/payload-source'
import { endpointSourcesOf, payloadSourcesOf } from '#src/payload-sources'
import { findUnguardedRelationships, type LocatedViolation } from '#src/relationship-cleanup'

const reported = (file: string, violation: PayloadViolation): string =>
  `${file}:${String(violation.line)} [${violation.rule}] ${violation.reason}`

// Only the files that declare a configuration are read for one.
const configSources = (files: readonly SpecSource[]): readonly string[] =>
  files
    .filter((file: SpecSource): boolean => file.source.includes('buildConfig('))
    .map((file: SpecSource): string => stripComments(file.source))

// The filesystem half of the migration rule. Which directories to read is decided from the configuration in
// payload-database.ts; what they hold is the only thing read here.
const migrationEvidenceOf = (root: string, files: readonly SpecSource[]): MigrationEvidence => {
  const configs: readonly string[] = configSources(files)
  const declared: string | undefined = configs
    .map((code: string): string | undefined => declaredMigrationDirectoryIn(code))
    .find((found: string | undefined): found is string => found !== undefined)
  return {
    declaresPushingAdapter: configs.some((code: string): boolean => declaresPushingAdapter(code)),
    directories: migrationDirectoriesFor(declared).flatMap((relative: string): readonly MigrationDirectory[] => {
      const directory: string = path.join(root, relative)
      return existsSync(directory) ? [{ path: relative, names: readdirSync(directory) }] : []
    }),
  }
}

/**
 * Apply the Payload source rules to every TypeScript file under the member's source roots.
 * @param target the member being judged.
 * @returns the gate result.
 */
export const payloadSourceRules = (target: PayloadMember): GateResult => {
  if (!target.isPayload) {
    return notApplicable('this member is no Payload application')
  }
  const files: readonly SpecSource[] = payloadSourcesOf(target)
  const endpoints: readonly SpecSource[] = endpointSourcesOf(target)
  const findings: readonly string[] = [
    ...files.flatMap((file: SpecSource): readonly string[] =>
      [...findPayloadViolations(file.source), ...findMisplacedEndpoints(file.path, file.source)].map(
        (violation: PayloadViolation): string => reported(file.path, violation),
      ),
    ),
    ...endpoints.flatMap((file: SpecSource): readonly string[] =>
      findEndpointViolations(file.path, file.source).map((violation: PayloadViolation): string =>
        reported(file.path, violation),
      ),
    ),
    // A required relationship names its target by slug, declared in another file, and a boot hook or a route
    // handler reaches a function in another file, so these read the whole set and report the file that holds
    // the relationship, the hook or the handler.
    ...[
      ...findUnguardedRelationships(files),
      ...findBootstrapWrites(files),
      ...findReachedEndpointViolations(endpoints),
    ].map((located: LocatedViolation): string => reported(located.path, located.violation)),
    ...findMissingMigrations(migrationEvidenceOf(target.member.root, files)),
  ]
  return findings.length > 0
    ? failed(`${String(findings.length)} Payload source rule violation(s)`, findings)
    : passed(`${String(files.length)} source file(s) follow the Payload source rules`)
}
