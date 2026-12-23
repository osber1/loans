const AMOUNT = new Intl.NumberFormat('en', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const MONTH = new Intl.DateTimeFormat('en', { month: 'short' })

export function formatAmount(amount: number): string {
  return AMOUNT.format(amount)
}

export function formatDate(date: string): string {
  const day = new Date(date)
  return `${day.getDate()} ${MONTH.format(day)} ${day.getFullYear()}`
}
