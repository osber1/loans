import { expect, test } from 'vitest'
import { formatAmount, formatDate } from './format'

test.each([[100, '100.00'], [1234.5, '1,234.50'], [0.1, '0.10']])('the amount %d is shown as %s', (amount, text) => {
  expect(formatAmount(amount)).toBe(text)
})

test.each([
  ['2027-12-23T12:00:00Z', '23 Dec 2027'],
  ['2027-09-01T12:00:00.123456+03:00', '1 Sep 2027'],
])('the date %s is shown as %s', (date, text) => {
  expect(formatDate(date)).toBe(text)
})
