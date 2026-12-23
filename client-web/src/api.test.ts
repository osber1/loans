import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { ApiError, loan, loans, me, postpone, register, takeLoan } from './api'
import {
  bearer, CLIENT, ISSUER, json, newTokens, openAddress, requestKey, storeTokens, stubFetch, TOKEN_URL, unreachable,
} from './testing'

const LOANS = '/api/v1/me/loans'
const LOAN = { id: 7, amount: 100.5, status: 'OPEN' }
const REQUEST = { amount: 100.5, termInMonths: 12 }

let assign: ReturnType<typeof openAddress>

beforeEach(() => {
  sessionStorage.clear()
  assign = openAddress('/app/#/loans/new')
  storeTokens()
})

afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

test('reads the client and the loans with the token', async () => {
  const { requests } = stubFetch({
    '/api/v1/me': () => json(200, CLIENT),
    [LOANS]: () => json(200, [LOAN]),
    [`${LOANS}/7`]: () => json(200, LOAN),
  })

  expect(await me()).toEqual(CLIENT)
  expect(await loans()).toEqual([LOAN])
  expect(await loan(7)).toEqual(LOAN)

  expect(bearer(requests('/api/v1/me')[0]!)).toBe('Bearer access-1')
})

test.each([[200, false], [202, true]])('takeLoan with status %i gives checkedLater %s', async (status, checkedLater) => {
  const { requests } = stubFetch({ [LOANS]: () => json(status, LOAN) })

  expect(await takeLoan(REQUEST, 'key-1')).toEqual({ loan: LOAN, checkedLater })

  const [request] = requests(LOANS)
  expect(request).toMatchObject({ method: 'POST', body: JSON.stringify(REQUEST) })
  expect(new Headers(request!.headers).get('Content-Type')).toBe('application/json')
  expect(requestKey(request!)).toBe('key-1')
})

test('postpone gives the new date and interest', async () => {
  const answer = { id: 1, returnDate: '2027-12-23T10:00:00Z', interestRate: 15 }
  const { requests } = stubFetch({ [`${LOANS}/7/extensions`]: () => json(200, answer) })

  expect(await postpone(7, 'key-1')).toEqual(answer)

  const [request] = requests(`${LOANS}/7/extensions`)
  expect(request!.method).toBe('POST')
  expect(requestKey(request!)).toBe('key-1')
})

test('register needs no login', async () => {
  sessionStorage.clear()
  const registration = {
    firstName: 'Ona', lastName: 'Onaitė', email: 'ona@example.com', phoneNumber: '+37060000000', personalCode: '12345678901',
  }
  const { requests } = stubFetch({ '/api/v1/clients': () => json(200, CLIENT) })

  await register(registration)

  const [request] = requests('/api/v1/clients')
  expect(request).toMatchObject({ method: 'POST', body: JSON.stringify(registration) })
  expect(bearer(request!)).toBeNull()
})

test.each([
  [400, { detail: 'The amount you are trying to borrow exceeds the max amount!' },
    ['The amount you are trying to borrow exceeds the max amount!']],
  [400, { detail: 'Invalid request content.', errors: ['a', 'b'] }, ['a', 'b']],
  [503, { detail: 'The database is unavailable. Try again later.' }, ['The database is unavailable. Try again later.']],
  [500, { status: 500, error: 'Internal Server Error' }, ['Try again later.']],
  [400, { detail: ' ', errors: [] }, ['Try again later.']],
])('status %i with %j shows %j', async (status, body, messages) => {
  stubFetch({ [LOANS]: () => json(status, body) })

  const error = await takeLoan(REQUEST, 'key-1').catch((e: unknown) => e)

  expect(error).toBeInstanceOf(ApiError)
  expect(error).toMatchObject({ status, messages })
})

test.each([
  ['an error page', () => new Response('<h1>Bad gateway</h1>', { status: 502 })],
  ['a page instead of JSON', () => new Response('<h1>Hello</h1>')],
  ['a failed connection', unreachable],
])('%s becomes "Try again later."', async (_, answer) => {
  stubFetch({ [LOANS]: answer })

  const error = await loans().catch((e: unknown) => e)

  expect(error).toBeInstanceOf(ApiError)
  expect(error).toMatchObject({ messages: ['Try again later.'] })
})

test('a request gives up after 15 seconds', async () => {
  const timeout = new AbortController()
  const abortAfter = vi.spyOn(AbortSignal, 'timeout').mockReturnValue(timeout.signal)
  const { requests } = stubFetch({
    [LOANS]: ({ signal }) => new Promise((_, reject) => {
      signal!.addEventListener('abort', () => { reject(new DOMException('Timed out', 'TimeoutError')) })
    }),
  })
  const result = loans().catch((e: unknown) => e)
  await vi.waitFor(() => { expect(requests(LOANS)).toHaveLength(1) })

  timeout.abort()

  expect(await result).toMatchObject({ messages: ['Try again later.'] })
  expect(abortAfter).toHaveBeenCalledWith(15_000)
})

test('401 renews the token once and repeats the call', async () => {
  const { requests } = stubFetch({
    [LOANS]: (request) => bearer(request) === 'Bearer access-2' ? json(200, [LOAN]) : json(401, {}),
    [TOKEN_URL]: () => newTokens(2),
  })

  expect(await loans()).toEqual([LOAN])

  expect(requests(LOANS).map(bearer)).toEqual(['Bearer access-1', 'Bearer access-2'])
  expect(requests(TOKEN_URL)).toHaveLength(1)
})

test.each([
  ['takeLoan', LOANS, () => takeLoan(REQUEST, 'key-1')],
  ['postpone', `${LOANS}/7/extensions`, () => postpone(7, 'key-1')],
])('%s keeps its key when it is repeated with a new token', async (_, url, sendRequest) => {
  const { requests } = stubFetch({
    [url]: (request) => bearer(request) === 'Bearer access-2' ? json(200, LOAN) : json(401, {}),
    [TOKEN_URL]: () => newTokens(2),
  })

  await sendRequest()

  expect(requests(url).map(bearer)).toEqual(['Bearer access-1', 'Bearer access-2'])
  expect(requests(url).map(requestKey)).toEqual(['key-1', 'key-1'])
})

test('a 401 that arrives after another call renewed the token does not renew it again', async () => {
  let refuseLate!: (response: Response) => void
  const { requests } = stubFetch({
    '/api/v1/me': (request) => bearer(request) === 'Bearer access-2'
      ? json(200, CLIENT)
      : new Promise((resolve) => { refuseLate = resolve }),
    [LOANS]: (request) => bearer(request) === 'Bearer access-2' ? json(200, []) : json(401, {}),
    [TOKEN_URL]: () => newTokens(2),
  })
  const client = me()

  await loans()
  refuseLate(json(401, {}))

  expect(await client).toEqual(CLIENT)
  expect(requests(TOKEN_URL)).toHaveLength(1)
})

test.each([
  ['a second 401', () => newTokens(2)],
  ['a refused renewal', () => json(400, { error: 'invalid_grant' })],
])('%s starts the login and keeps the address for the way back', async (_, renewal) => {
  const { requests } = stubFetch({ [LOANS]: () => json(401, {}), [TOKEN_URL]: renewal })

  void loans()

  await vi.waitFor(() => { expect(assign).toHaveBeenCalledOnce() })
  expect(assign.mock.lastCall![0]).toContain(`${ISSUER}/protocol/openid-connect/auth?`)
  expect(assign.mock.lastCall![0]).not.toContain('loans%2Fnew')
  expect(sessionStorage.getItem('login')).toContain('"#/loans/new"')
  expect(requests(TOKEN_URL)).toHaveLength(1)
})

test('a new login that the API refuses does not start another one', async () => {
  storeTokens({ loggedInAt: Date.now() })
  stubFetch({ [LOANS]: () => json(401, { detail: 'Log in' }), [TOKEN_URL]: () => newTokens(2) })

  await expect(loans()).rejects.toMatchObject({ status: 401, messages: ['Try again later.'] })

  expect(assign).not.toHaveBeenCalled()
})

test('says "Try again later." when the login is needed and Keycloak cannot be reached', async () => {
  sessionStorage.clear()
  stubFetch({ [ISSUER]: unreachable })

  await expect(loans()).rejects.toMatchObject({ messages: ['Try again later.'] })
})
