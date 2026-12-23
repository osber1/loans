import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { accessToken, finishLogin, login, logout } from './auth'
import {
  currentAddress, form, ISSUER, json, newTokens, openAddress, storeTokens, stubFetch, TOKEN_URL, unreachable,
} from './testing'

const TRY_AGAIN = { name: 'ApiError', messages: ['Try again later.'] }

let assign: ReturnType<typeof openAddress>

beforeEach(() => {
  sessionStorage.clear()
  assign = openAddress('/app/')
})

afterEach(() => {
  vi.useRealTimers()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

function sentTo() {
  return new URL(assign.mock.lastCall![0])
}

async function comeBackFromKeycloak(from: string) {
  assign = openAddress(from)
  stubFetch()
  await login()
  const state = sentTo().searchParams.get('state')!
  assign = openAddress(`/app/?state=${state}&session_state=s&iss=i&code=code-1`)
}

test('login sends the S256 challenge of the stored verifier without crypto.subtle', async () => {
  // The example of RFC 7636, appendix B
  const random = [116, 24, 223, 180, 151, 153, 224, 37, 79, 250, 96, 125, 216, 173, 187, 186,
    22, 212, 37, 77, 105, 214, 191, 240, 91, 88, 5, 88, 83, 132, 141, 121]
  vi.stubGlobal('crypto', {
    subtle: undefined,
    getRandomValues: (bytes: Uint8Array) => { bytes.set(random); return bytes },
  })
  stubFetch()

  await login()

  expect(sessionStorage.getItem('login')).toContain('"dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"')
  expect(sentTo().origin + sentTo().pathname).toBe(`${ISSUER}/protocol/openid-connect/auth`)
  expect(Object.fromEntries(sentTo().searchParams)).toEqual({
    client_id: 'loans-web',
    response_type: 'code',
    redirect_uri: `${location.origin}/app/`,
    scope: 'openid',
    state: expect.any(String) as string,
    code_challenge: 'E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM',
    code_challenge_method: 'S256',
  })
})

test('login uses a new state and verifier each time', async () => {
  stubFetch()
  await login()
  const first = sentTo().searchParams

  await login()

  expect(sentTo().searchParams.get('state')).not.toBe(first.get('state'))
  expect(sentTo().searchParams.get('code_challenge')).not.toBe(first.get('code_challenge'))
})

test.each([
  ['Keycloak', { [ISSUER]: unreachable }],
  ['back-office', { '/.well-known/oauth-protected-resource': unreachable }],
])('login stays on the page when %s cannot be reached', async (_, answers) => {
  stubFetch(answers)

  await expect(login()).rejects.toMatchObject(TRY_AGAIN)

  expect(assign).not.toHaveBeenCalled()
})

test('finishLogin exchanges the code and goes back to the page where the login started', async () => {
  await comeBackFromKeycloak('/app/#/loans/7')
  const verifier = (JSON.parse(sessionStorage.getItem('login')!) as { verifier: string }).verifier
  const { requests } = stubFetch({ [TOKEN_URL]: () => newTokens(1) })

  await finishLogin()

  expect(form(requests(TOKEN_URL)[0])).toEqual({
    grant_type: 'authorization_code',
    client_id: 'loans-web',
    redirect_uri: `${location.origin}/app/`,
    code: 'code-1',
    code_verifier: verifier,
  })
  expect(currentAddress()).toBe('/app/#/loans/7')
  expect(await accessToken()).toBe('access-1')
  expect(sessionStorage.getItem('login')).toBeNull()
})

test('finishLogin exchanges the code once when it is called twice', async () => {
  await comeBackFromKeycloak('/app/')
  const { requests } = stubFetch({ [TOKEN_URL]: () => newTokens(1) })

  await Promise.all([finishLogin(), finishLogin().then(async () => expect(await accessToken()).toBe('access-1'))])

  expect(requests(TOKEN_URL)).toHaveLength(1)
})

test('finishLogin does nothing without an answer from Keycloak in the address', async () => {
  assign = openAddress('/app/#/register')
  const { requests } = stubFetch()

  await finishLogin()

  expect(currentAddress()).toBe('/app/#/register')
  expect(requests(TOKEN_URL)).toHaveLength(0)
})

test('finishLogin goes back only to an address of the website', async () => {
  await comeBackFromKeycloak('/app/#/loans')
  const stored = JSON.parse(sessionStorage.getItem('login')!) as object
  sessionStorage.setItem('login', JSON.stringify({ ...stored, returnTo: '//evil.test' }))
  stubFetch({ [TOKEN_URL]: () => newTokens(1) })

  await finishLogin()

  expect(currentAddress()).toBe('/app/')
})

test.each(['/app/?code=c&state=unknown', '/app/?code=c', '/app/?error=access_denied&state=unknown'])(
  'finishLogin refuses %s and removes it from the address', async (address) => {
    assign = openAddress(address)
    const { requests } = stubFetch()

    await expect(finishLogin()).rejects.toMatchObject(TRY_AGAIN)

    expect(currentAddress()).toBe('/app/')
    expect(requests(TOKEN_URL)).toHaveLength(0)
    expect(await accessToken()).toBeNull()
  })

test('finishLogin reports an error from Keycloak and keeps the page to go back to', async () => {
  await comeBackFromKeycloak('/app/#/loans/new')
  const state = new URLSearchParams(location.search).get('state')
  assign = openAddress(`/app/?error=temporarily_unavailable&state=${state}`)
  stubFetch()

  await expect(finishLogin()).rejects.toMatchObject(TRY_AGAIN)

  expect(currentAddress()).toBe('/app/#/loans/new')
  expect(assign).not.toHaveBeenCalled()
})

test('finishLogin reports a refused code', async () => {
  await comeBackFromKeycloak('/app/')
  stubFetch({ [TOKEN_URL]: () => json(400, { error: 'invalid_grant' }) })

  await expect(finishLogin()).rejects.toMatchObject(TRY_AGAIN)

  expect(await accessToken()).toBeNull()
})

test('the token is used until shortly before it expires', async () => {
  vi.useFakeTimers({ toFake: ['Date'] })
  storeTokens({ expiresAt: Date.now() + 300_000 })
  const { requests } = stubFetch({ [TOKEN_URL]: () => newTokens(2) })

  vi.advanceTimersByTime(260_000)
  expect(await accessToken()).toBe('access-1')
  vi.advanceTimersByTime(20_000)
  expect(await accessToken()).toBe('access-2')
  expect(await accessToken()).toBe('access-2')

  expect(requests(TOKEN_URL).map(form)).toEqual([
    { grant_type: 'refresh_token', client_id: 'loans-web', refresh_token: 'refresh-1' },
  ])
})

test('several calls at the same time renew the token once', async () => {
  storeTokens({ expiresAt: Date.now() })
  const { requests } = stubFetch({ [TOKEN_URL]: () => newTokens(2) })

  expect(await Promise.all([accessToken(), accessToken(), accessToken()])).toEqual(['access-2', 'access-2', 'access-2'])

  expect(requests(TOKEN_URL)).toHaveLength(1)
})

test('a refused renewal clears the tokens', async () => {
  storeTokens({ expiresAt: Date.now() })
  stubFetch({ [TOKEN_URL]: () => json(400, { error: 'invalid_grant' }) })

  expect(await accessToken()).toBeNull()

  expect(sessionStorage.getItem('tokens')).toBeNull()
})

test.each([
  ['cannot be reached', unreachable],
  ['has a problem', () => new Response('<h1>Bad gateway</h1>', { status: 502 })],
])('the tokens are kept when Keycloak %s', async (_, answer) => {
  storeTokens({ expiresAt: Date.now() })
  stubFetch({ [TOKEN_URL]: answer })

  await expect(accessToken()).rejects.toMatchObject(TRY_AGAIN)

  expect(sessionStorage.getItem('tokens')).toContain('refresh-1')
})

test('a renewal that ends after the logout does not log in again', async () => {
  storeTokens({ expiresAt: Date.now() })
  let answer!: (response: Response) => void
  const { requests } = stubFetch({ [TOKEN_URL]: () => new Promise((resolve) => { answer = resolve }) })
  const token = accessToken()
  await vi.waitFor(() => { expect(requests(TOKEN_URL)).toHaveLength(1) })

  await logout()
  answer(newTokens(2))

  expect(await token).toBeNull()
  expect(sessionStorage.getItem('tokens')).toBeNull()
})

test('logout ends the login at Keycloak and comes back', async () => {
  storeTokens()
  stubFetch()

  await logout()

  expect(sentTo().origin + sentTo().pathname).toBe(`${ISSUER}/protocol/openid-connect/logout`)
  expect(Object.fromEntries(sentTo().searchParams)).toEqual({
    client_id: 'loans-web', post_logout_redirect_uri: `${location.origin}/app/`, id_token_hint: 'id-1',
  })
  expect(sessionStorage.getItem('tokens')).toBeNull()
})

test('logout shows the start page when Keycloak cannot be reached', async () => {
  assign = openAddress('/app/#/loans')
  storeTokens()
  stubFetch({ [ISSUER]: unreachable })

  await logout()

  expect(assign.mock.calls).toEqual([[`${location.origin}/app/`]])
  expect(sessionStorage.getItem('tokens')).toBeNull()
})
