import { loans, type Loan } from '../api'
import { formatAmount, formatDate } from '../format'
import { currentTerms, LoadingOrError, STATUS_TEXT, useLoaded } from './loanShared'

export function Loans() {
  const { data, error, tryAgain } = useLoaded(loans)
  return (
    <>
      <div className="title">
        <h1>Your loans</h1>
        <a className="button" href="#/loans/new">Take a loan</a>
      </div>
      {data ? <LoanList loans={data} /> : <LoadingOrError error={error} onTryAgain={tryAgain} />}
    </>
  )
}

function LoanList({ loans }: { loans: Loan[] }) {
  if (!loans.length) {
    return <p>You have no loans yet</p>
  }
  const newestFirst = loans.toSorted((a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt) || b.id - a.id)
  return (
    <ul className="loans">
      {newestFirst.map((loan) => <li key={loan.id}><LoanLink loan={loan} /></li>)}
    </ul>
  )
}

function LoanLink({ loan }: { loan: Loan }) {
  const { returnDate } = currentTerms(loan)
  return (
    <a href={`#/loans/${loan.id}`}>
      <strong>{formatAmount(loan.amount)}</strong>{' '}
      <span>{STATUS_TEXT[loan.status]}</span>{' '}
      {returnDate && <span>Return by {formatDate(returnDate)}</span>}
    </a>
  )
}
