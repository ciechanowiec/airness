// Runs one command against services of its own, which the harness wraps around every test, build and
// browser gate of this project.
//
// The application reads its database from APP_DATABASE_URL, _USERNAME and _PASSWORD, signs people in through the
// identity provider OIDC_ISSUER names, stores files in the bucket APP_STORAGE_* names and has their pictures
// rendered by the server APP_IMAGES_* names, and sends its email by SMTP to the server MAIL_SMTP_* names. Each
// invocation starts a disposable PostgreSQL, RustFS, imgproxy, Keycloak and Mailpit through the harness's services
// helper, on a network of the run's own, named for this run and published on loopback ports Docker chooses, with
// credentials of this run's own. Once all of them answer, the realm the
// application signs in through is created for the origin the application is served on; then the command runs with
// those values, and with the provider's admin access and the demo users' password in the variables the end-to-end
// tests read. The containers are removed afterwards, also when the run is stopped or killed. imgproxy reads the
// bucket over that network. The images are the ones compose.yaml and the Java test suite run.
import { execFileSync } from 'node:child_process'
import { randomBytes } from 'node:crypto'
import { randomSecret, withServices } from '@airness/node/services'
import { CLIENT_ID, KEYCLOAK_IMAGE, KEYCLOAK_PORT, KEYCLOAK_READY, REALM } from './keycloak'

const DATABASE: string = 'starter'
const USER: string = 'starter'
const databaseCredential: string = randomSecret()
// The origin the application is served on, which the realm sends a browser back to after it signs in. The
// end-to-end gate names the origin it serves the application on, in the variable package.json lists under
// airness.serverUrlVariables, and that one is kept; every other command runs where the declared origin stands in.
const SERVER_URL_VARIABLE: string = 'APP_ORIGIN'
const DECLARED_SERVER_URL: string = 'http://127.0.0.1:18080'
const serverUrl: string = process.env[SERVER_URL_VARIABLE] ?? DECLARED_SERVER_URL
const keycloakAdminName: string = 'bootstrap-admin'
const keycloakAdminCredential: string = randomSecret()
const clientCredential: string = randomSecret()
const demoUserCredential: string = randomSecret()
const BUCKET: string = 'starter'
const STORAGE_KEY: string = 'starter'
const STORAGE_PORT: number = 9000
const storageCredential: string = randomSecret()
// imgproxy reads its signing key and salt as hexadecimal.
const SIGNING_BYTES: number = 32
const signingKey: string = randomBytes(SIGNING_BYTES).toString('hex')
const signingSalt: string = randomBytes(SIGNING_BYTES).toString('hex')
// imgproxy reaches RustFS by its name on the run's private network, which no other machine can join.
const STORAGE_ON_NETWORK: string = `http://objects:${String(STORAGE_PORT)}`
// The port Mailpit takes letters on, inside its container.
const SMTP_PORT: string = '1025/tcp'

const keycloakOrigin = (port: number): string => `http://localhost:${String(port)}`

process.exitCode = await withServices({
  project: 'starter-verification',
  network: true,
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
      alias: 'objects',
      image: 'rustfs/rustfs:1.0.7',
      environment: { RUSTFS_ACCESS_KEY: STORAGE_KEY, RUSTFS_SECRET_KEY: storageCredential },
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
      ports: [SMTP_PORT],
      ready: ['/mailpit', 'readyz'],
    },
    {
      key: 'images',
      alias: 'images',
      image: 'darthsim/imgproxy:v4.0.25',
      environment: {
        IMGPROXY_KEY: signingKey,
        IMGPROXY_SALT: signingSalt,
        IMGPROXY_USE_S3: 'true',
        IMGPROXY_S3_ENDPOINT: STORAGE_ON_NETWORK,
        IMGPROXY_S3_REGION: 'us-east-1',
        IMGPROXY_S3_ALLOWED_BUCKETS: BUCKET,
        AWS_ACCESS_KEY_ID: STORAGE_KEY,
        AWS_SECRET_ACCESS_KEY: storageCredential,
        IMGPROXY_ALLOWED_SOURCES: 's3://',
        IMGPROXY_KEEP_COPYRIGHT: 'false',
        IMGPROXY_MAX_SRC_FILE_SIZE: '26214400',
        IMGPROXY_ENABLE_DEBUG_HEADERS: 'true',
      },
      ports: ['8080/tcp'],
      ready: ['imgproxy', 'health'],
    },
  ],
  // Keycloak takes longer to start than the other services together.
  readyTimeoutMs: 240_000,
  environment: (services) => ({
    APP_DATABASE_URL: `jdbc:postgresql://127.0.0.1:${String(services.port('db', '5432/tcp'))}/${DATABASE}`,
    APP_DATABASE_USERNAME: USER,
    APP_DATABASE_PASSWORD: databaseCredential,
    APP_STORAGE_ENDPOINT: `http://127.0.0.1:${String(services.port('objects', '9000/tcp'))}`,
    APP_STORAGE_BUCKET: BUCKET,
    APP_STORAGE_ACCESS_KEY: STORAGE_KEY,
    APP_STORAGE_SECRET_KEY: storageCredential,
    APP_IMAGES_URL: `http://127.0.0.1:${String(services.port('images', '8080/tcp'))}`,
    APP_IMAGES_KEY: signingKey,
    APP_IMAGES_SALT: signingSalt,
    MAIL_FROM: 'no-reply@example.test',
    MAIL_SMTP_HOST: '127.0.0.1',
    MAIL_SMTP_PORT: String(services.port('mail', SMTP_PORT)),
    [SERVER_URL_VARIABLE]: serverUrl,
    OIDC_ISSUER: `${keycloakOrigin(services.port('keycloak', KEYCLOAK_PORT))}/realms/${REALM}`,
    OIDC_CLIENT_ID: CLIENT_ID,
    OIDC_CLIENT_SECRET: clientCredential,
    KEYCLOAK_ORIGIN: keycloakOrigin(services.port('keycloak', KEYCLOAK_PORT)),
    KEYCLOAK_ADMIN_USERNAME: keycloakAdminName,
    KEYCLOAK_ADMIN_PASSWORD: keycloakAdminCredential,
    DEMO_USER_PASSWORD: demoUserCredential,
  }),
  prepare: (_services, environment) => {
    execFileSync('pnpm', ['run', 'keycloak:import'], { env: { ...process.env, ...environment }, stdio: 'inherit' })
  },
})
