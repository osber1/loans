import { useState } from 'react'
import { login } from '../auth'
import { ErrorMessages } from '../ErrorMessages'

export function Start() {
  const [error, setError] = useState<unknown>()
  const [waiting, setWaiting] = useState(false)

  async function logIn() {
    setError(undefined)
    setWaiting(true)
    try {
      await login()
    } catch (e) {
      setError(e)
      setWaiting(false)
    }
  }

  return (
    <div className="card">
      <h1>Loans</h1>
      <p>Take a loan, see when to return it, and postpone it if you need more time. Register first if you are new here.</p>
      <ErrorMessages error={error} />
      <div className="actions">
        <button className="button" disabled={waiting} onClick={() => void logIn()}>Log in</button>
        <a className="button secondary" href="#/register">Register</a>
      </div>
    </div>
  )
}
