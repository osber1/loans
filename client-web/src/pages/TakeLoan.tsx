import { useState, type SubmitEvent } from 'react'
import { takeLoan } from '../api'
import { ErrorMessages } from '../ErrorMessages'
import { BackToLoans, useSendOnce } from './loanShared'

export function TakeLoan() {
  const [amount, setAmount] = useState('')
  const [months, setMonths] = useState('')
  const { waiting, error, send } = useSendOnce(
    (key) => takeLoan({ amount: Number(amount), termInMonths: Number(months) }, key),
    // Replaces the form in the history, so that Back leads to the list
    ({ loan }) => { location.replace(`#/loans/${loan.id}`) },
  )

  function submit(event: SubmitEvent) {
    event.preventDefault()
    void send()
  }

  return (
    <>
      <h1>Take a loan</h1>
      <form className="card" onSubmit={submit}>
        <label className="field">
          Amount
          <input type="number" step="any" required value={amount} onChange={(e) => { setAmount(e.target.value) }} />
        </label>
        <label className="field">
          Months
          <input type="number" required value={months} onChange={(e) => { setMonths(e.target.value) }} />
        </label>
        <ErrorMessages error={error} />
        <button className="button" disabled={waiting}>Send</button>
      </form>
      <BackToLoans />
    </>
  )
}
