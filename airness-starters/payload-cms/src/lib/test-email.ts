// The test email an admin sends to their own address from the dashboard, to prove the application delivers email the
// way it is deployed to send it, such as after a deployment: where the dashboard's form posts, the letter itself, and
// how the endpoint tells the dashboard how it went.
import { SITE_NAME } from './site'

/** The address the dashboard's form posts to. */
export const TEST_EMAIL_ADDRESS: string = '/api/test-email'

/** The query parameter the dashboard reads how the test email went from. */
export const TEST_EMAIL_PARAMETER: string = 'test-email'

/** How a test email went: taken by the server or the service it left through, or not. */
export type TestEmailOutcome = 'failed' | 'sent'

/** The subject line of the test email. */
export const TEST_EMAIL_SUBJECT: string = `${SITE_NAME} can send you email`

/** What the test email says. */
export const TEST_EMAIL_TEXT: string = `This is the test email you asked ${SITE_NAME} for. It arrived, so the application delivers its mail.`

/**
 * The dashboard, saying how the test email went.
 * @param outcome - how it went.
 * @returns the path and query of the dashboard.
 */
export const testEmailLanding = (outcome: TestEmailOutcome): string => `/admin?${TEST_EMAIL_PARAMETER}=${outcome}`
