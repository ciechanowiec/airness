import type { Metadata } from 'next'
import { headers } from 'next/headers'
import { redirect } from 'next/navigation'
import { getPayload } from 'payload'
import config from '@/payload.config'

export const metadata: Metadata = { title: 'Your account' }

const CONTENT_PADDING: number = 32

/** The one page behind a sign-in, which every signed-in account opens and a stranger is sent away from. */
export default async function Page(): Promise<React.JSX.Element> {
  const payload: Awaited<ReturnType<typeof getPayload>> = await getPayload({ config })
  const { user } = await payload.auth({ headers: await headers() })
  if (user === null) {
    redirect('/')
  }
  return (
    <main style={{ padding: CONTENT_PADDING }}>
      <h1>Your account</h1>
      <p>You are signed in.</p>
    </main>
  )
}
