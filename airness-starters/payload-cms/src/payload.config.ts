import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { postgresAdapter } from '@payloadcms/db-postgres'
import { nodemailerAdapter } from '@payloadcms/email-nodemailer'
import { lexicalEditor } from '@payloadcms/richtext-lexical'
import { s3Storage } from '@payloadcms/storage-s3'
import { buildConfig } from 'payload'
import sharp from 'sharp'
import { AuditEvents } from './collections/AuditEvents'
import { Categories } from './collections/Categories'
import { Media } from './collections/Media'
import { Posts } from './collections/Posts'
import { Sessions } from './collections/Sessions'
import { Users } from './collections/Users'
import { healthEndpoint } from './endpoints/health'
import { testEmailEndpoint } from './endpoints/test-email'
import { SiteSettings } from './globals/SiteSettings'
import { loadServerEnvironment, type ServerEnvironment } from './lib/environment'
import { mailTransport } from './lib/mail'
import { SITE_NAME } from './lib/site'
import { s3ClientConfig } from './lib/storage'
import { migrations } from './migrations'

const filename: string = fileURLToPath(import.meta.url)
const dirname: string = path.dirname(filename)

// Fail fast: never boot with a missing signing secret, database connection, upload storage, identity provider or sender.
const environment: ServerEnvironment = loadServerEnvironment()

export default buildConfig({
  admin: {
    user: Users.slug,
    // Payload's own avatar, rather than the default Gravatar, which would send a hash of every editor's email to a
    // third party and which the content security policy refuses to load.
    avatar: 'default',
    importMap: {
      baseDir: path.resolve(dirname),
    },
    // Native login is off, so the login page shows the way to the identity provider, and logging out signs out there
    // too (see the two components).
    components: {
      afterLogin: ['@/components/sign-in#SignIn'],
      // An admin sends a test email to their own address from the dashboard (see the component).
      afterDashboard: ['@/components/test-email#TestEmail'],
      logout: {
        Button: '@/components/sign-out-button#SignOutButton',
      },
    },
  },
  collections: [Posts, Categories, Media, Users, Sessions, AuditEvents],
  globals: [SiteSettings],
  // The health check a load balancer and the container runtime ask, which answers whether the database does, and the
  // test email an admin sends to their own address.
  endpoints: [healthEndpoint, testEmailEndpoint],
  // Every email leaves by SMTP or through Amazon SES, as src/lib/mail.ts decides from the environment. Nothing asks
  // the server or the service at startup, so whether it answers never decides whether the application starts.
  email: nodemailerAdapter({
    defaultFromAddress: environment.mail.from,
    defaultFromName: SITE_NAME,
    transport: mailTransport(environment.mail),
    skipVerify: true,
  }),
  editor: lexicalEditor(),
  secret: environment.payloadSecret,
  // Explicit allowlist instead of the permissive default.
  cors: [environment.serverUrl],
  csrf: [environment.serverUrl],
  // Guard against over-fetching / deeply nested population.
  defaultDepth: 1,
  maxDepth: 3,
  typescript: {
    outputFile: path.resolve(dirname, 'payload-types.ts'),
  },
  db: postgresAdapter({
    pool: {
      connectionString: environment.databaseUrl,
    },
    // The schema comes from the committed migrations in src/migrations, applied by `pnpm run migrate`,
    // rather than from a boot-time push nothing in the repository records.
    push: false,
    // A production server applies the pending committed migrations when Payload starts, so a fresh database gets
    // its schema without a step the image cannot run: the standalone image carries neither the Payload CLI nor
    // src/migrations. A development server and `pnpm run migrate` keep applying them through the CLI.
    prodMigrations: migrations,
  }),
  sharp,
  // The plugin turns local storage off for the collections it handles. The client reaches RustFS or Amazon S3, as
  // src/lib/storage.ts decides from the environment.
  plugins: [
    s3Storage({
      collections: { media: true },
      bucket: environment.storage.bucket,
      config: s3ClientConfig(environment.storage),
    }),
  ],
})
