import { ApiError, TRY_AGAIN } from './http'

export function ErrorMessages({ error }: { error: unknown }) {
  if (!error) {
    return null
  }
  const messages = error instanceof ApiError ? error.messages : [TRY_AGAIN]
  return (
    <div className="error" role="alert">
      {messages.map((message) => <p key={message}>{message}</p>)}
    </div>
  )
}
