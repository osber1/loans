import { useEffect, useRef, useState, type RefObject } from 'react'
import type { Loan } from '../api'
import { ErrorMessages } from '../ErrorMessages'
import { ApiError } from '../http'
import { newRequestKey } from '../requestKey'
import { Loading } from '../Session'

export const STATUS_TEXT: Record<Loan['status'], string> = {
  OPEN: 'Open',
  NOT_EVALUATED: 'Being checked',
  REJECTED: 'Refused',
  CLOSED: 'Closed',
}

export function postponesByTime({ loanPostpones }: Loan) {
  return loanPostpones.toSorted((a, b) => Date.parse(a.returnDate) - Date.parse(b.returnDate))
}

/**
 * A postpone leaves the loan's own date and interest as they were, so the last postpone has the current ones.
 * Undefined: the client doesn't have the money, although the API sends a date and interest.
 */
export function currentTerms(loan: Loan): Pick<Loan, 'returnDate' | 'interestRate'> | undefined {
  if (loan.status === 'NOT_EVALUATED' || loan.status === 'REJECTED') {
    return undefined
  }
  return postponesByTime(loan).at(-1) ?? loan
}

type Loaded<T> = { data?: T; error?: unknown }

/** `load` has to stay the same function between renders. */
export function useLoaded<T>(load: () => Promise<T>) {
  const [loaded, setLoaded] = useState<Loaded<T>>({})
  const [attempt, setAttempt] = useState(1)

  useEffect(() => {
    let current = true
    function show(result: Loaded<T>) {
      if (current) {
        setLoaded(result)
      }
    }
    load().then((data) => { show({ data }) }, (error: unknown) => { show({ error }) })
    return () => { current = false }
  }, [load, attempt])

  function tryAgain() {
    setLoaded({})
    setAttempt(attempt + 1)
  }

  return { ...loaded, setData: (data: T) => { setLoaded({ data }) }, tryAgain }
}

export function LoadingOrError({ error, onTryAgain }: { error: unknown; onTryAgain?: () => void }) {
  if (!error) {
    return <Loading />
  }
  return (
    <>
      <ErrorMessages error={error} />
      {onTryAgain && <button className="button" onClick={onTryAgain}>Try again</button>}
    </>
  )
}

// Any other error leaves open whether an earlier request with the same key has arrived
const DEFINITE_REFUSALS = [400, 422]

/**
 * Sends one request at a time. After a success it sends nothing more, because the page is about to change.
 * `onSuccess` isn't called when the client has left the page.
 *
 * The API does requests with the same key only once. The key stays until a definite answer, because a request without one
 * may have arrived. A component that can disappear before that gets `keptKey` from one that stays.
 */
export function useSendOnce<T>(
  request: (key: string) => Promise<T>, onSuccess: (answer: T) => void, keptKey?: RefObject<string | null>,
) {
  const ownKey = useRef<string>(null)
  const keyRef = keptKey ?? ownKey
  const [waiting, setWaiting] = useState(false)
  const [error, setError] = useState<unknown>()
  // State changes only with the next render, too late for a second click right after the first
  const sending = useRef(false)
  const onPage = useRef(false)

  useEffect(() => {
    onPage.current = true
    return () => { onPage.current = false }
  }, [])

  async function send() {
    if (sending.current) {
      return
    }
    sending.current = true
    setWaiting(true)
    setError(undefined)
    try {
      keyRef.current ??= newRequestKey()
      const answer = await request(keyRef.current)
      keyRef.current = null
      if (onPage.current) {
        onSuccess(answer)
      }
    } catch (e) {
      if (e instanceof ApiError && DEFINITE_REFUSALS.includes(e.status)) {
        keyRef.current = null
      }
      sending.current = false
      setWaiting(false)
      setError(e)
    }
  }

  return { waiting, error, send }
}

export function BackToLoans() {
  return <p className="back"><a href="#/loans">Back to your loans</a></p>
}
