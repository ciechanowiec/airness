import { describe, expect, it } from 'vitest'
import type { RunResult } from '@/exec.js'
import { type ScanVerdict, scanRunning } from '@/run/image-scan.js'
import { CONTROL_TEMPLATE, pinsOf, type ScannerBuild, type ScannerPins, scannerBuild } from '@/run/image-scanner.js'

const TARGET: string = 'http://localhost:3000'

const match = (template: string, address: string = `${TARGET}/`): string =>
  JSON.stringify({
    'template-id': template,
    'matched-at': address,
    info: { name: `about ${template}`, severity: 'info' },
  })

const CONTROL: string = match(CONTROL_TEMPLATE)

const printed = (lines: readonly string[], errors: number = 3, refusals: string = ''): RunResult => {
  const stdout: string = [...lines, `\u{1B}[1mTop Status Codes:\u{1B}[0m\n  404: 900${refusals}`].join('\n')
  return {
    code: 0,
    stdout,
    output: `${stdout}\n{"requests":"10","errors":"0"}\n{"requests":"1000","errors":"${String(errors)}"}`,
  }
}

interface Scanned {
  readonly verdict: ScanVerdict
  readonly calls: readonly (readonly string[])[]
}

// A scan whose first run printed the given result and whose closing check printed the second.
const scan = (first: RunResult, exemptions: readonly string[] = [], after: RunResult = printed([CONTROL])): Scanned => {
  const results: RunResult[] = [first, after]
  const calls: (readonly string[])[] = []
  const verdict: ScanVerdict = scanRunning(
    (commandArguments: readonly string[]): RunResult => {
      // eslint-disable-next-line functional/immutable-data -- the stand-in records what the scan ran
      calls.push(commandArguments)
      // eslint-disable-next-line functional/immutable-data -- each run takes the next result
      return results.shift() ?? printed([CONTROL])
    },
    'shop-image',
    [TARGET],
    { scanner: 'airness-nuclei:ab12', exemptions },
  )
  return { verdict, calls }
}

describe('a scan of a booted application', () => {
  it('passes when the control template alone matched, before and after', () => {
    const { verdict, calls } = scan(printed([CONTROL]))
    expect(verdict).toEqual({ findings: [], hasStopped: false })
    expect(calls).toHaveLength(2)
  })

  it('runs unprivileged on the network of the application alone, with no call outside', () => {
    const [first = []]: readonly (readonly string[])[] = scan(printed([CONTROL])).calls
    expect(first).toEqual(
      expect.arrayContaining([
        '--network=container:shop-image',
        '--cap-drop=ALL',
        '--security-opt=no-new-privileges',
        '-disable-update-check',
        '-no-interactsh',
        '-no-mhe',
        '-follow-host-redirects',
        '-http-stats',
        '--entrypoint=timeout',
        '1800',
      ]),
    )
  })

  it('leaves out the templates whose match is no mistake, and runs the groups whose match is one', () => {
    const [first = []]: readonly (readonly string[])[] = scan(printed([CONTROL])).calls
    const excluded: readonly string[] = first[first.indexOf('-exclude-id') + 1]?.split(',') ?? []
    expect(excluded).toEqual(expect.arrayContaining(['http-missing-security-headers', 'jenkins-weak-password']))
    expect(first).toEqual(expect.arrayContaining(['/root/nuclei-templates/http/default-logins']))
  })

  it('fails every match, whatever severity Nuclei gives it, naming how to exempt it', () => {
    const { verdict } = scan(printed([CONTROL, match('cors-misconfig', `${TARGET}/api?q=1`)]))
    expect(verdict.findings).toHaveLength(1)
    expect(verdict.findings[0]).toContain(`cors-misconfig matched ${TARGET}/api?q=1: about cors-misconfig`)
    expect(verdict.findings[0]).toContain('{ "pattern": "cors-misconfig /api" }')
  })

  it('shortens the address of a long request', () => {
    const { verdict } = scan(printed([CONTROL, match('xss', `${TARGET}/?q=${'x'.repeat(500)}`)]))
    expect(verdict.findings[0]).toMatch(/^xss matched http:\/\/localhost:3000\/\?q=x{100,150}\.\.\.: about xss;/u)
  })

  it('reports a template once at each path it matched at', () => {
    const { verdict } = scan(
      printed([
        CONTROL,
        match('xss', `${TARGET}/?q=1`),
        match('xss', `${TARGET}/?q=2`),
        match('xss', `${TARGET}/search?q=1`),
      ]),
    )
    expect(verdict.findings).toHaveLength(2)
  })

  it('passes an exempted match at its own path alone', () => {
    const lines: readonly string[] = [CONTROL, match('git-config', `${TARGET}/docs/config`)]
    expect(scan(printed(lines), ['git-config /docs/config']).verdict.findings).toEqual([])
    expect(
      scan(printed([...lines, match('git-config', `${TARGET}/.git/config`)]), ['git-config /docs/config']).verdict
        .findings,
    ).toEqual([expect.stringContaining('/.git/config')])
  })

  it('fails an exemption that excuses nothing', () => {
    expect(scan(printed([CONTROL]), ['git-config /docs/config']).verdict.findings).toEqual([
      expect.stringMatching(/^airness\.scanExemptions entry "git-config \/docs\/config" excuses nothing/u),
    ])
  })

  it('fails a scan the application never answered, instead of reading it as clean', () => {
    expect(scan(printed([])).verdict.findings).toEqual([
      expect.stringMatching(/not the scan, which asks it on the loopback .* HOSTNAME=0\.0\.0\.0/u),
    ])
  })

  it('fails a scan that ended with the application stopped', () => {
    expect(scan(printed([CONTROL]), [], printed([])).verdict).toEqual({
      findings: [expect.stringContaining('no longer answered once the scan was over')],
      hasStopped: true,
    })
  })

  it('accepts the few requests every scan loses, without a second scan', () => {
    const { verdict, calls } = scan(printed([CONTROL], 3, '\n  503: 2'))
    expect(verdict.findings).toEqual([])
    expect(calls).toHaveLength(2)
  })

  it('scans once more, gently, when the first scan was too fast, and judges the second alone', () => {
    const { verdict, calls } = scan(printed([CONTROL], 8), [], printed([CONTROL, match('git-config')]))
    expect(verdict.findings).toEqual([expect.stringMatching(/^git-config matched /u)])
    expect(calls).toHaveLength(3)
    expect(calls[0]?.join(' ')).toContain('-rate-limit 500 -concurrency 50')
    expect(calls[1]?.join(' ')).toContain('-rate-limit 100 -concurrency 10')
  })

  it.each([
    ['lost requests', printed([CONTROL], 8), 'lost 8 of its 1000 requests, and 0 more'],
    ['a rate limit', printed([CONTROL], 3, '\n  429: 700'), 'lost 3 of its 1000 requests, and 700 more'],
    ['an exhausted pool', printed([CONTROL], 3, '\n  503: 700'), 'lost 3 of its 1000 requests, and 700 more'],
    ['both together', printed([CONTROL], 3, '\n  429: 2\n  503: 2'), 'lost 3 of its 1000 requests, and 4 more'],
  ])('fails when %s hid too much from the gentle scan too', (_what: string, hidden: RunResult, message: string) => {
    expect(scan(hidden, [], hidden).verdict.findings).toEqual([expect.stringContaining(message)])
  })

  it('keeps what a scan matched although it lost too much', () => {
    const hidden: RunResult = printed([CONTROL, match('git-config')], 8)
    expect(scan(hidden, [], hidden).verdict.findings).toHaveLength(2)
  })

  it.each([
    ['requests', { code: 0, stdout: CONTROL, output: `${CONTROL}\nTop Status Codes:` }],
    ['answers', { code: 0, stdout: CONTROL, output: `${CONTROL}\n{"requests":"1000","errors":"0"}` }],
  ])('fails a scan that did not report its %s', (_what: string, result: RunResult) => {
    expect(scan(result, [], result).verdict.findings).toEqual([expect.stringContaining('the scan did not report')])
  })

  it('fails a scan that did not complete, showing what the scanner said', () => {
    const { verdict } = scan({ code: 1, stdout: '', output: 'Could not run nuclei: no templates provided for scan\n' })
    expect(verdict.findings).toEqual([
      'the scan of the running application did not complete within 30 minutes, or failed (exit code 1):',
      '| Could not run nuclei: no templates provided for scan',
    ])
  })

  it('shows no match of a scan that broke, which can quote a secret the application served', () => {
    const secret: string = '{"template-id":"google-api-key","extracted-results":["AIza-secret"],"matched-at":'
    const output: string = `${secret}"/"}\n${secret}\n{"requests":"10","errors":"0"}\nCould not run nuclei`
    const { verdict } = scan({ code: 137, stdout: output, output })
    expect(verdict.findings).toEqual([expect.stringContaining('(exit code 137)'), '| Could not run nuclei'])
  })
})

describe('the scanner image', () => {
  const pins: ScannerPins = { engine: 'projectdiscovery/nuclei:v3.11.1@sha256:ab12', templates: 'e'.repeat(40) }
  const build: ScannerBuild = scannerBuild(pins)

  it('takes the engine it is given and the templates at one commit', () => {
    expect(build.files['Dockerfile']).toContain('FROM projectdiscovery/nuclei:v3.11.1@sha256:ab12\n')
    expect(build.files['Dockerfile']).toContain(`nuclei-templates.git#${pins.templates} /`)
    expect(build.files['control.yaml']).toContain(`id: ${CONTROL_TEMPLATE}`)
  })

  it('is tagged by what it is built from', () => {
    expect(build.tag).toMatch(/^airness-nuclei:[0-9a-f]{12}$/u)
    expect(scannerBuild({ ...pins, engine: 'projectdiscovery/nuclei:v3.12.0@sha256:cd34' }).tag).not.toBe(build.tag)
    expect(scannerBuild({ ...pins, templates: 'f'.repeat(40) }).tag).not.toBe(build.tag)
  })

  it('is pinned by the engine and the templates together, as the harness hands them over', () => {
    const handed: Readonly<Record<string, string>> = {
      AIRNESS_NUCLEI_IMAGE: pins.engine,
      AIRNESS_NUCLEI_TEMPLATES: pins.templates,
    }
    expect(pinsOf(handed)).toEqual(pins)
    expect(pinsOf({ ...handed, AIRNESS_NUCLEI_TEMPLATES: undefined })).toBeUndefined()
    expect(pinsOf({ ...handed, AIRNESS_NUCLEI_IMAGE: '' })).toBeUndefined()
  })
})
