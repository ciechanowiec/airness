import type { ReactElement } from 'react'

// The admin panel's log-out control, in place of Payload's own, which would end the session here alone and leave the
// identity provider's session open, so the next sign-in would pass without asking for anything. A form rather than a
// link, so that only a POST from this origin signs a user out, never a link another site plants.

/** The address the form posts to. */
const SIGN_OUT_ADDRESS: string = '/api/users/oidc/logout'

/**
 * The log-out control.
 * @returns the element.
 */
export const SignOutButton = (): ReactElement => (
  <form action={SIGN_OUT_ADDRESS} aria-label="Log out" className="sign-out" method="post">
    <button className="btn btn--style-secondary btn--size-small" type="submit">
      Log out
    </button>
  </form>
)
