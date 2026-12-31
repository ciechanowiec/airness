// Refuses a saved plan of OpenTofu that would delete or replace what holds data or keeps it readable. The release
// workflow runs it between the plan and the apply of each environment, with Node alone and no installed package:
//
//   tofu show -json <plan> | node scripts/plan.ts <environment> '<accepted losses>'
//
// The accepted losses are the entries the refusal prints, such as prod:module.app.aws_s3_bucket.uploads, separated by
// spaces. An entry names its environment, because every environment gives its resources the same addresses.
// The plan holds secrets, so it is read from the standard input and nothing but addresses and actions is printed.

import { text } from 'node:stream/consumers'

// Databases, buckets, file systems, encryption keys, secrets, logs, the pool that holds the people who sign in, and the
// groups that hold their roles. The list is wider than what infra/ holds today, so a store of many another kind is
// protected as soon as it is added. Add any other type that holds data.
const DATA_HOLDING_TYPES: ReadonlySet<string> = new Set([
  'aws_backup_vault',
  'aws_cloudwatch_log_group',
  'aws_cognito_user_group',
  'aws_cognito_user_pool',
  'aws_db_instance',
  'aws_docdb_cluster',
  'aws_dynamodb_table',
  'aws_ebs_volume',
  'aws_efs_file_system',
  'aws_elasticache_cluster',
  'aws_elasticache_replication_group',
  'aws_elasticache_serverless_cache',
  'aws_fsx_lustre_file_system',
  'aws_fsx_ontap_file_system',
  'aws_fsx_openzfs_file_system',
  'aws_fsx_windows_file_system',
  'aws_kms_key',
  'aws_memorydb_cluster',
  'aws_neptune_cluster',
  'aws_opensearch_domain',
  'aws_rds_cluster',
  'aws_redshift_cluster',
  'aws_redshiftserverless_namespace',
  'aws_s3_bucket',
  'aws_secretsmanager_secret',
])
const NOTHING_LOST: string = 'The plan deletes and replaces nothing that holds data.\n'

const EXIT_KEEPS: number = 0
const EXIT_LOSES: number = 1
const EXIT_UNREADABLE: number = 2
// The arguments after the Node executable and the script.
const FIRST_ARGUMENT: number = 2

interface Change {
  readonly address: string
  readonly type: string
  readonly change: { readonly actions: readonly unknown[] }
}

type Plan = Readonly<Record<'format_version', string> & Partial<Record<'resource_changes', readonly unknown[]>>>

/** What a check of a plan found: the exit code and the lines that say why. */
export interface Verdict {
  readonly exitCode: number
  readonly report: string
}

const isRecord = (value: unknown): value is Readonly<Record<string, unknown>> =>
  typeof value === 'object' && value !== null && !Array.isArray(value)

const isChange = (value: unknown): value is Change =>
  isRecord(value) &&
  typeof value['address'] === 'string' &&
  typeof value['type'] === 'string' &&
  isRecord(value['change']) &&
  Array.isArray(value['change']['actions'])

// OpenTofu leaves the list out of a plan that changes no resource, so only the version says that this is a plan.
const isPlan = (value: unknown): value is Plan =>
  isRecord(value) &&
  typeof value['format_version'] === 'string' &&
  (value['resource_changes'] === undefined || Array.isArray(value['resource_changes']))

const changesOf = (document: string): readonly Change[] => {
  const plan: unknown = JSON.parse(document)
  if (!isPlan(plan)) {
    throw new TypeError('the text is no plan that tofu show -json printed')
  }
  const changes: readonly unknown[] = plan.resource_changes ?? []
  if (!changes.every(isChange)) {
    throw new TypeError('a resource change names no address, type or actions')
  }
  return changes
}

// A resource with destroy = false is forgotten and created anew, which leaves its data behind.
const isLoss = ({ change: { actions } }: Change): boolean =>
  actions.includes('delete') || (actions.includes('forget') && actions.includes('create'))

interface Loss {
  readonly accepted: boolean
  readonly line: string
}

const lossOf = (change: Change, environment: string, accepted: string): Loss => {
  const entry: string = `${environment}:${change.address}`
  const isAccepted: boolean = ` ${accepted} `.includes(` ${entry} `)
  const subject: string = isAccepted ? 'A person accepted that the plan' : 'The plan'
  const verb: string = change.change.actions.length > 1 ? 'replace' : 'delete'
  return { accepted: isAccepted, line: `${subject} would ${verb} ${entry}\n` }
}

/**
 * Checks what a saved plan would delete or replace.
 * @param document what `tofu show -json` printed of the plan.
 * @param environment the environment the plan changes.
 * @param accepted the entries of the losses a person has accepted, separated by spaces.
 * @returns the exit code, 0 when nothing that holds data is lost unaccepted, and the report to print,
 * which names each loss, the accepted ones too.
 */
export const judge = (document: string, environment: string, accepted: string): Verdict => {
  try {
    const lost: readonly Loss[] = changesOf(document)
      .filter((change: Change): boolean => DATA_HOLDING_TYPES.has(change.type) && isLoss(change))
      .map((change: Change): Loss => lossOf(change, environment, accepted))
    return {
      exitCode: lost.every((loss: Loss): boolean => loss.accepted) ? EXIT_KEEPS : EXIT_LOSES,
      report: lost.length === 0 ? NOTHING_LOST : lost.map((loss: Loss): string => loss.line).join(''),
    }
  } catch (error: unknown) {
    // A parser quotes the text it fails on, which may be a secret of the plan.
    const reason: string = error instanceof SyntaxError ? 'the text is no JSON' : String(error)
    return { exitCode: EXIT_UNREADABLE, report: `The plan could not be read: ${reason}\n` }
  }
}

if (import.meta.main) {
  const [environment = '', accepted = '']: readonly string[] = process.argv.slice(FIRST_ARGUMENT)
  const verdict: Verdict = judge(await text(process.stdin), environment, accepted)
  ;(verdict.exitCode === EXIT_KEEPS ? process.stdout : process.stderr).write(verdict.report)
  process.exitCode = verdict.exitCode
}
