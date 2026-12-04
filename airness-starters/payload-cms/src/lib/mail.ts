// How the application's email leaves it, chosen once from the environment: by SMTP to the server MAIL_SMTP_HOST
// names, such as the Mailpit a developer's machine runs, or, where it names none, through the Amazon SES API.
//
// The SES client is told neither its region nor its credentials, so the AWS SDK finds both the way it always looks,
// which in Amazon Web Services are the region the ECS task runs in and the role it holds: no SMTP password exists
// anywhere. Neither transport is asked anything until an email is sent, so whether the server or the service answers
// never decides whether the application starts.
import { SESv2Client, SendEmailCommand } from '@aws-sdk/client-sesv2'
import { createTransport, type Transporter } from 'nodemailer'

import type { MailEnvironment, SmtpServer } from './environment'

// How long an email waits for a server, rather than nodemailer's two minutes.
const CONNECTING_MS: number = 5000
const WAITING_MS: number = 20_000

const smtpTransport = (server: SmtpServer): Transporter =>
  createTransport({
    host: server.host,
    port: server.port,
    secure: false,
    connectionTimeout: CONNECTING_MS,
    greetingTimeout: CONNECTING_MS,
    socketTimeout: WAITING_MS,
  })

const sesTransport = (): Transporter =>
  // eslint-disable-next-line sonarjs/no-clear-text-protocols -- the rule knows only the SES v1 shape of this transport, which sends every email through the HTTPS API of SES v2
  createTransport({ SES: { sesClient: new SESv2Client({}), SendEmailCommand } })

/**
 * The transport every email of the application leaves through.
 * @param mail - where the email comes from and how it leaves.
 * @returns an SMTP transport to the server the environment names, or the SES transport where it names none.
 */
export const mailTransport = (mail: MailEnvironment): Transporter =>
  mail.smtp === undefined ? sesTransport() : smtpTransport(mail.smtp)
