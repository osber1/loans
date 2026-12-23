import { act, fireEvent, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { currentAddress, json, newTokens, requestKey, storeTokens, TOKEN_URL, unreachable } from '../testing'
import { laterAnswer, LOANS, newLoan, REFUSED, renderAt, UNCHECKED } from './loanTesting'

const REASON = 'The amount you are trying to borrow exceeds the max amount!'

afterEach(() => {
  vi.unstubAllGlobals()
})

async function fillIn(amount = '100.5', months = '12') {
  fireEvent.change(await screen.findByLabelText('Amount'), { target: { value: amount } })
  fireEvent.change(screen.getByLabelText('Months'), { target: { value: months } })
}

function sendButton() {
  return screen.getByRole<HTMLButtonElement>('button', { name: 'Send' })
}

test('takes the loan and shows it, and Back does not lead to the form again', async () => {
  const { posts } = renderAt('#/loans/new', {
    [LOANS]: () => json(200, newLoan()),
    [`${LOANS}/7`]: () => json(200, newLoan()),
  })
  const pages = history.length
  await fillIn()

  fireEvent.click(sendButton())

  await screen.findByRole('heading', { name: 'Loan 7' })
  expect(currentAddress()).toBe('/app/#/loans/7')
  expect(history.length).toBe(pages)
  expect(posts(LOANS).map(({ body }) => body)).toEqual(['{"amount":100.5,"termInMonths":12}'])
})

test('a loan that is checked later says so', async () => {
  renderAt('#/loans/new', {
    [LOANS]: () => json(202, newLoan(UNCHECKED)),
    [`${LOANS}/7`]: () => json(200, newLoan(UNCHECKED)),
  })
  await fillIn()

  fireEvent.click(sendButton())

  await screen.findByText(/We're checking your loan/)
  expect(currentAddress()).toBe('/app/#/loans/7')
})

test('a refusal shows the reason, keeps the input and leads to the list with the refused loan', async () => {
  const { posts } = renderAt('#/loans/new', {
    [LOANS]: ({ method }) => method === 'POST' ? json(400, { detail: REASON }) : json(200, [newLoan(REFUSED)]),
  })
  await fillIn('5000.25', '6')

  fireEvent.click(sendButton())

  expect((await screen.findByRole('alert')).textContent).toBe(REASON)
  expect(screen.getByLabelText<HTMLInputElement>('Amount').value).toBe('5000.25')
  expect(screen.getByLabelText<HTMLInputElement>('Months').value).toBe('6')
  expect(posts(LOANS)).toHaveLength(1)

  act(() => { location.hash = screen.getByRole('link', { name: 'Back to your loans' }).getAttribute('href')! })
  await screen.findByText('Refused')
})

test('shows every message about wrong input, and can send again', async () => {
  const messages = ['Amount must be positive', 'Term must be positive']
  const { posts } = renderAt('#/loans/new', {
    [LOANS]: () => json(400, { detail: 'Invalid request content.', errors: messages }),
  })
  await fillIn('-1', '0')

  fireEvent.click(sendButton())

  const alert = await screen.findByRole('alert')
  expect([...alert.children].map((message) => message.textContent)).toEqual(messages)
  fireEvent.click(sendButton())
  await vi.waitFor(() => { expect(posts(LOANS)).toHaveLength(2) })
})

test('an unreachable API keeps the input', async () => {
  renderAt('#/loans/new', { [LOANS]: unreachable })
  await fillIn()

  fireEvent.click(sendButton())

  expect((await screen.findByRole('alert')).textContent).toBe('Try again later.')
  expect(screen.getByLabelText<HTMLInputElement>('Amount').value).toBe('100.5')
  expect(sendButton().disabled).toBe(false)
})

test('takes one loan when it is sent twice before the page has changed, and again while waiting', async () => {
  const { answer, give } = laterAnswer()
  const { posts } = renderAt('#/loans/new', { [LOANS]: answer, [`${LOANS}/7`]: () => json(200, newLoan()) })
  await fillIn()
  const form = sendButton().form!

  act(() => {
    sendButton().click()
    sendButton().click()
    form.requestSubmit()
  })
  expect(sendButton().disabled).toBe(true)
  fireEvent.submit(form)
  give(json(200, newLoan()))
  for (let i = 0; i < 100 && location.hash === '#/loans/new'; i++) {
    await Promise.resolve()
  }
  // The address has changed, but the page has not followed yet
  expect(form.isConnected).toBe(true)
  fireEvent.submit(form)

  await screen.findByRole('heading', { name: 'Loan 7' })
  expect(posts(LOANS)).toHaveLength(1)
})

test.each([['', '12'], ['100', '']])('sends nothing with the amount "%s" and the months "%s"', async (amount, months) => {
  const { posts } = renderAt('#/loans/new', { [LOANS]: () => json(200, newLoan()) })
  await fillIn(amount, months)

  fireEvent.click(sendButton())

  expect(sendButton().disabled).toBe(false)
  expect(posts(LOANS)).toHaveLength(0)
})

test('the page repeats no rule except that both fields are needed', async () => {
  renderAt('#/loans/new', {})
  await fillIn('0.01', '1000')

  expect(sendButton().form!.checkValidity()).toBe(true)
  await fillIn('-5', '0')
  expect(sendButton().form!.checkValidity()).toBe(true)
})

test('an answer that comes after leaving the page does not open the loan', async () => {
  const { answer, give } = laterAnswer()
  const { posts } = renderAt('#/loans/new', {
    [LOANS]: (request) => request.method === 'POST' ? answer() : json(200, []),
  })
  await fillIn()
  fireEvent.click(sendButton())
  await vi.waitFor(() => { expect(posts(LOANS)).toHaveLength(1) })

  act(() => { location.hash = '#/loans' })
  await screen.findByText('You have no loans yet')
  await act(async () => { give(json(200, newLoan())); await new Promise((resolve) => setTimeout(resolve, 20)) })

  expect(currentAddress()).toBe('/app/#/loans')
})

async function sendAndSeeError(text: string) {
  fireEvent.click(sendButton())
  await waitFor(() => {
    expect(sendButton().disabled).toBe(false)
    expect(screen.getByRole('alert').textContent).toBe(text)
  })
}

test('keeps the key until there is a definite answer, also with another amount', async () => {
  const answers = [unreachable, () => json(503, {}), () => new Response('<h1>Hello</h1>'), () => json(200, newLoan())]
  const { posts } = renderAt('#/loans/new', {
    [LOANS]: () => answers.shift()!(),
    [`${LOANS}/7`]: () => json(200, newLoan()),
  })
  await fillIn()
  await sendAndSeeError('Try again later.')
  await sendAndSeeError('Try again later.')
  await fillIn('200')
  await sendAndSeeError('Try again later.')
  fireEvent.click(sendButton())
  await screen.findByRole('heading', { name: 'Loan 7' })

  const keys = posts(LOANS).map(requestKey)
  expect(keys).toHaveLength(4)
  expect(keys[0]).toMatch(/^[0-9a-f]{32}$/)
  expect(new Set(keys).size).toBe(1)
})

test.each([
  [400, REASON],
  [422, 'You already sent this request with another amount or term. Check your loans first.'],
])('shows the message of a %i and sends the next request with a new key', async (status, detail) => {
  const { posts } = renderAt('#/loans/new', { [LOANS]: () => json(status, { detail }) })
  await fillIn()

  await sendAndSeeError(detail)
  fireEvent.click(sendButton())
  await waitFor(() => { expect(posts(LOANS)).toHaveLength(2) })

  const [first, second] = posts(LOANS).map(requestKey)
  expect(second).toMatch(/^[0-9a-f]{32}$/)
  expect(second).not.toBe(first)
})

test.each([403, 409])('keeps the key after a %i, which says nothing about an earlier request', async (status) => {
  const { posts } = renderAt('#/loans/new', { [LOANS]: () => json(status, {}) })
  await fillIn()

  await sendAndSeeError('Try again later.')
  await sendAndSeeError('Try again later.')

  const [first, second] = posts(LOANS).map(requestKey)
  expect(first).toMatch(/^[0-9a-f]{32}$/)
  expect(second).toBe(first)
})

test('keeps the key when Keycloak refuses to renew the token, because that is no answer about the loan', async () => {
  const answers = [unreachable, () => json(400, { detail: REASON })]
  const renewals = [() => json(429, {}), () => newTokens(2)]
  const { posts } = renderAt('#/loans/new', {
    [LOANS]: () => answers.shift()!(),
    [TOKEN_URL]: () => renewals.shift()!(),
  })
  await fillIn()
  await sendAndSeeError('Try again later.')

  storeTokens({ expiresAt: Date.now() })
  await sendAndSeeError('Try again later.')
  expect(renewals).toHaveLength(1)
  await sendAndSeeError(REASON)

  const [first, second] = posts(LOANS).map(requestKey)
  expect(posts(LOANS)).toHaveLength(2)
  expect(first).toMatch(/^[0-9a-f]{32}$/)
  expect(second).toBe(first)
})
