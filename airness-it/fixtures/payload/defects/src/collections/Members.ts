import type { CollectionConfig } from 'payload'

export const Members: CollectionConfig = { slug: 'members', auth: { maxLoginAttempts: 5, lockTime: 600_000 },
  access: { create: () => false, read: () => false, update: () => false, delete: () => false,
    unlock: () => false }, fields: [] }
