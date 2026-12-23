import { fireEvent, render, screen } from '@testing-library/react'
import { StrictMode } from 'react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { Session, useClient } from './Session'
import { CLIENT, ISSUER, json, newTokens, openAddress, storeTokens, stubFetch, TOKEN_URL } from './testing'

let assign: ReturnType<typeof openAddress>

beforeEach(() => {
  sessionStorage.clear()
  assign = openAddress('/app/')
})

afterEach(() => {
  vi.unstubAllGlobals()
})

function Name() {
  return <p>Client: {useClient()?.email ?? 'nobody'}</p>
}

function renderSession() {
  render(<StrictMode><Session><Name /></Session></StrictMode>)
}

test('nobody is logged in without a token', async () => {
  stubFetch()

  renderSession()

  await screen.findByText('Client: nobody')
  expect(screen.queryByRole('button', { name: 'Log out' })).toBeNull()
})

test('shows the name of the client and logs out', async () => {
  storeTokens()
  stubFetch({ '/api/v1/me': () => json(200, CLIENT) })

  renderSession()

  await screen.findByText('Client: ona@example.com')
  expect(screen.getByRole('banner').textContent).toContain('Ona Onaitė')
  fireEvent.click(screen.getByRole('button', { name: 'Log out' }))
  await vi.waitFor(() => { expect(assign.mock.lastCall?.[0]).toContain('/openid-connect/logout?') })
})

test('finishes the login once although effects run twice', async () => {
  sessionStorage.setItem('login', JSON.stringify({ state: 's', verifier: 'v', returnTo: '#/loans' }))
  assign = openAddress('/app/?code=c&state=s')
  const { requests } = stubFetch({ '/api/v1/me': () => json(200, CLIENT), [TOKEN_URL]: () => newTokens(1) })

  renderSession()

  await screen.findByText('Client: ona@example.com')
  expect(requests(TOKEN_URL)).toHaveLength(1)
})

test('staff see who the website is for and can log out', async () => {
  storeTokens()
  stubFetch({ '/api/v1/me': () => json(403, { detail: 'Your account doesn\'t have the role this needs.' }) })

  renderSession()

  await screen.findByText('This website is for clients')
  expect(screen.getAllByRole('button', { name: 'Log out' })).toHaveLength(1)
  expect(screen.queryByText(/^Client:/)).toBeNull()
  expect(assign).not.toHaveBeenCalled()
})

test.each(['/app/?error=server_error&state=s', '/app/?code=c&state=old'])(
  '%s shows an error and logs in only on request', async (address) => {
    assign = openAddress(address)
    stubFetch()

    renderSession()

    expect((await screen.findByRole('alert')).textContent).toBe('Try again later.')
    expect(assign).not.toHaveBeenCalled()
    fireEvent.click(screen.getByRole('button', { name: 'Log in' }))
    await vi.waitFor(() => { expect(assign.mock.lastCall?.[0]).toContain(`${ISSUER}/protocol/openid-connect/auth?`) })
  })

test('a failed load can be tried again', async () => {
  storeTokens()
  let works = false
  stubFetch({ '/api/v1/me': () => works ? json(200, CLIENT) : json(503, { detail: 'The database is unavailable. Try again later.' }) })
  renderSession()
  expect((await screen.findByRole('alert')).textContent).toBe('The database is unavailable. Try again later.')

  works = true
  fireEvent.click(screen.getByRole('button', { name: 'Try again' }))

  await screen.findByText('Client: ona@example.com')
})
