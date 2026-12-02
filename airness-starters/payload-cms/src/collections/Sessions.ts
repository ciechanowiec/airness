import type { CollectionConfig } from 'payload'

import { systemOnly } from '@/access/system'

// The sessions a sign-in opens (see `src/auth/sessions.ts`). Only the application's own server code reads or writes
// them, so no caller of the API, an administrator included, sees an identifier hash or a provider token.
export const Sessions: CollectionConfig = {
  slug: 'sessions',
  admin: {
    hidden: true,
  },
  access: {
    create: systemOnly,
    read: systemOnly,
    update: systemOnly,
    delete: systemOnly,
  },
  fields: [
    {
      name: 'identifierHash',
      type: 'text',
      required: true,
      unique: true,
      index: true,
    },
    {
      name: 'user',
      type: 'relationship',
      relationTo: 'users',
      required: true,
      index: true,
    },
    {
      name: 'expiresAt',
      type: 'date',
      required: true,
    },
    {
      name: 'idleUntil',
      type: 'date',
      required: true,
    },
    {
      name: 'accessExpiresAt',
      type: 'date',
      required: true,
    },
    {
      name: 'refreshToken',
      type: 'text',
      required: true,
    },
    {
      name: 'idToken',
      type: 'text',
      required: true,
    },
  ],
}
