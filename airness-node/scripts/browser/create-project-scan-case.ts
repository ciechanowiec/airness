// A page type only the project's own specification reaches, and a page linked only from a closed menu. The scan of the
// first has every pass judge it and changes nothing in the application, and the second fails the sweep.
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import path from 'node:path'
import { writeTitle } from '#browser/page-title'

const ARGUMENT_OFFSET: number = 2
const [directory, mode]: readonly (string | undefined)[] = process.argv.slice(ARGUMENT_OFFSET)
if (directory === undefined || !['defects', 'valid', 'menu'].includes(mode ?? '')) {
  throw new Error('Expected a fixture directory and defects, valid or menu mode')
}
const app: string = path.join(directory, 'src/app')
const write = (file: string, source: string): void => {
  const target: string = path.join(app, file)
  mkdirSync(path.dirname(target), { recursive: true })
  writeFileSync(target, `${source}\n`)
}
const layout: string = path.join(app, 'layout.tsx')
writeFileSync(
  layout,
  readFileSync(layout, 'utf8').replace('<body>{children}</body>', '<body><main>{children}</main></body>'),
)
const menuLink: string = '<a href="/notes/two">Second note</a>'
write(
  'page.tsx',
  `"use client"
import { useState } from 'react'
export default function Page() {
  const [opened, setOpened] = useState(false)
  return <><h1>Project scans</h1><p><a href="/notes/one">First note</a></p>
  <button type="button" {...{ 'aria-expanded': opened }} aria-controls="menu" onClick={() => setOpened(!opened)}>
Menu</button>
  <div id="menu"${mode === 'menu' ? `>{opened && ${menuLink}}` : ` hidden={!opened}>${menuLink}`}
  {opened && <a href="/api/votes">Votes, which are no page</a>}</div></>
}`,
)
write(
  'notes/[slug]/page.tsx',
  `type Note = { readonly params: Promise<{ readonly slug: string }> }
export async function generateMetadata({ params }: Note) { return { title: \`Note \${(await params).slug}\` } }
export default function Page() { return <h1>A note</h1> }`,
)
// The vote fails its page with an uncaught error when its request does not arrive, as a script without a catch does.
write(
  'items/[slug]/page.tsx',
  `"use client"
export default function Page() {
  return <><h1>An item</h1>
  <button type="button"${mode === 'defects' ? ' className="faint"' : ''} onClick={async (event) => {
    event.currentTarget.textContent = 'Voted'
    await fetch('/api/votes', { method: 'POST' })
  }}>Vote</button>
  ${mode === 'defects' ? '<p style={{ cursor: "pointer" }}>Nothing happens here</p>' : ''}</>
}`,
)
writeTitle(app, 'items/[slug]', 'An item')
write(
  'api/votes/route.ts',
  `const votes = { count: 0 }
export const dynamic = 'force-dynamic'
export function GET() { return Response.json(votes, { headers: { 'Cache-Control': 'no-store' } }) }
export function POST() { votes.count += 1; return Response.json(votes) }`,
)
// A step of a form knows that the form was begun only from the storage of its tab, so its address alone leads home.
write(
  'steps/[step]/page.tsx',
  `"use client"
import { useRouter } from 'next/navigation'
import { useEffect } from 'react'
export default function Page() {
  const router = useRouter()
  useEffect(() => { if (sessionStorage.getItem('begun') === null) router.replace('/') }, [router])
  return <h1>A step</h1>
}`,
)
writeTitle(app, 'steps/[step]', 'A step')
const styles: string = path.join(app, 'globals.css')
writeFileSync(
  styles,
  `${readFileSync(styles, 'utf8')}.faint:focus-visible { outline: 2px solid #f4f4f4; outline-offset: 2px; }\n`,
)
const specifications: string = path.join(directory, 'tests/e2e')
mkdirSync(specifications, { recursive: true })
writeFileSync(
  path.join(specifications, 'item.e2e.spec.ts'),
  `
import { expect, test } from '@playwright/test'
import { expectSweptPage } from '@airness/node/a11y'
test('scans an item and leaves its votes alone', async ({ page }) => {
  const slug: string = 'one'
  await page.goto(\`/items/\${slug}\`)
  await expect(page.getByRole('heading', { name: 'An item' })).toBeVisible()
  await expectSweptPage(page)
  await expect(page.getByRole('button', { name: 'Vote' })).toBeVisible()
  const votes = await page.request.get('/api/votes')
  expect(await votes.json()).toEqual({ count: 0 })
  await page.getByRole('button', { name: 'Vote' }).click()
  await expect.poll(async () => await (await page.request.get('/api/votes')).json()).toEqual({ count: 1 })
})
test('scans a step only its own tab can open', async ({ page }) => {
  const step: string = 'two'
  await page.goto('/')
  await page.evaluate(() => { sessionStorage.setItem('begun', 'yes') })
  await page.goto(\`/steps/\${step}\`)
  await expect(page.getByRole('heading', { name: 'A step' })).toBeVisible()
  await expectSweptPage(page)
})
`,
)
