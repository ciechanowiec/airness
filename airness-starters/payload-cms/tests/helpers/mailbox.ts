// The email the application sent, read through the API of the Mailpit the run's services start, and the switch that
// makes Mailpit refuse every email, so a spec sees what the application does when a server does not take one.

/** One email, as Mailpit lists it. */
export interface Letter {
  /** The sender's display name. */
  readonly fromName: string
  /** The sender's address. */
  readonly from: string
  /** The addresses it was sent to. */
  readonly to: readonly string[]
  readonly subject: string
}

const mailbox = (path: string): string => {
  const origin: string | undefined = process.env['MAIL_API_URL']
  if (origin === undefined) {
    throw new Error('MAIL_API_URL is not set: run the specs inside scripts/with-services.ts')
  }
  return `${origin}/api/v1${path}`
}

const field = (value: unknown, name: string): unknown =>
  typeof value === 'object' && value !== null ? Reflect.get(value, name) : undefined

const text = (value: unknown): string => (typeof value === 'string' ? value : '')

const letterOf = (message: unknown): Letter => {
  const recipients: unknown = field(message, 'To')
  return {
    fromName: text(field(field(message, 'From'), 'Name')),
    from: text(field(field(message, 'From'), 'Address')),
    to: Array.isArray(recipients)
      ? recipients.map((recipient: unknown): string => text(field(recipient, 'Address')))
      : [],
    subject: text(field(message, 'Subject')),
  }
}

const lettersOf = (body: unknown): readonly Letter[] => {
  const messages: unknown = field(body, 'messages')
  if (!Array.isArray(messages)) {
    throw new TypeError('Mailpit answered without a list of messages')
  }
  return messages.map((message: unknown): Letter => letterOf(message))
}

/**
 * Every email sent to an address, newest first.
 * @param address - the recipient.
 * @returns the emails.
 */
export const lettersTo = async (address: string): Promise<readonly Letter[]> => {
  const query: string = encodeURIComponent(`to:"${address}"`)
  const response: Response = await fetch(mailbox(`/search?query=${query}`))
  return lettersOf(await response.json())
}

const refusing = async (probability: number): Promise<void> => {
  const response: Response = await fetch(mailbox('/chaos'), {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ Recipient: { ErrorCode: 451, Probability: probability } }),
  })
  if (!response.ok) {
    throw new Error(`Mailpit refused the switch: ${String(response.status)}`)
  }
}

const ALWAYS: number = 100
const NEVER: number = 0

/**
 * Run a step while Mailpit refuses every email, and let it take them again afterwards.
 * @param step - what runs while it refuses.
 * @returns what the step returned.
 */
export const whileRefusing = async <T>(step: () => Promise<T>): Promise<T> => {
  await refusing(ALWAYS)
  try {
    return await step()
  } finally {
    await refusing(NEVER)
  }
}
