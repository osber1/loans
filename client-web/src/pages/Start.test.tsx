import { fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { ISSUER, openAddress, stubFetch, unreachable } from '../testing'
import { Start } from './Start'

let assign: ReturnType<typeof openAddress>

beforeEach(() => {
  sessionStorage.clear()
  assign = openAddress('/app/')
})

afterEach(() => {
  vi.unstubAllGlobals()
})

function logInButton() {
  return screen.getByRole<HTMLButtonElement>('button', { name: 'Log in' })
}

test('leads to the registration', () => {
  render(<Start />)

  expect(screen.getByRole('link', { name: 'Register' }).getAttribute('href')).toBe('#/register')
})

test('starts the login once', async () => {
  const { requests } = stubFetch()
  render(<Start />)

  fireEvent.click(logInButton())
  expect(logInButton().disabled).toBe(true)
  fireEvent.click(logInButton())

  await vi.waitFor(() => { expect(assign.mock.lastCall?.[0]).toContain('/openid-connect/auth?') })
  expect(requests(ISSUER)).toHaveLength(1)
})

test('shows that the login could not start and lets the client try again', async () => {
  stubFetch({ [ISSUER]: unreachable })
  render(<Start />)

  fireEvent.click(logInButton())

  expect((await screen.findByRole('alert')).textContent).toBe('Try again later.')
  expect(assign).not.toHaveBeenCalled()

  stubFetch()
  fireEvent.click(logInButton())

  expect(screen.queryByRole('alert')).toBeNull()
  await vi.waitFor(() => { expect(assign.mock.lastCall?.[0]).toContain('/openid-connect/auth?') })
})
