const knownLimitations: [string, string][] = [
  ['부채 상환의 원금·이자 분리를 제공하지 않습니다', '대출 상환액은 원금과 이자를 나누지 않고 한 번에 반영했어요.'],
  ['반복 현금흐름이 비어 있습니다', '매달 반복되는 거래는 아직 따로 묶지 않았어요.'],
]
/**
 * 계산 한계 목록을 사장님 말로 바꾼다 (OQ-060 — 화면 문구만, 데이터는 그대로).
 * 내부 코드(UPPER_SNAKE)는 숨기고, 코드뿐이라 남는 문장이 없으면 한 줄로만 알린다.
 */
export function readableLimitations(lines: readonly string[]) {
  const readable = lines
    .map((line) => line.trim())
    .filter((line) => line && !/^[A-Z0-9_]+$/.test(line))
    .map(
      (line) =>
        knownLimitations.find(([start]) => line.startsWith(start))?.[1] ??
        line.replace(/\s*\((OI|OQ)-\d+\)/g, ''),
    )
  if (lines.length && !readable.length) return ['자동 예상이라 실제와 다를 수 있어요.']
  return [...new Set(readable)]
}
