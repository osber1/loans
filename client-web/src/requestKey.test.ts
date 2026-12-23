import { afterEach, expect, test, vi } from 'vitest'
import { newRequestKey } from './requestKey'

afterEach(() => {
  vi.unstubAllGlobals()
})

test('makes a new key each time, also where the browser has no randomUUID and subtle', () => {
  const real = crypto
  vi.stubGlobal('crypto', {
    randomUUID: undefined, subtle: undefined, getRandomValues: (bytes: Uint8Array<ArrayBuffer>) => real.getRandomValues(bytes),
  })

  const keys = Array.from({ length: 50 }, newRequestKey)

  expect(new Set(keys).size).toBe(50)
  for (const key of keys) {
    expect(key).toMatch(/^[0-9a-f]{32}$/)
  }
})
