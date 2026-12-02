import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'

import { SignIn } from '@/components/sign-in'
import { SignOutButton } from '@/components/sign-out-button'

describe('SignIn', () => {
  it('links the login page to the identity provider', () => {
    render(<SignIn />)
    expect(screen.getByRole('link', { name: 'Sign in' }).getAttribute('href')).toBe('/api/users/oidc/login')
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('says the previous sign-in failed, without saying why', () => {
    render(<SignIn searchParams={{ error: 'sign-in' }} />)
    expect(screen.getByRole('alert').textContent).toBe(
      'Signing in did not succeed. Try again, or ask an administrator for access.',
    )
  })
})

describe('SignOutButton', () => {
  it('posts to the sign-out endpoint, so no link elsewhere can sign a user out', () => {
    render(<SignOutButton />)
    const form: HTMLElement = screen.getByRole('form', { name: 'Log out' })
    expect(form.getAttribute('method')).toBe('post')
    expect(form.getAttribute('action')).toBe('/api/users/oidc/logout')
    expect(screen.getByRole('button', { name: 'Log out' })).toBeDefined()
  })
})
