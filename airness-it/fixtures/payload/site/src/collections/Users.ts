// The accounts of the admin panel. Native login is off, as the Payload layer requires: an account here authenticates
// with an API key, which the browser contract signs in by, and whose session cookie, were Payload to set one, travels
// over HTTPS alone in production.
import type { CollectionConfig } from 'payload'
import { nobody } from '@/access'
import { isProduction } from '@/lib/environment'

/** The admin accounts. */
export const Users: CollectionConfig = {
  slug: 'users',
  auth: {
    disableLocalStrategy: true,
    useAPIKey: true,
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
