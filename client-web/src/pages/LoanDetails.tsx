import { useCallback, useEffect, useId, useRef, useState, type RefObject } from 'react'
import { loan as loadLoan, postpone, type Loan, type Postpone } from '../api'
import { ErrorMessages } from '../ErrorMessages'
import { formatAmount, formatDate } from '../format'
import { ApiError } from '../http'
import {
  BackToLoans, currentTerms, LoadingOrError, postponesByTime, STATUS_TEXT, useLoaded, useSendOnce,
} from './loanShared'

export function LoanDetails({ id }: { id: number }) {
  const { data: loan, error, setData, tryAgain } = useLoaded(useCallback(() => loadLoan(id), [id]))
  const unknown = error instanceof ApiError && error.status === 404

  function addPostpone(loan: Loan, added: Postpone) {
    setData({ ...loan, loanPostpones: [...loan.loanPostpones, added] })
  }

  return (
    <>
      <h1>Loan {id}</h1>
      {loan ? (
        <div className="card">
          {loan.status === 'NOT_EVALUATED' && <p>We're checking your loan. Reload this page later to see the result.</p>}
          <Details loan={loan} />
          <Postpones loan={loan} />
          {loan.status === 'OPEN' && <PostponeLoan id={id} onPostponed={(added) => { addPostpone(loan, added) }} />}
        </div>
      ) : <LoadingOrError error={error} onTryAgain={unknown ? undefined : tryAgain} />}
      <BackToLoans />
    </>
  )
}

function Details({ loan }: { loan: Loan }) {
  const terms = currentTerms(loan)
  return (
    <dl className="details">
      <dt>Amount</dt><dd>{formatAmount(loan.amount)}</dd>
      <dt>Interest</dt><dd>{terms ? `${terms.interestRate} %` : '–'}</dd>
      <dt>Months</dt><dd>{loan.termInMonths}</dd>
      <dt>Taken on</dt><dd>{formatDate(loan.createdAt)}</dd>
      <dt>Return date</dt><dd>{terms ? formatDate(terms.returnDate) : '–'}</dd>
      <dt>Status</dt><dd>{STATUS_TEXT[loan.status]}</dd>
    </dl>
  )
}

function Postpones({ loan }: { loan: Loan }) {
  const postpones = postponesByTime(loan)
  return postpones.length > 0 && (
    <section className="postpones">
      <h2>Postponed</h2>
      <ol>
        {postpones.map(({ id, returnDate, interestRate }) => (
          <li key={id}>To {formatDate(returnDate)}, with {interestRate} % interest</li>
        ))}
      </ol>
    </section>
  )
}

function PostponeLoan({ id, onPostponed }: { id: number; onPostponed: (added: Postpone) => void }) {
  const [step, setStep] = useState<'start' | 'asking' | 'answered'>('start')
  const [announcement, setAnnouncement] = useState('')
  const keptKey = useRef<string>(null)

  function ask() {
    setStep('asking')
    setAnnouncement('')
  }

  function showPostponed(added: Postpone) {
    onPostponed(added)
    setStep('answered')
    setAnnouncement(`Postponed. The return date is now ${formatDate(added.returnDate)} and the interest ${added.interestRate} %.`)
  }

  return (
    <>
      {step === 'asking'
        ? <Question id={id} keptKey={keptKey} onPostponed={showPostponed} onCancel={() => { setStep('answered') }} />
        : <button className="button" autoFocus={step === 'answered'} onClick={ask}>Postpone</button>}
      <p className="announcement" role="status">{announcement}</p>
    </>
  )
}

function Question({ id, keptKey, onPostponed, onCancel }: {
  id: number
  keptKey: RefObject<string | null>
  onPostponed: (added: Postpone) => void
  onCancel: () => void
}) {
  const { waiting, error, send } = useSendOnce((key) => postpone(id, key), onPostponed, keptKey)
  const question = useRef<HTMLDivElement>(null)
  const textId = useId()

  // Not the button: holding Enter on the first "Postpone" would press the second one too
  useEffect(() => { question.current?.focus() }, [])

  return (
    <div className="question" role="group" aria-labelledby={textId} tabIndex={-1} ref={question}>
      <p id={textId}>This moves the return date and raises the interest.</p>
      <ErrorMessages error={error} />
      <div className="buttons">
        <button className="button" disabled={waiting} onClick={() => void send()}>Postpone</button>
        <button className="button secondary" disabled={waiting} onClick={onCancel}>Cancel</button>
      </div>
    </div>
  )
}
