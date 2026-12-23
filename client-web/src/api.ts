import { accessToken, hasJustLoggedIn, login, replaceToken } from './auth'
import { ApiError, send, type Answer } from './http'

export { ApiError }

export type Client = {
  id: string
  firstName: string
  lastName: string
  personalCode: string
  status: 'REGISTERED' | 'ACTIVE' | 'INACTIVE' | 'DELETED'
  email: string
  phoneNumber: string
  createdAt: string
  updatedAt: string
  version: number
}

export type Loan = {
  id: number
  amount: number
  interestRate: number
  termInMonths: number
  status: 'OPEN' | 'NOT_EVALUATED' | 'REJECTED' | 'CLOSED'
  /** The first return date, also set when the loan is refused. Later dates are in `loanPostpones`. */
  returnDate: string
  createdAt: string
  loanPostpones: Postpone[]
}

export type Postpone = { id: number; returnDate: string; interestRate: number }

export type Registration = {
  firstName: string
  lastName: string
  email: string
  phoneNumber: string
  personalCode: string
}

const LOANS = '/api/v1/me/loans'

export async function me(): Promise<Client> {
  return read(await call('/api/v1/me'))
}

export async function loans(): Promise<Loan[]> {
  return read(await call(LOANS))
}

export async function loan(id: number): Promise<Loan> {
  return read(await call(`${LOANS}/${id}`))
}

export async function takeLoan(
  request: { amount: number; termInMonths: number }, key: string,
): Promise<{ loan: Loan; checkedLater: boolean }> {
  const answer = await call(LOANS, post(request, withKey(key)))
  return { loan: read(answer), checkedLater: answer.status === 202 }
}

export async function postpone(id: number, key: string): Promise<Postpone> {
  return read(await call(`${LOANS}/${id}/extensions`, { method: 'POST', headers: withKey(key) }))
}

export async function register(request: Registration): Promise<void> {
  requireSuccess(await send('/api/v1/clients', post(request)))
}

function withKey(key: string) {
  return { 'Idempotency-Key': key }
}

function post(body: object, headers: Record<string, string> = {}): RequestInit {
  return { method: 'POST', headers: { ...headers, 'Content-Type': 'application/json' }, body: JSON.stringify(body) }
}

async function call(url: string, request: RequestInit = {}): Promise<Answer> {
  const token = await accessToken()
  if (!token) {
    return leaveForLogin()
  }
  const answer = await sendWithToken(url, request, token)
  if (answer.status !== 401) {
    return requireSuccess(answer)
  }
  const newToken = await replaceToken(token)
  if (!newToken) {
    return leaveForLogin()
  }
  const secondAnswer = await sendWithToken(url, request, newToken)
  if (secondAnswer.status !== 401) {
    return requireSuccess(secondAnswer)
  }
  if (hasJustLoggedIn()) {
    throw new ApiError(401)
  }
  return leaveForLogin()
}

function sendWithToken(url: string, request: RequestInit, token: string) {
  return send(url, { ...request, headers: { ...request.headers as Record<string, string>, Authorization: `Bearer ${token}` } })
}

// Never resolves, so that the page keeps waiting instead of showing an error while the browser leaves it
async function leaveForLogin(): Promise<never> {
  await login()
  return new Promise(() => {})
}

function read<T>({ status, body }: Answer) {
  if (body === undefined) {
    throw new ApiError(status)
  }
  return body as T
}

function requireSuccess(answer: Answer) {
  if (answer.status < 200 || answer.status > 299) {
    throw new ApiError(answer.status, messagesIn(answer.body))
  }
  return answer
}

function messagesIn(body: unknown) {
  const { detail, errors } = (body ?? {}) as { detail?: unknown; errors?: unknown }
  const messages = (Array.isArray(errors) && errors.length ? errors : [detail])
    .filter((message): message is string => typeof message === 'string' && message.trim() !== '')
  return messages.length ? messages : undefined
}
