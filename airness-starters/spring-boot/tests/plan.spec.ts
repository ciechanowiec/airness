import { judge, type Verdict } from '@scripts/plan'
import { describe, expect, it } from 'vitest'

const PASSED: Verdict = {
  exitCode: 0,
  report: 'The plan deletes and replaces nothing that holds data.\n',
}
const DATABASE: string = 'module.app.aws_db_instance.main'

const planOf = (type: string, address: string, actions: readonly string[]): string =>
  JSON.stringify({ format_version: '1.2', resource_changes: [{ address, type, change: { actions } }] })

describe('the check of a saved plan', (): void => {
  it.each([[['no-op']], [['create']], [['update']], [['read']], [['forget']]])(
    'passes a database the plan answers with %j',
    (actions: readonly string[]): void => {
      expect(judge(planOf('aws_db_instance', DATABASE, actions), 'prod', '')).toEqual(PASSED)
    },
  )

  it('passes a plan that changes no resource', (): void => {
    expect(judge('{"format_version": "1.2"}', 'prod', '')).toEqual(PASSED)
  })

  it('passes the replacement of a resource that holds no data', (): void => {
    expect(judge(planOf('aws_ecs_task_definition', 'module.app.a', ['delete', 'create']), 'prod', '')).toEqual(PASSED)
  })

  it.each([
    [['delete'], 'delete'],
    [['delete', 'create'], 'replace'],
    [['create', 'delete'], 'replace'],
    [['forget', 'create'], 'replace'],
  ])('refuses a database the plan answers with %j', (actions: readonly string[], verb: string): void => {
    expect(judge(planOf('aws_db_instance', DATABASE, actions), 'prod', '')).toEqual({
      exitCode: 1,
      report: `The plan would ${verb} prod:${DATABASE}\n`,
    })
  })

  it.each([
    'aws_s3_bucket',
    'aws_kms_key',
    'aws_cognito_user_pool',
    'aws_cognito_user_group',
    'aws_cloudwatch_log_group',
  ])('refuses the deletion of a resource of type %s', (type: string): void => {
    expect(judge(planOf(type, 'module.app.lost', ['delete']), 'prod', '').exitCode).toBe(1)
  })

  it('passes a loss a person accepted in its environment by its exact address alone', (): void => {
    const keyed: string = 'module.app.aws_s3_bucket.files["user files"]'
    const plan: string = planOf('aws_s3_bucket', keyed, ['delete'])
    expect(judge(plan, 'prod', `prod:${DATABASE} prod:${keyed}`)).toEqual({
      exitCode: 0,
      report: `A person accepted that the plan would delete prod:${keyed}\n`,
    })
    expect(judge(plan, 'prod', `stage:${keyed}`).exitCode).toBe(1)
    expect(judge(plan, 'prod', keyed).exitCode).toBe(1)
    expect(
      judge(planOf('aws_s3_bucket', 'module.app.aws_s3_bucket.files', ['delete']), 'prod', `prod:${keyed}`),
    ).toEqual({
      exitCode: 1,
      report: 'The plan would delete prod:module.app.aws_s3_bucket.files\n',
    })
  })

  it.each([
    ['', 'the text is no JSON'],
    ['{"password": "hidden"', 'the text is no JSON'],
    ['[]', 'TypeError: the text is no plan that tofu show -json printed'],
    [
      '{"format_version": "1.2", "resource_changes": {}}',
      'TypeError: the text is no plan that tofu show -json printed',
    ],
    [
      '{"format_version": "1.2", "resource_changes": [1]}',
      'TypeError: a resource change names no address, type or actions',
    ],
    [
      '{"format_version": "1.2", "resource_changes": [{"address": "a.b", "type": "a"}]}',
      'TypeError: a resource change names no address, type or actions',
    ],
  ])('refuses the text %j, which is no plan, without repeating it', (document: string, reason: string): void => {
    expect(judge(document, 'prod', '')).toEqual({ exitCode: 2, report: `The plan could not be read: ${reason}\n` })
  })
})
