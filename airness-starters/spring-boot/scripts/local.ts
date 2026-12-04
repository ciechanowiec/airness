// Starts the database, the object storage, the renderer, the identity provider, the mail server and the application
// together, as compose.yaml describes them, with the application, Keycloak and the mail server's web interface each on
// a loopback port free on this machine, so another checkout of the project, or another project, runs beside it.
//
// The ports are chosen here rather than written into compose.yaml, and Keycloak is recreated on every start, so it
// imports its realm again with the ports this run chose. The script prints every address before compose starts,
// and compose then streams the logs until it is stopped.
import { type SpawnSyncReturns, spawnSync } from 'node:child_process'
import { createServer, type Server } from 'node:net'
import { REALM } from './keycloak'

const LOOPBACK: string = '127.0.0.1'

// Compose ships as a docker subcommand and as a standalone binary, and which one a machine has is no property of the
// project, so the subcommand is tried first.
const COMPOSE_COMMANDS: readonly (readonly string[])[] = [['docker', 'compose'], ['docker-compose']]

const composeCommand = (): readonly string[] => {
  const found: readonly string[] | undefined = COMPOSE_COMMANDS.find(
    ([program, ...prefix]: readonly string[]): boolean =>
      program !== undefined && spawnSync(program, [...prefix, 'version'], { stdio: 'ignore' }).status === 0,
  )
  if (found === undefined) {
    throw new Error('Docker Compose is required: neither docker compose nor docker-compose answers')
  }
  return found
}

// A port the system has free right now: bound and released again, so compose can take it.
const freePort = async (): Promise<number> =>
  new Promise<number>((resolve, reject) => {
    const server: Server = createServer()
    server.once('error', reject)
    server.listen(0, LOOPBACK, () => {
      const address: ReturnType<Server['address']> = server.address()
      const port: number = typeof address === 'object' && address !== null ? address.port : 0
      server.close(() => {
        resolve(port)
      })
    })
  })

const [appPort, keycloakPort, mailPort]: readonly number[] = [await freePort(), await freePort(), await freePort()]
const keycloakOrigin: string = `http://localhost:${String(keycloakPort)}`
process.stdout.write(
  `Once it has started, the application answers at http://localhost:${String(appPort)}\n` +
    `Sign in as administrator@example.test or a demonstration person with DEMO_USER_PASSWORD; ` +
    `Keycloak's own console is at ${keycloakOrigin}/admin and the realm is ${REALM}\n` +
    `Every email the application sends is kept, and shown at http://localhost:${String(mailPort)}\n`,
)
const [program = 'docker', ...prefix]: readonly string[] = composeCommand()
const compose: SpawnSyncReturns<Buffer> = spawnSync(program, [...prefix, 'up', '--build', '--force-recreate'], {
  env: {
    ...process.env,
    APP_PORT: String(appPort),
    KEYCLOAK_PORT: String(keycloakPort),
    MAIL_UI_PORT: String(mailPort),
  },
  stdio: 'inherit',
})
process.exitCode = compose.status ?? 1
