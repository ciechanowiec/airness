// The image Nuclei scans a booted application with: the engine the installed harness pins, and the templates at one
// commit, so a verdict changes with a release of the harness alone. The engine's own image carries no templates, and
// the engine would download the newest ones, so they are built into an image of the harness's own. Docker fetches the
// commit by its hash, which the content has to match, and a machine downloads them once for as long as
// Docker keeps its build cache.
import { createHash } from 'node:crypto'

/** The variable through which `airness:node-gate` names the Nuclei image the installed harness pins. */
export const NUCLEI_IMAGE_VARIABLE: string = 'AIRNESS_NUCLEI_IMAGE'

/** The variable through which it names the commit of the templates the installed harness pins. */
export const NUCLEI_TEMPLATES_VARIABLE: string = 'AIRNESS_NUCLEI_TEMPLATES'

const TEMPLATES: string = 'https://github.com/projectdiscovery/nuclei-templates.git'

/** Where the scanner image holds the templates, the directory Nuclei resolves their word lists from. */
export const TEMPLATES_ROOT: string = '/root/nuclei-templates'

/** The template that matches every application that answers, without whose match a scan reached nothing. */
export const CONTROL_TEMPLATE: string = 'airness-control'

/** Where the scanner image holds {@link CONTROL_TEMPLATE}. */
export const CONTROL_PATH: string = '/airness/control.yaml'

const CONTROL: string = `id: ${CONTROL_TEMPLATE}
info:
  name: The application answered the scan
  author: airness
  severity: info
http:
  - method: GET
    path:
      - "{{BaseURL}}"
    matchers:
      - type: dsl
        dsl:
          - "status_code >= 200 && status_code < 500"
`

/** The file the control template is copied from, beside the scanner's Dockerfile. */
const CONTROL_FILE: string = 'control.yaml'

const TAG_LENGTH: number = 12

/** What the installed harness pins of the scanner. */
export interface ScannerPins {
  /** The Nuclei image. */
  readonly engine: string
  /** The commit of the templates. */
  readonly templates: string
}

/**
 * What the installed harness pins of the scanner, as `airness:node-gate` hands it over.
 * @param environment the environment of the gate.
 * @returns the pins, undefined when the gate runs outside `mvn verify`.
 */
export const pinsOf = (environment: Readonly<Record<string, string | undefined>>): ScannerPins | undefined => {
  const engine: string = environment[NUCLEI_IMAGE_VARIABLE] ?? ''
  const templates: string = environment[NUCLEI_TEMPLATES_VARIABLE] ?? ''
  return engine.length > 0 && templates.length > 0 ? { engine, templates } : undefined
}

/** What the scanner image is built from. */
export interface ScannerBuild {
  readonly tag: string
  /** The files of the build context by name, the Dockerfile among them. */
  readonly files: Readonly<Record<string, string>>
}

/**
 * The build of the scanner image.
 * @param pins what the harness pins.
 * @returns the files of the build context, and a tag that follows from them, so a harness that pins another engine or
 *   other templates never scans with an image an earlier one built.
 */
export const scannerBuild = (pins: ScannerPins): ScannerBuild => {
  const { engine, templates } = pins
  const dockerfile: string = [
    'FROM scratch AS templates',
    `ADD ${TEMPLATES}#${templates} /`,
    `FROM ${engine}`,
    `COPY --from=templates /http ${TEMPLATES_ROOT}/http`,
    `COPY --from=templates /helpers ${TEMPLATES_ROOT}/helpers`,
    // The templates Nuclei itself leaves out by default: denial of service, brute force and weak matchers.
    'COPY --from=templates /.nuclei-ignore /root/.config/nuclei/.nuclei-ignore',
    `COPY ${CONTROL_FILE} ${CONTROL_PATH}`,
    '',
  ].join('\n')
  const digest: string = createHash('sha256').update(dockerfile).update(CONTROL).digest('hex')
  return {
    tag: `airness-nuclei:${digest.slice(0, TAG_LENGTH)}`,
    files: { Dockerfile: dockerfile, [CONTROL_FILE]: CONTROL },
  }
}
