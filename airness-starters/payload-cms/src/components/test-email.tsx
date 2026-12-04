import type { ReactElement } from 'react'

import { TEST_EMAIL_ADDRESS, TEST_EMAIL_PARAMETER } from '@/lib/test-email'

// The dashboard's test email, for an admin alone: a form that posts to the endpoint, which sends the admin a letter at
// their own address and comes back here saying how it went. A form rather than a script, so it works as a page does,
// and the notice is announced when the dashboard loads with it.

/**
 * The props Payload hands a component after the dashboard. The account carries only the fields its holder may read,
 * so an editor's comes without the roles.
 */
interface TestEmailProperties {
  readonly user?: { readonly roles?: readonly string[] | undefined } | null | undefined
  readonly searchParams?: Readonly<Record<string, string | string[] | undefined>> | undefined
}

const notice = (outcome: string | string[] | undefined): ReactElement | null => {
  if (outcome === 'sent') {
    return <p role="status">A test email is on its way to your address.</p>
  }
  if (outcome === 'failed') {
    return <p role="alert">The test email could not be sent. The log of the server says why.</p>
  }
  return null
}

/**
 * The test email section of the dashboard.
 * @param properties - what Payload hands the component.
 * @param properties.user - the signed-in account.
 * @param properties.searchParams - the dashboard's query.
 * @returns the section for an admin, and nothing for anybody else.
 */
export const TestEmail = ({ user, searchParams }: TestEmailProperties): ReactElement | null =>
  user?.roles?.includes('admin') === true ? (
    <section className="test-email">
      <h2>Email</h2>
      <p>Send yourself a test email to prove the application delivers email, such as after a deployment.</p>
      {notice(searchParams?.[TEST_EMAIL_PARAMETER])}
      <form action={TEST_EMAIL_ADDRESS} aria-label="Test email" method="post">
        <button className="btn btn--style-primary btn--size-medium" type="submit">
          Send me a test email
        </button>
      </form>
    </section>
  ) : null
