import { act, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from './App'
import { CLIENT, currentAddress, ISSUER, json, openAddress, storeTokens, stubFetch, unreachable } from './testing'

beforeEach(() => {
  sessionStorage.clear()
})

afterEach(() => {
  vi.unstubAllGlobals()
})

function renderAt(address: string) {
  const assign = openAddress(address)
  stubFetch({ '/api/v1/me': () => json(200, CLIENT) })
  render(<App />)
  return assign
}

async function heading() {
  return (await screen.findByRole('heading', { level: 1 })).textContent
}

test.each([
  ['/app/', 'Loans'],
  ['/app/#/', 'Loans'],
  ['/app/#/register', 'Register'],
  ['/app/#/something', 'Loans'],
  ['/app/#/loans/abc', 'Loans'],
])('%s shows "%s" without a login', async (address, title) => {
  const assign = renderAt(address)

  expect(await heading()).toBe(title)
  expect(assign).not.toHaveBeenCalled()
})

test.each([
  ['/app/#/loans', 'Your loans'],
  ['/app/#/loans/new', 'Take a loan'],
  ['/app/#/loans/7', 'Loan 7'],
])('%s shows "%s" to a client', async (address, title) => {
  storeTokens()
  renderAt(address)

  expect(await heading()).toBe(title)
})

test.each(['/app/', '/app/#/', '/app/#/something'])('%s leads a client to the loans', async (address) => {
  storeTokens()
  renderAt(address)

  await vi.waitFor(() => { expect(currentAddress()).toBe('/app/#/loans') })
  expect(await heading()).toBe('Your loans')
})

test.each(['#/loans', '#/loans/new', '#/loans/7'])('%s starts the login and comes back', async (address) => {
  const assign = renderAt(`/app/${address}`)

  await vi.waitFor(() => { expect(assign.mock.lastCall?.[0]).toContain('/openid-connect/auth?') })
  expect(sessionStorage.getItem('login')).toContain(`"${address}"`)
})

test('a loan page has a button to log in when Keycloak could not be reached', async () => {
  const assign = openAddress('/app/#/loans')
  stubFetch({ [ISSUER]: unreachable })
  render(<App />)
  expect((await screen.findByRole('alert')).textContent).toBe('Try again later.')

  stubFetch()
  fireEvent.click(screen.getByRole('button', { name: 'Log in' }))

  await vi.waitFor(() => { expect(assign.mock.lastCall?.[0]).toContain('/openid-connect/auth?') })
})

test('follows the address', async () => {
  storeTokens()
  renderAt('/app/#/loans')
  await screen.findByText('Your loans')

  act(() => { location.hash = '#/loans/8' })

  await screen.findByText('Loan 8')
})
