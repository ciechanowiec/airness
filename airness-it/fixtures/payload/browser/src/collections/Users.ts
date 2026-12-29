// The site's accounts, signed in for the browser contract by an account's API key: in the Authorization header, or in a
// cookie, which the browser sweep carries into every context it opens. Native login stays off.
import type { CollectionConfig } from 'payload'
import { nobody } from '@/access'
import { fixtureSession } from '@/auth/fixture-session'
import { isProduction } from '@/lib/environment'

/** The admin accounts. */
export const Users: CollectionConfig = {
  slug: 'users',
  auth: {
    disableLocalStrategy: true,
    useAPIKey: true,
    strategies: [fixtureSession],
    cookies: { secure: isProduction(), sameSite: 'Lax' },
  },
  access: {
    read: nobody,
    create: nobody,
    update: nobody,
    delete: nobody,
    unlock: nobody,
  },
  fields: [{ name: 'name', type: 'text', required: true }],
}
