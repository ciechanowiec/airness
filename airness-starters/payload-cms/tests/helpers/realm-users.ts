// The realm users the specs sign in as, and the run's values they read, which `scripts/with-services.ts` sets.

/** A user of the realm, by the credentials its login form takes. */
export interface ProviderUser {
  readonly username: string
  readonly credential: string
}

export const required = (name: string): string => {
  const value: string | undefined = process.env[name]
  if (value === undefined || value === '') {
    throw new Error(`${name} is not set: run the specs through scripts/with-services.ts`)
  }
  return value
}

/**
 * One of the demo users the realm describes.
 * @param username - `admin` or `editor`.
 * @returns the user.
 */
export const demoUser = (username: 'admin' | 'editor'): ProviderUser => ({
  username,
  credential: required('DEMO_USER_PASSWORD'),
})
