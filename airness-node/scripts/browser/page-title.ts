// The title of one page of a generated Next.js fixture. The fixtures share a root layout and its title, and two pages
// of one title fail `title-repeated`, so each page beneath the home page gets a layout of its own that names it: a
// page that runs in the browser cannot export its metadata itself.
import { mkdirSync, writeFileSync } from 'node:fs'
import path from 'node:path'

/**
 * Give one route of a fixture a title of its own.
 * @param appRoot the fixture's `src/app` directory.
 * @param route the route, without its leading slash.
 * @param title the title, the route itself unless another is given.
 */
export const writeTitle = (appRoot: string, route: string, title: string = route): void => {
  const folder: string = path.join(appRoot, route)
  mkdirSync(folder, { recursive: true })
  writeFileSync(
    path.join(folder, 'layout.tsx'),
    [
      `export const metadata = { title: ${JSON.stringify(title)} }`,
      'export default function Layout({ children }: { children: React.ReactNode }): React.ReactNode {',
      '  return children',
      '}',
      '',
    ].join('\n'),
  )
}
