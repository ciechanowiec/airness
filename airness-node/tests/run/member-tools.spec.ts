import path from 'node:path'
import { describe, expect, it } from 'vitest'
import { memberBin } from '@/run/member-tools.js'
import { PROCESS_TIME } from '../helpers/process-time.js'
import { memberAt, removeProject, temporaryProject } from '../helpers/temporary-project.js'

describe('memberBin', PROCESS_TIME, () => {
  it('resolves a command named by a package of the member, in either form of bin', () => {
    const root: string = temporaryProject({
      'node_modules/single/package.json': '{"name":"single","bin":"cli.cjs"}\n',
      'node_modules/named/package.json': '{"name":"named","bin":{"other":"other.cjs"}}\n',
      'node_modules/bare/package.json': '{"name":"bare"}\n',
    })
    try {
      expect(memberBin(memberAt(root), 'single')).toMatch(/single\/cli\.cjs$/u)
      expect(memberBin(memberAt(root), 'named', 'other')).toMatch(/named\/other\.cjs$/u)
      expect(memberBin(memberAt(root), 'named')).toBeUndefined()
      expect(memberBin(memberAt(root), 'bare')).toBeUndefined()
      expect(memberBin(memberAt(root), 'absent')).toBeUndefined()
    } finally {
      removeProject(root)
    }
  })

  it('resolves the command of a package whose exports map names no manifest', () => {
    const root: string = temporaryProject({
      'node_modules/sealed/package.json':
        '{"name":"sealed","bin":{"sealed":"bin.js"},"exports":{".":"./dist/index.js"}}\n',
      'node_modules/@scope/tool/package.json': '{"name":"@scope/tool","bin":"run.js","exports":{".":"./index.js"}}\n',
    })
    try {
      expect(memberBin(memberAt(root), 'sealed')).toMatch(/node_modules\/sealed\/bin\.js$/u)
      expect(memberBin(memberAt(root), '@scope/tool')).toMatch(/node_modules\/@scope\/tool\/run\.js$/u)
    } finally {
      removeProject(root)
    }
  })

  it('resolves a package the member reaches through an ancestor node_modules directory', () => {
    const root: string = temporaryProject({
      'node_modules/hoisted/package.json': '{"name":"hoisted","bin":"cli.js","exports":{".":"./index.js"}}\n',
      'member/package.json': '{"name":"member"}\n',
    })
    try {
      expect(memberBin(memberAt(path.join(root, 'member')), 'hoisted')).toMatch(/node_modules\/hoisted\/cli\.js$/u)
    } finally {
      removeProject(root)
    }
  })
})
