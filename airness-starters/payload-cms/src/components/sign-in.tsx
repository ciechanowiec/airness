import type { ReactElement } from 'react'

// The admin panel's login page, below Payload's own heading. Native login is off, so Payload renders no form, and
// this is the one way in: a link to the sign-in endpoint, which sends the browser to the identity provider. A sign-in
// that failed comes back here with `?error=sign-in`, and the page says so without saying why, as the provider does.

/** The props Payload hands a component after the login form. */
interface SignInProperties {
  readonly searchParams?: Readonly<Record<string, string | string[] | undefined>> | undefined
}

/** The address the link sends the browser to. */
const SIGN_IN_ADDRESS: string = '/api/users/oidc/login'

/**
 * The sign-in link, with a notice when the previous attempt failed.
 * @param properties - what Payload hands the component.
 * @param properties.searchParams - the login page's query.
 * @returns the element.
 */
export const SignIn = ({ searchParams }: SignInProperties): ReactElement => (
  <div className="sign-in">
    {searchParams?.['error'] === undefined ? null : (
      <p className="sign-in__notice" role="alert">
        Signing in did not succeed. Try again, or ask an administrator for access.
      </p>
    )}
    {/* eslint-disable-next-line @next/next/no-html-link-for-pages -- an endpoint, not a page: only a full navigation follows its redirect to the identity provider */}
    <a className="btn btn--style-primary btn--size-large" href={SIGN_IN_ADDRESS}>
      Sign in
    </a>
  </div>
)
