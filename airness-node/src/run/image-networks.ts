// The networks a booted image runs on. The gate reaches the application on a port Docker publishes, which needs a
// network that leads outside, and the scan has to reach nothing but the application, so the two are apart: every
// service of the run joins a network that leads nowhere, under the names it already has, and the application joins that
// one and one of its own, on which its port is published. Before the scan the application leaves the second, and keeps
// its services. Each network carries the run's prefix, so the run's removal takes them with the containers, and the
// run's owner, so a later run takes those of a run that was killed.
import type { RunResult } from '#src/exec'
import { asRecord, isArray, parseJsonc } from '#src/json-shapes'
import type { ServicesDescription } from './services-description.js'

const ISOLATED: string = '--opt=com.docker.network.bridge.gateway_mode_ipv4=isolated'

type Docker = (commandArguments: readonly string[]) => RunResult

/** The networks of one boot. */
export interface BootNetworks {
  /** The network the application's port is published on. */
  readonly published: string
  /** The network that leads nowhere, which the services and the application share. */
  readonly inner: string
}

/**
 * The networks of a run's boot, by name.
 * @param description the run.
 * @returns the names, each under the run's prefix.
 */
export const networksOf = (description: ServicesDescription): BootNetworks => ({
  published: `${description.prefix}-published`,
  inner: `${description.prefix}-inner`,
})

// One step of docker's, whose failure ends the boot: a service left off the network would surface as an application
// that cannot reach its database.
const stepped = (docker: Docker, step: readonly string[]): string => {
  const result: RunResult = docker(step)
  if (result.code !== 0) {
    throw new Error(result.output.trim())
  }
  return result.stdout.trim()
}

const containersOn = (docker: Docker, network: string): readonly string[] =>
  stepped(docker, ['network', 'inspect', '--format', '{{range .Containers}}{{.Name}} {{end}}', network])
    .split(' ')
    .filter((name: string): boolean => name.length > 0)

// The other names a container answers to on a network, which a variable of the plan may use.
const aliasesOf = (docker: Docker, container: string, network: string): readonly string[] => {
  const printed: string = stepped(docker, ['inspect', '--format', '{{json .NetworkSettings.Networks}}', container])
  const aliases: unknown = asRecord(asRecord(parseJsonc(printed).value)[network])['Aliases']
  return isArray(aliases) ? aliases.filter((alias: unknown): alias is string => typeof alias === 'string') : []
}

/**
 * Create the networks of a boot and join every service of the run to the inner one.
 * @param docker runs docker with the arguments.
 * @param description the run.
 * @returns why they could not be made, undefined when they were.
 */
export const joinNetworks = (docker: Docker, description: ServicesDescription): string | undefined => {
  const { published, inner }: BootNetworks = networksOf(description)
  const { labels } = description
  try {
    stepped(docker, ['network', 'create', ...labels, published])
    // Without the option the Docker host has an address on the network, at which its own services answer.
    stepped(docker, ['network', 'create', ...labels, '--internal', ISOLATED, inner])
    for (const container of containersOn(docker, description.network)) {
      const aliases: readonly string[] = aliasesOf(docker, container, description.network)
      const named: readonly string[] = aliases.map((alias: string): string => `--alias=${alias}`)
      stepped(docker, ['network', 'connect', ...named, inner, container])
    }
    return undefined
  } catch (error: unknown) {
    return error instanceof Error ? error.message : String(error)
  }
}
