import { vi } from 'vitest'
import type { Client } from './api'

export const ISSUER = 'http://keycloak.test/realms/loans'
export const TOKEN_URL = `${ISSUER}/protocol/openid-connect/token`

export const CLIENT: Client = {
  id: 'c1', firstName: 'Ona', lastName: 'Onaitė', personalCode: '12345678901', status: 'ACTIVE', email: 'ona@example.com',
  phoneNumber: '+37060000000', createdAt: '2026-12-01T10:00:00Z', updatedAt: '2026-12-01T10:00:00Z', version: 1,
}

type Answer = (request: RequestInit) => Response | Promise<Response>

export function json(status: number, body: unknown) {
  return new Response(JSON.stringify(body), { status })
}

export function unreachable(): Promise<Response> {
  return Promise.reject(new TypeError('Failed to fetch'))
}

/** An answer that waits until the test gives it. */
export function laterAnswer() {
  let give!: (response: Response) => void
  const response = new Promise<Response>((resolve) => { give = resolve })
  return { answer: () => response, give }
}

/** Answers by address. Keycloak can be found and reached unless the given answers say otherwise. */
export function stubFetch(answers: Record<string, Answer> = {}) {
  const all: Record<string, Answer> = {
    '/.well-known/oauth-protected-resource': () => json(200, { authorization_servers: [ISSUER] }),
    [ISSUER]: () => new Response(),
    ...answers,
  }
  const fetch = vi.fn(async (url: string, request: RequestInit = {}) => {
    const answer = all[url]
    if (!answer) {
      throw new Error(`Unexpected request to ${url}`)
    }
    return answer(request)
  })
  vi.stubGlobal('fetch', fetch)
  return {
    requests: (url: string) => fetch.mock.calls.filter(([called]) => called === url).map(([, request]) => request ?? {}),
  }
}

/** Opens an address of the website and returns the mock that catches leaving it. */
export function openAddress(address: string) {
  vi.unstubAllGlobals()
  history.replaceState(null, '', address)
  const real = window.location
  const assign = vi.fn<(url: string) => void>()
  vi.stubGlobal('location', {
    get origin() { return real.origin },
    get pathname() { return real.pathname },
    get search() { return real.search },
    get hash() { return real.hash },
    set hash(hash: string) { real.hash = hash },
    replace: (url: string) => { real.replace(url) },
    assign,
  })
  return assign
}

export function currentAddress() {
  return location.pathname + location.search + location.hash
}

export function storeTokens(changes: object = {}) {
  sessionStorage.setItem('tokens', JSON.stringify({
    accessToken: 'access-1', refreshToken: 'refresh-1', idToken: 'id-1',
    expiresAt: Date.now() + 300_000, loggedInAt: Date.now() - 3_600_000, ...changes,
  }))
}

export function newTokens(number: number) {
  return json(200, {
    access_token: `access-${number}`, refresh_token: `refresh-${number}`, id_token: `id-${number}`, expires_in: 300,
  })
}

export function form(request: RequestInit | undefined) {
  return Object.fromEntries(request?.body as URLSearchParams)
}

export function bearer(request: RequestInit) {
  return new Headers(request.headers).get('Authorization')
}

export function requestKey(request: RequestInit) {
  return new Headers(request.headers).get('Idempotency-Key')
}
