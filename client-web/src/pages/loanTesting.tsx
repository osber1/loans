import { render } from '@testing-library/react'
import { StrictMode } from 'react'
import type { Loan } from '../api'
import { App } from '../App'
import { CLIENT, json, openAddress, storeTokens, stubFetch } from '../testing'

export const LOANS = '/api/v1/me/loans'

export function newLoan(changes: Partial<Loan> = {}): Loan {
  return {
    id: 7, amount: 100.5, interestRate: 10, termInMonths: 12, status: 'OPEN',
    returnDate: '2027-12-23T12:00:00Z', createdAt: '2026-12-23T12:00:00Z', loanPostpones: [], ...changes,
  }
}

export const UNCHECKED = { status: 'NOT_EVALUATED', interestRate: null, returnDate: null } as const
export const REFUSED = { ...UNCHECKED, status: 'REJECTED' } as const

export function renderAt(address: string, answers: Parameters<typeof stubFetch>[0]) {
  sessionStorage.clear()
  storeTokens()
  openAddress(`/app/${address}`)
  const { requests } = stubFetch({ '/api/v1/me': () => json(200, CLIENT), ...answers })
  render(<StrictMode><App /></StrictMode>)
  return { posts: (url: string) => requests(url).filter(({ method }) => method === 'POST') }
}

/** An answer that waits until the test gives it. */
export function laterAnswer() {
  let give!: (response: Response) => void
  const response = new Promise<Response>((resolve) => { give = resolve })
  return { answer: () => response, give }
}
