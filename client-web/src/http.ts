export const TRY_AGAIN = 'Try again later.'

const TIMEOUT_MS = 15_000

export class ApiError extends Error {
  readonly status: number
  readonly messages: string[]

  constructor(status = 0, messages = [TRY_AGAIN]) {
    super(messages.join(' '))
    this.name = 'ApiError'
    this.status = status
    this.messages = messages
  }
}

/** `body` is undefined when the answer isn't JSON. */
export type Answer = { status: number; body: unknown }

export async function send(url: string, request: RequestInit = {}): Promise<Answer> {
  try {
    const response = await fetch(url, { ...request, signal: AbortSignal.timeout(TIMEOUT_MS) })
    return { status: response.status, body: parseJson(await response.text()) }
  } catch {
    throw new ApiError()
  }
}

export function parseJson(text: string | null): unknown {
  try {
    return JSON.parse(text ?? '')
  } catch {
    return undefined
  }
}
