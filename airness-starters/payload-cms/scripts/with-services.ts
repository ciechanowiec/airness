// Runs one command against services of its own, which the harness wraps around every test, build and
// browser gate of this project.
//
// Each invocation starts a PostgreSQL, a RustFS, a Keycloak and a Mailpit through the harness's services helper, with
// credentials and a Payload signing secret of this run's own. Once all of them answer and the upload bucket exists,
// the realm the application signs in through is created, the committed migrations are applied, because the adapter
// never pushes a schema, and the demo content is seeded, so the browser sweep reaches every page template of a site
// with posts; then the command runs with the database, the bucket and the identity provider handed over in the
// variables the application reads, and the provider's admin access, the demo users' password and the address of
// Mailpit's API, which shows every email the application sent and can be told to refuse them, in the variables the
// tests read. The development services compose.yaml starts are never touched.
import { execFileSync } from 'node:child_process'
import { randomSecret, withServices } from '@airness/node/services'
import { CLIENT_ID, KEYCLOAK_IMAGE, KEYCLOAK_PORT, KEYCLOAK_READY, REALM } from './keycloak'

const DATABASE: string = 'starter'
// A production build refuses to start without its public origin. The end-to-end gate names the origin it serves
// the application on, in the variable package.json lists under airness.serverUrlVariables, and that one is kept;
// every other command, such as the production build, runs where the development origin stands in for it.
const SERVER_URL_VARIABLE: string = 'NEXT_PUBLIC_SERVER_URL'
const DEVELOPMENT_SERVER_URL: string = 'http://localhost:3000'
const serverUrl: string = process.env[SERVER_URL_VARIABLE] ?? DEVELOPMENT_SERVER_URL
const BUCKET: string = 'starter'
const USER: string = 'starter'
const databaseCredential: string = randomSecret()
const payloadSecret: string = randomSecret()
const storageAccessKey: string = randomSecret()
const storageSecretKey: string = randomSecret()
const keycloakAdminName: string = 'bootstrap-admin'
const keycloakAdminCredential: string = randomSecret()
const clientCredential: string = randomSecret()
const demoUserCredential: string = randomSecret()
// The ports Mailpit takes email and answers its API on, inside its container.
const SMTP_PORT: string = '1025/tcp'
const MAIL_API_PORT: string = '8025/tcp'

const keycloakOrigin = (port: number): string => `http://localhost:${String(port)}`

process.exitCode = await withServices({
  project: 'starter-verification',
  containers: [
    {
      key: 'db',
      image: 'postgres:18-alpine',
      environment: { POSTGRES_DB: DATABASE, POSTGRES_USER: USER, POSTGRES_PASSWORD: databaseCredential },
      ports: ['5432/tcp'],
      // PostgreSQL listens on its socket alone while the image initialises the volume, so readiness is
      // asked over TCP, which answers only once the server the application will reach is up.
      ready: ['pg_isready', '--host=127.0.0.1', `--username=${USER}`, `--dbname=${DATABASE}`],
    },
    {
      key: 'objects',
      image: 'rustfs/rustfs:1.0.7',
      environment: { RUSTFS_ACCESS_KEY: storageAccessKey, RUSTFS_SECRET_KEY: storageSecretKey },
      ports: ['9000/tcp'],
      command: ['/data'],
      // The image's own S3 client creates the bucket, idempotently, so this answers once RustFS accepts
      // requests and the bucket the application writes to exists. The credentials are read from the
      // container's environment rather than passed as arguments.
      ready: [
        'sh',
        '-c',
        `RC_CONFIG_DIR=/tmp/rc RC_HOST_local="http://$RUSTFS_ACCESS_KEY:$RUSTFS_SECRET_KEY@127.0.0.1:9000" rc bucket create local/${BUCKET} --ignore-existing`,
      ],
    },
    {
      key: 'keycloak',
      image: KEYCLOAK_IMAGE,
      environment: {
        KC_BOOTSTRAP_ADMIN_USERNAME: keycloakAdminName,
        KC_BOOTSTRAP_ADMIN_PASSWORD: keycloakAdminCredential,
        KC_HEALTH_ENABLED: 'true',
      },
      ports: [KEYCLOAK_PORT],
      // Development mode: an in-memory realm store and an issuer named after the address each request reaches it at,
      // which is the same `localhost` origin for the browser and for the application on this machine.
      command: ['start-dev'],
      ready: [...KEYCLOAK_READY],
    },
    {
      key: 'mail',
      image: 'axllent/mailpit:v1.34.1',
      // A spec tells it to refuse every email for a while, to see what the application does when a server does not
      // take one.
      environment: { MP_ENABLE_CHAOS: 'true' },
      ports: [SMTP_PORT, MAIL_API_PORT],
      ready: ['/mailpit', 'readyz'],
    },
  ],
  // Keycloak takes longer to start than the database and the storage together.
  readyTimeoutMs: 240_000,
  environment: (services) => ({
    S3_ENDPOINT: `http://127.0.0.1:${String(services.port('objects', '9000/tcp'))}`,
    S3_BUCKET: BUCKET,
    S3_ACCESS_KEY_ID: storageAccessKey,
    S3_SECRET_ACCESS_KEY: storageSecretKey,
    DATABASE_URL: `postgresql://${USER}:${databaseCredential}@127.0.0.1:${String(services.port('db', '5432/tcp'))}/${DATABASE}`,
    PAYLOAD_SECRET: payloadSecret,
    [SERVER_URL_VARIABLE]: serverUrl,
    OIDC_ISSUER: `${keycloakOrigin(services.port('keycloak', KEYCLOAK_PORT))}/realms/${REALM}`,
    OIDC_CLIENT_ID: CLIENT_ID,
    MAIL_FROM: 'no-reply@example.test',
    MAIL_SMTP_HOST: '127.0.0.1',
    MAIL_SMTP_PORT: String(services.port('mail', SMTP_PORT)),
    MAIL_API_URL: `http://127.0.0.1:${String(services.port('mail', MAIL_API_PORT))}`,
    OIDC_CLIENT_SECRET: clientCredential,
    KEYCLOAK_ORIGIN: keycloakOrigin(services.port('keycloak', KEYCLOAK_PORT)),
    KEYCLOAK_ADMIN_USERNAME: keycloakAdminName,
    KEYCLOAK_ADMIN_PASSWORD: keycloakAdminCredential,
    DEMO_USER_PASSWORD: demoUserCredential,
  }),
  prepare: (_services, environment) => {
    execFileSync('pnpm', ['run', 'keycloak:import'], { env: { ...process.env, ...environment }, stdio: 'inherit' })
    execFileSync('pnpm', ['run', 'migrate'], { env: { ...process.env, ...environment }, stdio: 'inherit' })
    execFileSync('pnpm', ['run', 'seed:content'], { env: { ...process.env, ...environment }, stdio: 'inherit' })
  },
})
