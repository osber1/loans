import { act, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { CLIENT, json, openAddress, stubFetch, unreachable } from '../testing'
import { Register } from './Register'

const CLIENTS = '/api/v1/clients'
const INPUT = {
  'First name': 'Ona',
  'Last name': 'Onaitė',
  'Email': 'ona@example.com',
  'Phone number': '37060000000',
  'Personal code': '12345678901',
}

beforeEach(() => {
  sessionStorage.clear()
  openAddress('/app/#/register')
})

afterEach(() => {
  vi.unstubAllGlobals()
})

function field(label: string) {
  return screen.getByLabelText<HTMLInputElement>(label)
}

function sendButton() {
  return screen.getByRole<HTMLButtonElement>('button', { name: 'Register' })
}

function fillIn(changes: Partial<typeof INPUT> = {}) {
  for (const [label, value] of Object.entries({ ...INPUT, ...changes })) {
    fireEvent.change(field(label), { target: { value } })
  }
}

function input() {
  return Object.fromEntries(Object.keys(INPUT).map((label) => [label, field(label).value]))
}

async function messages() {
  return [...(await screen.findByRole('alert')).children].map((message) => message.textContent)
}

test.each([
  ['First name', 'text', 'given-name', ''],
  ['Last name', 'text', 'family-name', ''],
  ['Email', 'email', 'email', ''],
  ['Phone number', 'tel', 'tel', ''],
  ['Personal code', 'text', 'off', 'numeric'],
])('%s has the right keyboard and suggestions', (label, type, autocomplete, inputMode) => {
  render(<Register />)

  expect(field(label).type).toBe(type)
  expect(field(label).getAttribute('autocomplete')).toBe(autocomplete)
  expect(field(label).getAttribute('inputmode') ?? '').toBe(inputMode)
})

test('sends all fields and says what happens next', async () => {
  const { requests } = stubFetch({ [CLIENTS]: () => json(200, CLIENT) })
  render(<Register />)
  fillIn()

  fireEvent.click(sendButton())

  const heading = await screen.findByRole('heading', { level: 1, name: 'Check your email' })
  expect(document.activeElement).toBe(heading)
  expect(screen.getByText(/ona@example\.com/)).toBeTruthy()
  expect(screen.getAllByRole('listitem')).toHaveLength(3)
  expect(screen.queryByRole('button')).toBeNull()
  expect(requests(CLIENTS).map(({ body }) => JSON.parse(body as string) as unknown)).toEqual([{
    firstName: 'Ona', lastName: 'Onaitė', email: 'ona@example.com', phoneNumber: '37060000000', personalCode: '12345678901',
  }])
})

test.each(Object.keys(INPUT))('sends nothing without %s', (label) => {
  const { requests } = stubFetch({ [CLIENTS]: () => json(200, CLIENT) })
  render(<Register />)
  fillIn({ [label]: '' })

  fireEvent.click(sendButton())

  expect(requests(CLIENTS)).toHaveLength(0)
})

test('leaves the other rules to the API and shows all its messages with the names of the fields', async () => {
  stubFetch({
    [CLIENTS]: () => json(400, {
      detail: 'Invalid request content.',
      errors: [
        'firstName: First name must be not empty.',
        'email: must be a well-formed email address',
        'phoneNumber: Invalid phone number provided.',
        'personalCode: Personal code must contain only digits.',
        'personalCode: Personal code must be 11 digits length.',
      ],
    }),
  })
  const wrong = { 'First name': ' ', 'Phone number': '1', 'Personal code': 'abc' }
  render(<Register />)
  fillIn(wrong)

  fireEvent.click(sendButton())

  expect(await messages()).toEqual([
    'First name must be not empty.',
    'Email: must be a well-formed email address',
    'Phone number: Invalid phone number provided.',
    'Personal code must contain only digits.',
    'Personal code must be 11 digits length.',
  ])
  expect(input()).toEqual({ ...INPUT, ...wrong })
  expect(Object.keys(INPUT).filter((label) => field(label).getAttribute('aria-invalid') === 'true'))
    .toEqual(['First name', 'Email', 'Phone number', 'Personal code'])
})

test('shows a message that belongs to no field as it is', async () => {
  stubFetch({ [CLIENTS]: () => json(409, { detail: 'Client with personal code already exists.' }) })
  render(<Register />)
  fillIn()

  fireEvent.click(sendButton())

  expect(await messages()).toEqual(['Client with personal code already exists.'])
  expect(input()).toEqual(INPUT)
})

test('can be sent again after a failure', async () => {
  stubFetch({ [CLIENTS]: unreachable })
  render(<Register />)
  fillIn()
  fireEvent.click(sendButton())
  expect(await messages()).toEqual(['Try again later.'])
  expect(input()).toEqual(INPUT)

  stubFetch({ [CLIENTS]: () => json(200, CLIENT) })
  fireEvent.click(sendButton())

  expect(screen.queryByRole('alert')).toBeNull()
  await screen.findByText('Check your email')
})

test('is sent once, also before React has rendered again and by pressing Enter while waiting', async () => {
  let answer: (response: Response) => void = () => {}
  const { requests } = stubFetch({ [CLIENTS]: () => new Promise<Response>((resolve) => { answer = resolve }) })
  render(<Register />)
  fillIn()
  const form = sendButton().form!

  act(() => {
    form.requestSubmit()
    form.requestSubmit()
  })
  expect(sendButton().disabled).toBe(true)
  fireEvent.submit(form)

  expect(requests(CLIENTS)).toHaveLength(1)
  answer(json(200, CLIENT))
  await screen.findByText('Check your email')
})

test('names the address the link was sent to, not one typed while waiting', async () => {
  let answer: (response: Response) => void = () => {}
  stubFetch({ [CLIENTS]: () => new Promise<Response>((resolve) => { answer = resolve }) })
  render(<Register />)
  fillIn()
  fireEvent.click(sendButton())

  fillIn({ Email: 'other@example.com' })
  answer(json(200, CLIENT))

  await screen.findByText(/ona@example\.com/)
})

test('shows HTML in the input and in messages as text', async () => {
  const name = '<b>x</b>'
  stubFetch({ [CLIENTS]: () => json(400, { detail: `${name} is wrong` }) })
  const { container } = render(<Register />)
  fillIn({ 'First name': name })

  fireEvent.click(sendButton())

  expect(await messages()).toEqual([`${name} is wrong`])
  expect(field('First name').value).toBe(name)
  expect(container.querySelector('b')).toBeNull()
})
