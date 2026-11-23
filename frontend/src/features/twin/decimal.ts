// Decimal text stays exact until the server evaluates it. No financial arithmetic here.
export class ExactDecimal {
  readonly text: string
  constructor(text: string) {
    this.text = text
  }
}
function shift(text: string, places: number): string {
  const match = /^(-?)(\d+)(?:\.(\d+))?(?:[eE]([+-]?\d+))?$/.exec(text)
  if (!match) throw new Error('올바른 십진수를 입력해 주세요.')
  const exponent = Number(match[4] ?? 0) + places
  if (Math.abs(exponent) > 1000 || text.length > 1100)
    throw new Error('지원하는 정밀도를 초과했어요.')
  const digits = match[2]! + (match[3] ?? '')
  const point = match[2]!.length + exponent
  const expanded =
    point <= 0
      ? `0.${'0'.repeat(-point)}${digits}`
      : point >= digits.length
        ? digits + '0'.repeat(point - digits.length)
        : `${digits.slice(0, point)}.${digits.slice(point)}`
  const [whole, fraction = ''] = expanded.split('.')
  const tail = fraction.replace(/0+$/, '')
  const value = whole!.replace(/^0+(?=\d)/, '') + (tail ? `.${tail}` : '')
  return value === '0' ? '0' : match[1] + value
}
export const decimal = (text: string) => new ExactDecimal(shift(text, 0))
export function percent(text: string): ExactDecimal {
  if (!/^-?\d+(?:\.\d+)?$/.test(text))
    throw new Error('비율을 입력해 주세요. 빈 값은 0이 아니에요.')
  if ((text.split('.')[1]?.length ?? 0) > 36)
    throw new Error('지원하는 정밀도는 소수점 이하 36자리예요.')
  return new ExactDecimal(shift(text, -2))
}
export const percentageText = (value: ExactDecimal | number | null | undefined) =>
  value == null ? '' : shift(value instanceof ExactDecimal ? value.text : String(value), 2)

export function stringifyExact(value: unknown): string {
  if (value instanceof ExactDecimal) return value.text
  if (Array.isArray(value)) return `[${value.map(stringifyExact).join(',')}]`
  if (value && typeof value === 'object')
    return `{${Object.entries(value)
      .filter(([, v]) => v !== undefined)
      .map(([k, v]) => `${JSON.stringify(k)}:${stringifyExact(v)}`)
      .join(',')}}`
  return JSON.stringify(value)
}

// Tag all JSON string/number tokens before JSON.parse can round them. Original strings
// (including keys) are separately tagged so response strings cannot impersonate numbers.
// Only decimal fields inside approved/estimated assumptions receive ExactDecimal objects.
export async function decodeTwinResponse(response: Response): Promise<unknown> {
  const text = await response.text()
  const tagged = text.replace(/"(?:[^"\\]|\\.)*"|-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?/g, (token) =>
    JSON.stringify(token[0] === '"' ? `s${JSON.parse(token)}` : `n${token}`),
  )
  function restore(value: unknown, path: string[]): unknown {
    if (typeof value === 'string') {
      if (value[0] === 's') return value.slice(1)
      const key = path.at(-1)
      const approved = path.includes('assumptions') || path.includes('baselineAssumptions') || path.includes('estimatedAssumptions')
      return approved &&
        (['monthlyGrowthRate', 'rate', 'share', 'feeRate'].includes(key ?? '') ||
          path.includes('seasonality'))
        ? decimal(value.slice(1))
        : Number(value.slice(1))
    }
    if (Array.isArray(value)) return value.map((v, i) => restore(v, [...path, String(i)]))
    if (value && typeof value === 'object')
      return Object.fromEntries(
        Object.entries(value).map(([k, v]) => [k.slice(1), restore(v, [...path, k.slice(1)])]),
      )
    return value
  }
  return restore(JSON.parse(tagged), [])
}
