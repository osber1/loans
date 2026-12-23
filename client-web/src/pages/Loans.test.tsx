import { act, fireEvent, screen, within } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { json } from '../testing'
import { laterAnswer, LOANS, newLoan, REFUSED, renderAt, UNCHECKED } from './loanTesting'

afterEach(() => {
  vi.unstubAllGlobals()
})

async function rows() {
  return within(await screen.findByRole('list')).getAllByRole('link')
}

test('shows the newest loan first with its status, and no return date before there is one', async () => {
  renderAt('#/loans', {
    [LOANS]: () => json(200, [
      newLoan({ id: 1, amount: 50, createdAt: '2026-12-23T10:00:00+02:00' }),
      newLoan({ id: 2, amount: 20, createdAt: '2026-12-23T09:00:00Z', ...UNCHECKED }),
      newLoan({ id: 4, amount: 1000.5, createdAt: '2026-11-01T09:00:00Z', status: 'CLOSED' }),
      newLoan({ id: 3, amount: 30, createdAt: '2026-12-01T09:00:00Z', ...REFUSED }),
    ]),
  })

  expect((await rows()).map((row) => [row.getAttribute('href'), row.textContent.trim()])).toEqual([
    ['#/loans/2', '20.00 Being checked'],
    ['#/loans/1', '50.00 Open Return by 23 Dec 2027'],
    ['#/loans/3', '30.00 Refused'],
    ['#/loans/4', '1,000.50 Closed Return by 23 Dec 2027'],
  ])
})

test('shows the return date of the last postpone, in whatever order they come', async () => {
  renderAt('#/loans', {
    [LOANS]: () => json(200, [newLoan({
      loanPostpones: [
        { id: 1, returnDate: '2027-12-30T12:00:00Z', interestRate: 15 },
        { id: 3, returnDate: '2028-01-13T12:00:00Z', interestRate: 33.75 },
        { id: 2, returnDate: '2028-01-06T12:00:00Z', interestRate: 22.5 },
      ],
    })]),
  })

  expect((await rows())[0]!.textContent).toContain('Return by 13 Jan 2028')
})

test('says when there are no loans and leads to taking one', async () => {
  renderAt('#/loans', { [LOANS]: () => json(200, []) })

  await screen.findByText('You have no loans yet')
  expect(screen.queryByRole('list')).toBeNull()
  expect(screen.getByRole('link', { name: 'Take a loan' }).getAttribute('href')).toBe('#/loans/new')
})

test('a failed load can be tried again', async () => {
  let works = false
  renderAt('#/loans', {
    [LOANS]: () => works ? json(200, [newLoan()]) : json(503, { detail: 'The database is unavailable.' }),
  })
  expect((await screen.findByRole('alert')).textContent).toBe('The database is unavailable.')
  expect(screen.queryByText('You have no loans yet')).toBeNull()

  works = true
  fireEvent.click(screen.getByRole('button', { name: 'Try again' }))

  expect(await rows()).toHaveLength(1)
  expect(screen.queryByRole('alert')).toBeNull()
})

test('an answer that comes after leaving the page changes nothing', async () => {
  const { answer, give } = laterAnswer()
  renderAt('#/loans', { [LOANS]: answer })
  await screen.findByRole('heading', { name: 'Your loans' })

  act(() => { location.hash = '#/loans/new' })
  await screen.findByRole('heading', { name: 'Take a loan' })
  await act(async () => { give(json(200, [newLoan()])); await Promise.resolve() })

  expect(screen.queryByRole('list')).toBeNull()
  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Take a loan')
})
