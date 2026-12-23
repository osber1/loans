import { sha256 } from '@noble/hashes/sha2.js'
import { ApiError, parseJson, send } from './http'

const CLIENT_ID = 'loans-web'
const TOKENS_KEY = 'tokens'
const LOGIN_KEY = 'login'
const RENEW_BEFORE_EXPIRY_MS = 30_000
const NEW_LOGIN_MS = 60_000

type Tokens = { accessToken: string; refreshToken: string; idToken: string; expiresAt: number; loggedInAt: number }
type StartedLogin = { state: string; verifier: string; returnTo: string }
type TokenAnswer = { access_token: string; refresh_token: string; id_token: string; expires_in: number }

let finishing: Promise<void> | undefined
let renewing: Promise<string | null> | undefined

export async function login(): Promise<void> {
  const started = { state: randomText(), verifier: randomText() }
  const issuer = await findKeycloak()
  store(LOGIN_KEY, { ...started, returnTo: location.hash })
  goTo(issuer, 'auth', {
    client_id: CLIENT_ID,
    response_type: 'code',
    redirect_uri: website(),
    scope: 'openid',
    state: started.state,
    code_challenge: toBase64Url(sha256(new TextEncoder().encode(started.verifier))),
    code_challenge_method: 'S256',
  })
}

export async function logout(): Promise<void> {
  const idToken = read<Tokens>(TOKENS_KEY)?.idToken
  try {
    const issuer = await findKeycloak()
    sessionStorage.removeItem(TOKENS_KEY)
    goTo(issuer, 'logout', {
      client_id: CLIENT_ID,
      post_logout_redirect_uri: website(),
      ...idToken && { id_token_hint: idToken },
    })
  } catch {
    sessionStorage.removeItem(TOKENS_KEY)
    location.assign(website())
  }
}

/** Handles the answer of Keycloak in the address, if there is one. A second call waits for the first: a code works only once. */
export function finishLogin(): Promise<void> {
  finishing ??= readAnswer().finally(() => { finishing = undefined })
  return finishing
}

/** Null: the client has to log in. */
export async function accessToken(): Promise<string | null> {
  const tokens = read<Tokens>(TOKENS_KEY)
  if (!tokens) {
    return null
  }
  return Date.now() < tokens.expiresAt - RENEW_BEFORE_EXPIRY_MS ? tokens.accessToken : renew(tokens)
}

/** The token to use after the API refused one. Null: the client has to log in. */
export async function replaceToken(refused: string): Promise<string | null> {
  const tokens = read<Tokens>(TOKENS_KEY)
  return tokens?.accessToken === refused ? renew(tokens) : accessToken()
}

/** Keycloak remembers the client, so a token refused right after the login would lead to one login after another. */
export function hasJustLoggedIn(): boolean {
  const tokens = read<Tokens>(TOKENS_KEY)
  return tokens !== undefined && Date.now() - tokens.loggedInAt < NEW_LOGIN_MS
}

async function readAnswer() {
  const answer = new URLSearchParams(location.search)
  if (!['code', 'state', 'error'].some((name) => answer.has(name))) {
    return
  }
  const started = read<StartedLogin>(LOGIN_KEY)
  if (!started || answer.get('state') !== started.state) {
    history.replaceState(null, '', location.pathname + location.hash)
    throw new ApiError()
  }
  sessionStorage.removeItem(LOGIN_KEY)
  history.replaceState(null, '', location.pathname + (started.returnTo.startsWith('#/') ? started.returnTo : ''))
  const code = answer.get('code')
  if (answer.has('error') || !code) {
    throw new ApiError()
  }
  const { status, body } = await requestTokens({
    grant_type: 'authorization_code', redirect_uri: website(), code, code_verifier: started.verifier,
  })
  storeTokens(status, body, Date.now())
}

function renew(tokens: Tokens) {
  renewing ??= requestRenewal(tokens).finally(() => { renewing = undefined })
  return renewing
}

async function requestRenewal({ refreshToken, loggedInAt }: Tokens) {
  const { status, body } = await requestTokens({ grant_type: 'refresh_token', refresh_token: refreshToken })
  if (read<Tokens>(TOKENS_KEY)?.refreshToken !== refreshToken) {
    return null
  }
  if (status === 400 || status === 401) {
    sessionStorage.removeItem(TOKENS_KEY)
    return null
  }
  return storeTokens(status, body, loggedInAt)
}

async function requestTokens(parameters: Record<string, string>) {
  return send(endpoint(await findIssuer(), 'token'), {
    method: 'POST',
    body: new URLSearchParams({ client_id: CLIENT_ID, ...parameters }),
  })
}

function storeTokens(status: number, body: unknown, loggedInAt: number) {
  const answer = body as Partial<TokenAnswer> | null | undefined
  if (status !== 200 || !answer?.access_token || !answer.refresh_token || !answer.id_token || !answer.expires_in) {
    // Without the status, which would look like the answer to the request that needs the token
    throw new ApiError()
  }
  store(TOKENS_KEY, {
    accessToken: answer.access_token,
    refreshToken: answer.refresh_token,
    idToken: answer.id_token,
    expiresAt: Date.now() + answer.expires_in * 1000,
    loggedInAt,
  } satisfies Tokens)
  return answer.access_token
}

async function findIssuer() {
  const { body } = await send('/.well-known/oauth-protected-resource')
  const issuer = (body as { authorization_servers?: string[] } | null | undefined)?.authorization_servers?.[0]
  if (!issuer) {
    throw new ApiError()
  }
  return issuer
}

// Without the check, a stopped Keycloak would replace the website with the browser's own error page
async function findKeycloak() {
  const issuer = await findIssuer()
  await send(issuer, { mode: 'no-cors' })
  return issuer
}

function goTo(issuer: string, name: string, parameters: Record<string, string>) {
  location.assign(`${endpoint(issuer, name)}?${new URLSearchParams(parameters).toString()}`)
}

function endpoint(issuer: string, name: string) {
  return `${issuer}/protocol/openid-connect/${name}`
}

function website() {
  return `${location.origin}/app/`
}

function randomText() {
  return toBase64Url(crypto.getRandomValues(new Uint8Array(32)))
}

function toBase64Url(bytes: Uint8Array) {
  return btoa(String.fromCharCode(...bytes)).replaceAll('+', '-').replaceAll('/', '_').replaceAll('=', '')
}

function store(key: string, value: object) {
  sessionStorage.setItem(key, JSON.stringify(value))
}

function read<T>(key: string) {
  return parseJson(sessionStorage.getItem(key)) as T | undefined
}
