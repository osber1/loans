import { useEffect, useRef, useState, type InputHTMLAttributes, type SubmitEvent } from 'react'
import { register, type Registration } from '../api'
import { ErrorMessages } from '../ErrorMessages'
import { ApiError } from '../http'

type Field = InputHTMLAttributes<HTMLInputElement> & { name: keyof Registration; label: string }

const FIELDS: Field[] = [
  { name: 'firstName', label: 'First name', autoComplete: 'given-name' },
  { name: 'lastName', label: 'Last name', autoComplete: 'family-name' },
  { name: 'email', label: 'Email', type: 'email', autoComplete: 'email' },
  { name: 'phoneNumber', label: 'Phone number', type: 'tel', autoComplete: 'tel' },
  { name: 'personalCode', label: 'Personal code', inputMode: 'numeric', autoComplete: 'off' },
]

export function Register() {
  const [error, setError] = useState<unknown>()
  const [waiting, setWaiting] = useState(false)
  const [sentTo, setSentTo] = useState<string>()
  // The state changes only with the next render, too late for a quick second click
  const sending = useRef(false)

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    if (sending.current) {
      return
    }
    sending.current = true
    const registration = Object.fromEntries(new FormData(event.currentTarget)) as Registration
    setError(undefined)
    setWaiting(true)
    try {
      await register(registration)
      setSentTo(registration.email)
    } catch (e) {
      setError(e)
    } finally {
      sending.current = false
      setWaiting(false)
    }
  }

  if (sentTo) {
    return <CheckEmail address={sentTo} />
  }
  return (
    <form className="card" onSubmit={(event) => void submit(event)}>
      <h1>Register</h1>
      {FIELDS.map(({ label, ...input }) => (
        <label key={input.name} className="field">
          {label}
          <input {...input} required aria-invalid={isWrong(input.name, error)} />
        </label>
      ))}
      <ErrorMessages error={withLabels(error)} />
      <button className="button" disabled={waiting}>Register</button>
    </form>
  )
}

function CheckEmail({ address }: { address: string }) {
  const heading = useRef<HTMLHeadingElement>(null)

  useEffect(() => { heading.current?.focus() }, [])

  return (
    <div className="card">
      <h1 ref={heading} tabIndex={-1}>Check your email</h1>
      <p>We sent a link to <strong>{address}</strong>. What to do next:</p>
      <ol>
        <li>Open the link and activate your account.</li>
        <li>Choose a password with the link in our second email.</li>
        <li>Log in.</li>
      </ol>
    </div>
  )
}

function isWrong(name: string, error: unknown) {
  return error instanceof ApiError && error.messages.some((message) => message.startsWith(`${name}: `))
}

function withLabels(error: unknown) {
  return error instanceof ApiError ? new ApiError(error.status, error.messages.map(withLabel)) : error
}

/** The API writes "firstName: First name must be not empty." or "email: must be a well-formed email address". */
function withLabel(message: string) {
  const field = FIELDS.find(({ name }) => message.startsWith(`${name}: `))
  if (!field) {
    return message
  }
  const text = message.slice(field.name.length + 2)
  return text.startsWith(field.label) ? text : `${field.label}: ${text}`
}
