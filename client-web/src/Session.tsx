import { createContext, useContext, useEffect, useState, type ReactNode } from 'react'
import { me, type Client } from './api'
import { accessToken, finishLogin, login, logout } from './auth'
import { ErrorMessages } from './ErrorMessages'
import { ApiError } from './http'

type State =
  | { name: 'loading' | 'staff' }
  | { name: 'ready'; client: Client | null }
  | { name: 'loginFailed' | 'loadFailed'; error: unknown }

const ClientContext = createContext<Client | null>(null)

/** Null: not logged in. */
export function useClient(): Client | null {
  return useContext(ClientContext)
}

export function Session({ children }: { children: ReactNode }) {
  const [state, setState] = useState<State>({ name: 'loading' })

  useEffect(() => {
    let current = true
    void load().then((loaded) => {
      if (current) {
        setState(loaded)
      }
    })
    return () => { current = false }
  }, [])

  async function tryAgain() {
    setState({ name: 'loading' })
    setState(await load())
  }

  const client = state.name === 'ready' ? state.client : null
  return (
    <ClientContext value={client}>
      <header className="header">
        <span className="brand">Loans</span>
        {client && <span>{client.firstName} {client.lastName}</span>}
        {client && <LogoutButton />}
      </header>
      <main>
        {state.name === 'loading' && <Loading />}
        {state.name === 'staff' && (
          <>
            <h1>This website is for clients</h1>
            <LogoutButton />
          </>
        )}
        {state.name === 'loginFailed' && <LoginFailed error={state.error} />}
        {state.name === 'loadFailed' && (
          <>
            <ErrorMessages error={state.error} />
            <button className="button" onClick={() => void tryAgain()}>Try again</button>
          </>
        )}
        {state.name === 'ready' && children}
      </main>
    </ClientContext>
  )
}

/** Starts the login, which comes back to the same address. */
export function LoginRequired() {
  const [error, setError] = useState<unknown>()

  useEffect(() => {
    login().catch(setError)
  }, [])

  return error ? <LoginFailed error={error} /> : <Loading />
}

export function Loading() {
  return <p role="status">Loading…</p>
}

export function useLogin(firstError?: unknown) {
  const [error, setError] = useState(firstError)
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

  return { error, waiting, logIn }
}

function LoginFailed({ error: firstError }: { error: unknown }) {
  const { error, waiting, logIn } = useLogin(firstError)

  return (
    <>
      <ErrorMessages error={error} />
      <button className="button" disabled={waiting} onClick={() => void logIn()}>Log in</button>
    </>
  )
}

function LogoutButton() {
  const [waiting, setWaiting] = useState(false)

  function logOut() {
    setWaiting(true)
    void logout()
  }

  return <button className="button secondary" disabled={waiting} onClick={logOut}>Log out</button>
}

async function load(): Promise<State> {
  try {
    await finishLogin()
  } catch (error) {
    return { name: 'loginFailed', error }
  }
  try {
    return { name: 'ready', client: await accessToken() ? await me() : null }
  } catch (error) {
    return error instanceof ApiError && error.status === 403 ? { name: 'staff' } : { name: 'loadFailed', error }
  }
}
