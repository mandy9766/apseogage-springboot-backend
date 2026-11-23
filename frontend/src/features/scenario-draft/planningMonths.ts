/** A calendar for editing, never a substitute for calculated forecast amounts. */
export function planningMonths(calculated: string[], baseDate?: string): string[] {
  if (calculated.length) return calculated
  if (!baseDate || !/^\d{4}-\d{2}-\d{2}$/.test(baseDate)) return []
  const date = new Date(`${baseDate}T00:00:00Z`)
  if (!Number.isFinite(date.getTime()) || date.toISOString().slice(0, 10) !== baseDate) return []
  return Array.from({ length: 12 }, (_, index) => {
    const month = new Date(Date.UTC(date.getUTCFullYear(), date.getUTCMonth() + index, 1))
    return month.toISOString().slice(0, 7)
  })
}
