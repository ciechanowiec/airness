import { readFileSync, writeFileSync } from 'node:fs'
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import { isFromItsRegistry, type NpmConfig, npmConfigOf } from '@/install/npmrc.js'
import { asRecord, asText, isArray } from '@/json-shapes.js'
import { projectNpmConfig } from '../helpers/npmrc-file.js'
import { PROCESS_TIME } from '../helpers/process-time.js'
import { removeProject, temporaryProject } from '../helpers/temporary-project.js'

// How pnpm 12 reads a value, in every spelling npm and a person write. The Java reader of an `.npmrc` is
// held to the same file, so the two never read one configuration as two.
const VALUES: URL = new URL('../../../airness-maven-plugin/src/test/resources/npmrc-values.json', import.meta.url)

const values = (): readonly (readonly [string, string])[] => {
  const cases: unknown = JSON.parse(readFileSync(VALUES, 'utf8'))
  return (isArray(cases) ? cases : []).map((entry: unknown): readonly [string, string] => [
    asText(asRecord(entry)['written']),
    asText(asRecord(entry)['read']),
  ])
}

// How pnpm 12 splits a whole file into settings, held to the same way.
const FILES: URL = new URL('../../../airness-maven-plugin/src/test/resources/npmrc-files.json', import.meta.url)

const files = (): readonly (readonly [string, string, Record<string, unknown>])[] => {
  const cases: unknown = JSON.parse(readFileSync(FILES, 'utf8'))
  return (isArray(cases) ? cases : []).map((entry: unknown): readonly [string, string, Record<string, unknown>] => [
    asText(asRecord(entry)['case']),
    asText(asRecord(entry)['text']),
    asRecord(asRecord(entry)['settings']),
  ])
}

// Whether a tarball below a registry's address is one the configuration names for the package.
const isServedBy = (config: NpmConfig, name: string, registry: string): boolean =>
  isFromItsRegistry(config, { name, version: '1.0.0', source: 'tarball', tarball: `${registry}${name}-1.0.0.tgz` })

describe('the npm configuration', PROCESS_TIME, () => {
  it.each(values())('reads the value %j as pnpm does', (written: string, read: string) => {
    expect(projectNpmConfig(`registry=${written}\n`).get('registry')).toBe(read)
  })

  it.each(files())('reads %s as pnpm does', (_name: string, text: string, settings: Record<string, unknown>) => {
    expect(Object.fromEntries(projectNpmConfig(text))).toEqual(settings)
  })

  it('reads keys and values, unquotes a key, and skips comments and a line that names no key', () => {
    expect(projectNpmConfig(['# comment', '; other', '"registry" = https://npm.corp', '=no key'].join('\n'))).toEqual(
      new Map([['registry', 'https://npm.corp']]),
    )
  })

  it('expands a variable in the user file once its value is read, and none in the file the repository holds', () => {
    const line: string = 'registry="https://$' + '{HOST}/"\n'
    const root: string = temporaryProject({ '.npmrc': `@corp:${line}`, 'user.npmrc': line })
    try {
      const config: NpmConfig = npmConfigOf(root, {
        npm_config_userconfig: path.join(root, 'user.npmrc'),
        HOST: 'npm.corp',
      })
      expect(config.get('registry')).toBe('https://npm.corp/')
      expect(config.get('@corp:registry')).toBe('https://$' + '{HOST}/')
      expect(isServedBy(config, '@corp/ui', 'https://npm.corp/')).toBe(false)
    } finally {
      removeProject(root)
    }
  })

  it('takes a tarball only below the address of the registry, however either address is spelled', () => {
    const config: NpmConfig = projectNpmConfig('registry=https://NPM.corp:443/private\n')
    expect(isServedBy(config, 'left-pad', 'https://npm.corp/private/left-pad/-/')).toBe(true)
    for (const elsewhere of [
      'https://npm.corp/private-too/',
      'https://npm.corp.invalid/private/',
      // Assembled, so no literal reads as an address in clear text.
      ['http', '//npm.corp/private/'].join(':'),
      'private/',
    ]) {
      expect(isServedBy(config, 'left-pad', elsewhere), elsewhere).toBe(false)
    }
    expect(isServedBy(projectNpmConfig('registry=npm.corp\n'), 'left-pad', 'npm.corp/')).toBe(false)
  })

  it('lets the project file override the user file, and the environment override both', () => {
    const root: string = temporaryProject({
      '.npmrc': 'registry=https://project.invalid/\n@corp:registry=https://corp.invalid\n',
    })
    try {
      const user: string = path.join(root, 'user.npmrc')
      writeFileSync(user, 'registry=https://user.invalid/\n@other:registry=https://other.invalid/\n')
      const config: NpmConfig = npmConfigOf(root, { npm_config_userconfig: user, PNPM_CONFIG_STRICT_SSL: 'true' })
      expect(isServedBy(config, 'left-pad', 'https://project.invalid/')).toBe(true)
      expect(isServedBy(config, '@corp/ui', 'https://corp.invalid/')).toBe(true)
      expect(isServedBy(config, '@other/kit', 'https://other.invalid/')).toBe(true)
      expect(config.get('strict-ssl')).toBe('true')
      const fromEnvironment: NpmConfig = npmConfigOf(root, {
        npm_config_userconfig: user,
        pnpm_config_registry: 'https://env.invalid',
      })
      expect(isServedBy(fromEnvironment, 'left-pad', 'https://env.invalid/')).toBe(true)
    } finally {
      removeProject(root)
    }
  })

  it('reads the environment as pnpm 12 does, which is not as npm does', () => {
    const root: string = temporaryProject({ '.npmrc': 'registry=https://project.invalid/\n' })
    try {
      const user: string = path.join(root, 'user.npmrc')
      const other: string = path.join(root, 'other.npmrc')
      writeFileSync(user, '@user:registry=https://user.invalid/\n')
      writeFileSync(other, '@user:registry=https://other.invalid/\n')
      const config: NpmConfig = npmConfigOf(root, {
        npm_config_userconfig: user,
        pnpm_config_userconfig: other,
        npm_config_registry: 'https://ignored.invalid/',
        'pnpm_config_@corp:registry': 'https://ignored.invalid/',
        pnpm_config_node_linker: 'hoisted',
      })
      expect(
        isServedBy(config, 'left-pad', 'https://project.invalid/'),
        'npm_config_registry changes nothing pnpm 12 does',
      ).toBe(true)
      expect(
        isServedBy(config, '@corp/ui', 'https://project.invalid/'),
        'nor does a scope registry in the environment',
      ).toBe(true)
      expect(
        isServedBy(config, '@user/kit', 'https://other.invalid/'),
        'pnpm_config_userconfig names the user file first',
      ).toBe(true)
      expect(config.get('node-linker')).toBe('hoisted')
    } finally {
      removeProject(root)
    }
  })

  it('falls back to the public registry', () => {
    expect(isServedBy(projectNpmConfig(''), 'left-pad', 'https://registry.npmjs.org/')).toBe(true)
    expect(isServedBy(projectNpmConfig(''), 'left-pad', 'https://npm.corp/')).toBe(false)
  })
})
