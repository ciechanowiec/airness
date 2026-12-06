import { describe, expect, it } from 'vitest'
import { isStorybookPackage, majorOf, majorPins } from '@/install/consumer-pins.js'

describe('consumer pins', () => {
  it('reads the major of a release and of a prerelease, and of nothing else', () => {
    expect(majorOf('16.4.6')).toBe(16)
    expect(majorOf('17.0.0-canary.3')).toBe(17)
    expect(majorOf('next-fork@16.4.6')).toBeUndefined()
    expect(majorOf('link:../next')).toBeUndefined()
    expect(majorOf('')).toBeUndefined()
  })

  it("holds Next.js to the major of the harness's Next.js rules, and Tailwind CSS to 4", () => {
    expect(majorPins({ '@next/eslint-plugin-next': '16.4.6' })).toEqual(
      new Map([
        ['next', { major: 16, what: 'Next.js rules' }],
        ['tailwindcss', { major: 4, what: 'Stylelint, Biome and Tailwind token rules' }],
      ]),
    )
  })

  it('leaves Next.js alone when the harness names no Next.js rules', () => {
    expect([...majorPins({}).keys()]).toEqual(['tailwindcss'])
  })

  it.each([
    'https://github.com/storybookjs/storybook.git',
    'git+https://github.com/storybookjs/storybook.git',
    'https://github.com/storybookjs/storybook',
    'https://github.com/storybookjs/storybook/',
    'git://github.com/StorybookJS/Storybook.git',
    'github:storybookjs/storybook',
    'storybookjs/storybook',
  ])('counts a package of the scope as Storybook when its repository is %s', (address: string) => {
    expect(isStorybookPackage('@storybook/nextjs-vite', { repository: { type: 'git', url: address } })).toBe(true)
    expect(isStorybookPackage('@storybook/nextjs-vite', { repository: address })).toBe(true)
  })

  it.each([
    'https://github.com/storybookjs/test-runner.git',
    'https://github.com/storybookjs/storybook-addon-designs',
    'https://github.com/someone/storybook.git',
  ])('leaves a package of the scope from another repository, %s, to its own version', (address: string) => {
    expect(isStorybookPackage('@storybook/test-runner', { repository: { url: address } })).toBe(false)
  })

  it('counts Storybook itself whatever it installed, and a package of the scope it did not install', () => {
    expect(isStorybookPackage('storybook', undefined)).toBe(true)
    expect(isStorybookPackage('storybook', { repository: 'elsewhere/storybook-fork' })).toBe(true)
    expect(isStorybookPackage('@storybook/addon-docs', undefined)).toBe(true)
  })

  it('leaves a package outside the scope, and one of the scope that names no repository', () => {
    expect(isStorybookPackage('storybook-addon-pseudo-states', undefined)).toBe(false)
    expect(isStorybookPackage('@storybook/addon-designs', { name: '@storybook/addon-designs' })).toBe(false)
  })
})
