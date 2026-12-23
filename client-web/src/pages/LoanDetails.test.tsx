import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import type { Loan } from '../api'
import { json, requestKey, unreachable } from '../testing'
import { laterAnswer, LOANS, newLoan, REFUSED, renderAt, UNCHECKED } from './loanTesting'

const LOAN = `${LOANS}/7`
const EXTENSIONS = `${LOAN}/extensions`
const WARNING = 'This moves the return date and raises the interest.'
const FIRST = { id: 1, returnDate: '2027-12-30T12:00:00Z', interestRate: 15 }
const SECOND = { id: 2, returnDate: '2028-01-06T12:00:00Z', interestRate: 22.5 }

afterEach(() => {
  vi.unstubAllGlobals()
})

function show(loan: Loan, postpone: () => Response | Promise<Response> = () => json(200, FIRST)) {
  return renderAt('#/loans/7', { [LOAN]: () => json(200, loan), [EXTENSIONS]: postpone })
}

async function details() {
  await screen.findByText('Amount')
  return Object.fromEntries(screen.getAllByRole('term').map((term) => [term.textContent, term.nextElementSibling!.textContent]))
}

function button(name: string) {
  return screen.getByRole<HTMLButtonElement>('button', { name })
}

async function askToPostpone() {
  fireEvent.click(await screen.findByRole('button', { name: 'Postpone' }))
}

test('shows the loan', async () => {
  show(newLoan())

  expect(await details()).toEqual({
    'Amount': '100.50', 'Interest': '10 %', 'Months': '12', 'Taken on': '23 Dec 2026',
    'Return date': '23 Dec 2027', 'Status': 'Open',
  })
  expect(screen.queryByRole('heading', { name: 'Postponed' })).toBeNull()
})

test('shows the current date and interest, and the postpones in order of time', async () => {
  show(newLoan({ loanPostpones: [SECOND, FIRST] }))

  expect(await details()).toMatchObject({ 'Interest': '22.5 %', 'Return date': '6 Jan 2028' })
  expect(within(screen.getByRole('list')).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
    'To 30 Dec 2027, with 15 % interest', 'To 6 Jan 2028, with 22.5 % interest',
  ])
})

test.each([
  ['Being checked', UNCHECKED],
  ['Refused', REFUSED],
])('a loan that is "%s" has no interest, return date or "Postpone"', async (status, changes) => {
  show(newLoan(changes))

  expect(await details()).toEqual({
    'Amount': '100.50', 'Interest': '–', 'Months': '12', 'Taken on': '23 Dec 2026', 'Return date': '–', 'Status': status,
  })
  expect(screen.queryByRole('button', { name: 'Postpone' })).toBeNull()
  expect(screen.queryByText(/We're checking your loan/) !== null).toBe(status === 'Being checked')
})

test('a closed loan cannot be postponed', async () => {
  show(newLoan({ status: 'CLOSED' }))

  expect(await details()).toMatchObject({ Status: 'Closed' })
  expect(screen.queryByRole('button', { name: 'Postpone' })).toBeNull()
})

test('says what postponing means before it does it, and "Cancel" does nothing', async () => {
  const { posts } = show(newLoan())
  await screen.findByRole('button', { name: 'Postpone' })
  expect(screen.queryByText(WARNING)).toBeNull()

  await askToPostpone()

  const question = screen.getByRole('group', { name: WARNING })
  expect(document.activeElement).toBe(question)
  expect(within(question).getAllByRole('button').map((b) => b.textContent)).toEqual(['Postpone', 'Cancel'])
  expect(screen.getAllByRole('button', { name: 'Postpone' })).toHaveLength(1)

  fireEvent.click(button('Cancel'))

  expect(screen.queryByText(WARNING)).toBeNull()
  expect(document.activeElement).toBe(button('Postpone'))
  expect(posts(EXTENSIONS)).toHaveLength(0)
})

test('shows and announces the new date and interest from the answer, also the second time', async () => {
  const answers = [FIRST, SECOND]
  const { posts } = show(newLoan(), () => json(200, answers.shift()))
  await askToPostpone()
  const announcement = screen.getByRole('status')
  expect(announcement.textContent).toBe('')

  fireEvent.click(button('Postpone'))

  await vi.waitFor(() => {
    expect(announcement.textContent).toBe('Postponed. The return date is now 30 Dec 2027 and the interest 15 %.')
  })
  expect(await details()).toMatchObject({ 'Interest': '15 %', 'Return date': '30 Dec 2027' })
  expect(screen.queryByText(WARNING)).toBeNull()
  expect(document.activeElement).toBe(button('Postpone'))

  await askToPostpone()
  expect(announcement.textContent).toBe('')
  fireEvent.click(button('Postpone'))

  await vi.waitFor(() => { expect(announcement.textContent).toContain('6 Jan 2028 and the interest 22.5 %') })
  expect(await details()).toMatchObject({ 'Interest': '22.5 %', 'Return date': '6 Jan 2028' })
  expect(screen.getAllByRole('listitem')).toHaveLength(2)
  expect(posts(EXTENSIONS)).toHaveLength(2)
})

test('postpones once when it is clicked twice before the page has changed, and again while waiting', async () => {
  const { answer, give } = laterAnswer()
  const { posts } = show(newLoan(), answer)
  await askToPostpone()

  act(() => {
    button('Postpone').click()
    button('Postpone').click()
  })
  expect(button('Postpone').disabled).toBe(true)
  expect(button('Cancel').disabled).toBe(true)
  fireEvent.click(button('Postpone'))
  give(json(200, FIRST))

  await screen.findByText(/^Postponed\./)
  expect(posts(EXTENSIONS)).toHaveLength(1)
})

test('a failed postpone shows the reason and keeps the page usable', async () => {
  let works = false
  show(newLoan(), () => works ? json(200, FIRST) : json(400, { detail: 'Loan is not open' }))
  await askToPostpone()
  fireEvent.click(button('Postpone'))

  expect((await screen.findByRole('alert')).textContent).toBe('Loan is not open')
  expect(await details()).toMatchObject({ 'Interest': '10 %', 'Return date': '23 Dec 2027' })
  expect(button('Cancel').disabled).toBe(false)

  works = true
  fireEvent.click(button('Postpone'))

  await screen.findByText(/^Postponed\./)
  expect(screen.queryByRole('alert')).toBeNull()
})

test('an unknown loan shows the message of the API and leads to the list', async () => {
  renderAt('#/loans/7', { [LOAN]: () => json(404, { detail: 'Loan with id 7 does not exist.' }) })

  expect((await screen.findByRole('alert')).textContent).toBe('Loan with id 7 does not exist.')
  expect(screen.getByRole('link', { name: 'Back to your loans' }).getAttribute('href')).toBe('#/loans')
  expect(screen.queryByRole('button', { name: 'Try again' })).toBeNull()
})

test('a failed load can be tried again', async () => {
  let works = false
  renderAt('#/loans/7', { [LOAN]: () => works ? json(200, newLoan()) : json(503, {}) })
  expect((await screen.findByRole('alert')).textContent).toBe('Try again later.')

  works = true
  fireEvent.click(button('Try again'))

  expect(await details()).toMatchObject({ Status: 'Open' })
})

test('a late answer does not show on the page of another loan', async () => {
  const { answer, give } = laterAnswer()
  renderAt('#/loans/7', { [LOAN]: answer, [`${LOANS}/8`]: () => json(200, newLoan({ id: 8, amount: 80 })) })
  await screen.findByRole('heading', { name: 'Loan 7' })

  act(() => { location.hash = '#/loans/8' })
  await screen.findByText('80.00')
  await act(async () => { give(json(200, newLoan())); await answer() })

  expect(await details()).toMatchObject({ Amount: '80.00' })
})

async function postponeAndSeeError(text: string) {
  fireEvent.click(button('Postpone'))
  await waitFor(() => {
    expect(button('Postpone').disabled).toBe(false)
    expect(screen.getByRole('alert').textContent).toBe(text)
  })
}

test('keeps the key of a postpone until there is a definite answer, also after "Cancel"', async () => {
  const answers = [unreachable, () => json(503, {}), () => json(200, FIRST), () => json(200, SECOND)]
  const { posts } = show(newLoan(), () => answers.shift()!())
  await askToPostpone()
  await postponeAndSeeError('Try again later.')
  await postponeAndSeeError('Try again later.')

  fireEvent.click(button('Cancel'))
  await askToPostpone()
  expect(screen.queryByRole('alert')).toBeNull()
  fireEvent.click(button('Postpone'))
  await screen.findByText(/^Postponed\. .* 15 %/)
  await askToPostpone()
  fireEvent.click(button('Postpone'))
  await screen.findByText(/^Postponed\. .* 22\.5 %/)

  const keys = posts(EXTENSIONS).map(requestKey)
  expect(keys[0]).toMatch(/^[0-9a-f]{32}$/)
  expect(keys.slice(0, 3)).toEqual([keys[0], keys[0], keys[0]])
  expect(keys[3]).toMatch(/^[0-9a-f]{32}$/)
  expect(keys[3]).not.toBe(keys[0])
})

test.each([400, 422])('a postpone after a %i has a new key', async (status) => {
  const { posts } = show(newLoan(), () => json(status, { detail: 'No' }))
  await askToPostpone()
  await postponeAndSeeError('No')
  fireEvent.click(button('Postpone'))
  await waitFor(() => { expect(posts(EXTENSIONS)).toHaveLength(2) })

  const [first, second] = posts(EXTENSIONS).map(requestKey)
  expect(second).toMatch(/^[0-9a-f]{32}$/)
  expect(second).not.toBe(first)
})
