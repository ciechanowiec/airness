import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'

import { TestEmail } from '@/components/test-email'
import type { User } from '@/payload-types'

const accountWith = (role: User['roles'][number]): User => ({
  id: 1,
  collection: 'users',
  sub: 'subject',
  email: 'someone@example.test',
  name: 'Someone',
  roles: [role],
  updatedAt: '2026-01-01T00:00:00.000Z',
  createdAt: '2026-01-01T00:00:00.000Z',
})

describe('TestEmail', () => {
  it('offers an admin a test email, posted to the endpoint', () => {
    render(<TestEmail user={accountWith('admin')} />)
    const form: HTMLElement = screen.getByRole('form', { name: 'Test email' })
    expect(form.getAttribute('method')).toBe('post')
    expect(form.getAttribute('action')).toBe('/api/test-email')
    expect(screen.getByRole('button', { name: 'Send me a test email' }).getAttribute('type')).toBe('submit')
    expect(screen.queryByRole('status')).toBeNull()
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('offers an editor nothing', () => {
    render(<TestEmail user={accountWith('editor')} />)
    expect(screen.queryAllByRole('form')).toHaveLength(0)
  })

  it('offers nothing to an account whose roles its holder may not read, as Payload hands an editor', () => {
    render(<TestEmail user={{}} />)
    expect(screen.queryAllByRole('form')).toHaveLength(0)
  })

  it('says the test email is on its way once it was sent', () => {
    render(<TestEmail searchParams={{ 'test-email': 'sent' }} user={accountWith('admin')} />)
    expect(screen.getByRole('status').textContent).toBe('A test email is on its way to your address.')
  })

  it('alerts the admin when the test email could not be sent', () => {
    render(<TestEmail searchParams={{ 'test-email': 'failed' }} user={accountWith('admin')} />)
    expect(screen.getByRole('alert').textContent).toBe(
      'The test email could not be sent. The log of the server says why.',
    )
  })
})
