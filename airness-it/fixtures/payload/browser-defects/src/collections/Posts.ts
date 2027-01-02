// The published posts, with the update rule that forgot to ask who the account is and a title only
// editors should read.
import type { Access, CollectionConfig } from 'payload'
import { anyone, nobody } from '@/access'

const signedIn: Access = ({ req }): boolean => req.user !== null

/** The blog posts. */
export const Posts: CollectionConfig = {
  slug: 'posts',
  versions: true,
  access: {
    read: anyone,
    create: nobody,
    update: signedIn,
    delete: nobody,
    readVersions: nobody,
  },
  fields: [{ name: 'title', type: 'text', label: 'Title (for editors)', required: true }],
}
