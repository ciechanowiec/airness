// Creates the realm in the Keycloak `scripts/with-services.ts` started (run via `pnpm run keycloak:import`), from the
// values that script hands over: Keycloak's origin and bootstrap administrator, the application's origin, the client
// secret and the demo users' password, each of this run's own.
import { importRealm } from './keycloak'

const required = (name: string): string => {
  const value: string | undefined = process.env[name]
  if (value === undefined || value === '') {
    throw new Error(`${name} is required to create the Keycloak realm`)
  }
  return value
}

await importRealm(
  {
    origin: required('KEYCLOAK_ORIGIN'),
    username: required('KEYCLOAK_ADMIN_USERNAME'),
    credential: required('KEYCLOAK_ADMIN_PASSWORD'),
  },
  {
    APP_ORIGIN: new URL(required('NEXT_PUBLIC_SERVER_URL')).origin,
    OIDC_CLIENT_SECRET: required('OIDC_CLIENT_SECRET'),
    DEMO_USER_PASSWORD: required('DEMO_USER_PASSWORD'),
  },
)
console.info('[keycloak] The realm exists.')
