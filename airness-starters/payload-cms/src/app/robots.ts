// The rules a crawler reads at /robots.txt: the public site is open to it, while the admin panel, the API and the draft
// previews, which answer only an editor or a program, are not, and the sitemap names the pages to visit.
import type { MetadataRoute } from 'next'

import { loadServerEnvironment } from '@/lib/environment'

// Rendered per request, so the sitemap's address is on the origin the server runs at rather than the build's.
export const dynamic: 'force-dynamic' = 'force-dynamic'

export default function robots(): MetadataRoute.Robots {
  return {
    rules: { userAgent: '*', allow: '/', disallow: ['/admin', '/api', '/preview'] },
    sitemap: new URL('/sitemap.xml', loadServerEnvironment().serverUrl).href,
  }
}
