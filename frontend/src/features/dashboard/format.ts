/** Display conversion only. Preserve the server's integer won, without rounding. */
export function formatManWon(amount: number, signed = false): string {
  if (!Number.isSafeInteger(amount)) throw new Error('원 단위 안전 정수가 필요합니다')
  const value = BigInt(Math.abs(amount))
  const fraction = String(value % 10_000n)
    .padStart(4, '0')
    .replace(/0+$/, '')
  const prefix = amount < 0 ? '-' : signed && amount > 0 ? '+' : ''
  return (
    prefix + (value / 10_000n).toLocaleString('ko-KR') + (fraction ? '.' + fraction : '') + '만원'
  )
}
