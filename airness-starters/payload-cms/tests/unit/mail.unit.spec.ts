import { SendEmailCommand } from '@aws-sdk/client-sesv2'
import type { Transporter } from 'nodemailer'
import { describe, expect, it } from 'vitest'

import { mailTransport } from '@/lib/mail'

const FROM: string = 'no-reply@example.test'

describe('mailTransport', () => {
  it('sends by SMTP to the server the environment names, without signing in', () => {
    const transport: Transporter = mailTransport({ from: FROM, smtp: { host: '127.0.0.1', port: 1025 } })
    expect(transport.transporter.name).toBe('SMTP')
    expect(transport.options).toMatchObject({ host: '127.0.0.1', port: 1025, secure: false })
  })

  it('sends through the Amazon SES API where the environment names no server', () => {
    const transport: Transporter = mailTransport({ from: FROM, smtp: undefined })
    expect(transport.transporter.name).toBe('SESTransport')
    expect(transport.options).toMatchObject({ SES: { SendEmailCommand } })
  })
})
