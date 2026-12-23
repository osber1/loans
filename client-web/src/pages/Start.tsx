import { ErrorMessages } from '../ErrorMessages'
import { useLogin } from '../Session'

export function Start() {
  const { error, waiting, logIn } = useLogin()

  return (
    <div className="card">
      <h1>Loans</h1>
      <p>Take a loan, see when to return it, and postpone it if you need more time. Register first if you are new here.</p>
      <ErrorMessages error={error} />
      <div className="buttons">
        <button className="button" disabled={waiting} onClick={() => void logIn()}>Log in</button>
        <a className="button secondary" href="#/register">Register</a>
      </div>
    </div>
  )
}
