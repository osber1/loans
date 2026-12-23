import { useEffect, useSyncExternalStore } from 'react'
import { LoanDetails } from './pages/LoanDetails'
import { Loans } from './pages/Loans'
import { Register } from './pages/Register'
import { Start } from './pages/Start'
import { TakeLoan } from './pages/TakeLoan'
import { LoginRequired, Session, useClient } from './Session'

export function App() {
  return (
    <Session>
      <Page />
    </Session>
  )
}

function Page() {
  const address = useSyncExternalStore(onAddressChange, () => location.hash)
  const client = useClient()

  if (address === '#/register') {
    return <Register />
  }
  const loanPage = findLoanPage(address)
  if (loanPage) {
    return client ? loanPage : <LoginRequired key={address} />
  }
  return client ? <Redirect to="#/loans" /> : <Start />
}

function findLoanPage(address: string) {
  switch (address) {
    case '#/loans': return <Loans />
    case '#/loans/new': return <TakeLoan />
  }
  const id = /^#\/loans\/(\d+)$/.exec(address)?.[1]
  return id && <LoanDetails key={id} id={Number(id)} />
}

function Redirect({ to }: { to: string }) {
  useEffect(() => { location.replace(to) }, [to])
  return null
}

function onAddressChange(listener: () => void) {
  addEventListener('hashchange', listener)
  return () => { removeEventListener('hashchange', listener) }
}
