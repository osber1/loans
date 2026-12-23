/** Doesn't use `crypto.randomUUID`, which browsers offer only over HTTPS and on localhost. */
export function newRequestKey(): string {
  return Array.from(crypto.getRandomValues(new Uint8Array(16)), (byte) => byte.toString(16).padStart(2, '0')).join('')
}
