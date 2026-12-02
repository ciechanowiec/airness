import type { CollectionConfig } from 'payload'

import { admins, adminsOrEditors, nobody, systemOrAdminsFieldLevel, systemOrAdminsOrSelf } from '@/access'
import { systemOnly, systemOnlyField } from '@/access/system'
import { oidcSession } from '@/auth/session-strategy'
import { callbackEndpoint } from '@/endpoints/oidc-callback'
import { signInEndpoint } from '@/endpoints/oidc-login'
import { signOutEndpoint } from '@/endpoints/oidc-logout'
import { auditAccountChange, auditAccountDeletion, auditLogout } from '@/hooks/audit'
import { endSessionOnLogout, endSessionsOfAccount, keepSessionOnRefresh, sessionExpiryOnMe } from '@/hooks/session'
import { isDevelopment } from '@/lib/environment'
import { sessionCookie } from '@/lib/session-cookie'

// The accounts of the people who use the admin panel. Native login is off: everyone signs in through the identity
// provider, which is where people, their credentials and their roles are managed. An account is created at its first
// sign-in and brought up to date at every sign-in and every renewal of its session, so nothing about it is edited here;
// an admin may delete one, which ends its sessions, and the provider decides whether it may sign in again.
export const Users: CollectionConfig = {
  slug: 'users',
  admin: {
    useAsTitle: 'email',
    defaultColumns: ['name', 'email', 'roles', 'createdAt'],
  },
  auth: {
    disableLocalStrategy: true,
    strategies: [oidcSession],
    cookies: sessionCookie(isDevelopment()),
    // Payload issues no token of its own here; the refresh hook answers with an empty one.
    removeTokenFromResponses: true,
  },
  access: {
    create: systemOnly,
    read: systemOrAdminsOrSelf,
    update: systemOnly,
    delete: admins,
    unlock: nobody,
    // Only admins and editors may access the admin panel.
    admin: adminsOrEditors,
  },
  endpoints: [signInEndpoint, callbackEndpoint, signOutEndpoint],
  hooks: {
    me: [sessionExpiryOnMe],
    refresh: [keepSessionOnRefresh],
    afterChange: [auditAccountChange],
    beforeDelete: [endSessionsOfAccount],
    afterDelete: [auditAccountDeletion],
    afterLogout: [endSessionOnLogout, auditLogout],
  },
  fields: [
    {
      name: 'sub',
      label: 'Identity provider subject',
      type: 'text',
      required: true,
      unique: true,
      index: true,
      access: {
        create: systemOnlyField,
        update: systemOnlyField,
      },
      admin: {
        readOnly: true,
      },
    },
    {
      name: 'email',
      type: 'email',
      required: true,
      index: true,
      access: {
        create: systemOnlyField,
        update: systemOnlyField,
      },
      admin: {
        readOnly: true,
      },
    },
    {
      name: 'name',
      type: 'text',
      required: true,
      access: {
        create: systemOnlyField,
        update: systemOnlyField,
      },
      admin: {
        readOnly: true,
      },
    },
    {
      name: 'roles',
      type: 'select',
      hasMany: true,
      required: true,
      defaultValue: ['user'],
      options: ['admin', 'editor', 'user'],
      access: {
        // Roles come from the identity provider; only an admin reads them, and only a sign-in changes them.
        read: systemOrAdminsFieldLevel,
        create: systemOnlyField,
        update: systemOnlyField,
      },
      admin: {
        readOnly: true,
      },
    },
  ],
}
