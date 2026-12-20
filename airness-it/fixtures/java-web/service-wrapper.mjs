import { createRequire } from 'node:module'
import { pathToFileURL } from 'node:url'

const located = createRequire(`${process.env.AIRNESS_IT_FIXTURE}/package.json`).resolve('@airness/node/services')
const services = await import(pathToFileURL(located).href)
const secret = services.randomSecret()
process.exitCode = await services.withServices({
  project: process.env.AIRNESS_IT_SERVICES_PROJECT,
  containers: [
    {
      key: 'db',
      image: 'postgres:18-alpine',
      environment: { POSTGRES_PASSWORD: secret },
      ports: ['5432/tcp'],
      ready: ['pg_isready', '--host=127.0.0.1', '--username=postgres'],
    },
  ],
  environment: (running) => ({ IT_DATABASE_PORT: String(running.port('db', '5432/tcp')) }),
})
