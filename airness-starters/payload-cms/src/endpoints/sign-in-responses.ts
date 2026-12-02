// The answers the sign-in endpoints give: a redirect, never cached, carrying the cookies it sets or removes.
import { isDevelopment } from '@/lib/environment'

const SEE_OTHER: number = 303

/** Where a sign-in that failed sends the browser, so the login page can say so. */
export const SIGN_IN_FAILED_PATH: string = '/admin/login?error=sign-in'

/**
 * A redirect that sets or removes cookies.
 * @param location - the absolute address to send the browser to.
 * @param cookies - the `Set-Cookie` values.
 * @returns the response.
 */
export const redirectWithCookies = (location: string, cookies: readonly string[]): Response => {
  const headers: Headers = new Headers({ Location: location, 'Cache-Control': 'no-store' })
  for (const cookie of cookies) {
    headers.append('Set-Cookie', cookie)
  }
  return new Response(null, { status: SEE_OTHER, headers })
}

/**
 * Whether the cookies a response sets are marked Secure, which a production build requires.
 * @returns true outside the development server.
 */
export const areCookiesSecure = (): boolean => !isDevelopment()
