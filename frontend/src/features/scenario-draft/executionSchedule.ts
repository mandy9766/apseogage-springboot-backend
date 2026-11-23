/**
 * 회차 시작 월(`executionMonths`)과 회차 길이(`runDurationMonths`)의 **단 하나의 파생기**.
 *
 * <h2>왜 한 곳인가</h2>
 * `BR-047` 은 "executionMonths 는 회차 시작 월, runDurationMonths 는 회차 길이" 라고 정했다.
 * 규칙을 여러 곳에 두면 한쪽만 고쳐져 10~12월 한 회차가 세 회차로 읽힌다.
 *
 * <h2>회차는 `SimWhen` 이 정하고 위치는 `SimPlace` 가 정한다</h2>
 * `prototypeWindow.simRuns` 는 타임라인에 **한 회차만** 그린다 (`offs = [0]` 고정) —
 * 배치 화면이 "유형에 맞는 최적 배치 하나" 를 보여주기 위한 것이다. 그 결과를 그대로
 * 계약에 실으면 사장님이 10월·12월·2월을 골라도 **한 달만** 나간다.
 *
 * <p>그래서 `executionStartIndexes` 는 회차 집합과 길이를 `SimWhen` 의 `plans[card]` 에서 읽고,
 * 배치가 옮긴 만큼(`배치된 시작월 − 원래 첫 시작월`)을 **전체에 함께 적용**한다.
 * 개수와 간격이 보존된다 (`FR-SCN-019` · `BR-047`).
 *
 * <h2>넘치면 일부를 버리지 않는다</h2>
 * 이동한 회차 중 하나라도 1년 밖으로 나가면 **아무것도 보내지 않는다**. `BR-047` 은 "겹침·기간
 * 초과를 **확인 없이 수정**하지 않는다" 고 정했다. 세 회차 중 둘만 보내는 것은 사장님이 만들지
 * 않은 계획을 계약에 싣는 것이다.
 *
 * <p>이동량을 유효 범위로 **줄이는** 선택지도 있으나, 그러면 화면은 카드를 옮긴 자리에 그리는데
 * 계약은 다른 달을 말하게 된다. `SimPlace` 의 이동 경계(`simulation.tsx` 키보드 이동)는 **첫 회차
 * 길이만** 보므로 화면이 먼저 같은 규칙을 갖지 않는 한 줄일 수 없다 — `docs/open-questions.md` OQ-056.
 *
 * <h2>월을 지어내지 않는다</h2>
 * 화면 라벨(`9월`)에는 연도가 없어 서버의 기간 가드가 대조할 수 없다. `YYYY-MM` 은 기본 예상
 * 12개월에서만 얻고, 그것을 확인하지 못했으면 `executionMonths` 는 **빈 배열**이다.
 * 빈 배열을 "월 없음" 으로 주장하지 않는 것은 호출자의 몫이다 (`useCardImpact` 의 `NO_MONTHS`).
 */
import type { CardSchedule } from './cardDraft'

/** 앞으로 1년. 화면의 열두 칸과 기본 예상 12개월이 같은 길이다. */
export const MONTH_SLOTS = 12

/** `FR-SCN-030` — 직접 고른 실행 월인지, 앞서가게에 맡긴 것인지. */
export type ScheduleMode = 'USER_SELECTED' | 'AUTO_PLACED'

/**
 * 고른 회차를 계약 값으로 옮긴 결과. 사장님이 할 일이 갈래마다 다르므로 나눈다.
 *
 * - `READY` — 옮겼다. 실행 월이 비었다면 그건 **월 표기(`YYYY-MM`)를 모르는** 것이다.
 * - `OVERLAPPING_RUNS` — 같은 카드의 반복 회차가 겹친다. 다른 카드와의 동시 실행은 허용한다.
 * - `NO_START_MONTHS` — 시작 월을 하나도 고르지 않았다. 기간 정하기에서 고르면 된다.
 * - `OUT_OF_RANGE` — 회차가 1년을 벗어난다. 회차나 배치를 조정해야 한다.
 */
export type ScheduleState = 'READY' | 'NO_START_MONTHS' | 'OUT_OF_RANGE' | 'OVERLAPPING_RUNS'

export interface CardExecutionSchedule {
  scheduleMode: ScheduleMode
  /** `YYYY-MM` 회차 시작 월. 중복 없는 오름차순. 확인하지 못했으면 빈 배열이다. */
  executionMonths: string[]
  /** 한 회차의 길이 1~12. 실행 월 개수와 섞이지 않는다. */
  runDurationMonths: number
  /** 고른 회차를 **손대지 않고** 계약 값으로 옮긴 결과. 갈래마다 사장님이 할 일이 다르다. */
  scheduleState: ScheduleState
}

export interface ExecutionScheduleInput {
  /**
   * 회차 시작 월 index. 중복·역순을 허용하며 여기서 정리한다.
   * `null` 은 **회차를 그대로 옮길 수 없다**는 뜻이다 (`executionStartIndexes`).
   */
  startIndexes: readonly number[] | null
  runDurationMonths: number
  /** 기본 예상 12개월의 `YYYY-MM`. 12개가 아니면 실행 월을 만들지 않는다. */
  basisMonths: readonly string[]
  autoPlaced?: boolean
}

const isMonthIndex = (value: unknown): value is number =>
  typeof value === 'number' && Number.isInteger(value) && value >= 0 && value < MONTH_SLOTS

/** `simRuns` 의 `[시작, 끝]` 쌍에서 시작 월만 꺼낸다. 배치를 옮긴 뒤의 실제 회차다. */
export const runStartIndexes = (runs: readonly (readonly number[])[]): number[] =>
  runs.map((run) => run?.[0]).filter(isMonthIndex)

/** `simRuns` 의 첫 회차 길이. 회차가 없으면 1개월로 본다. */
export const runDurationOf = (runs: readonly (readonly number[])[]): number => {
  const first = runs[0]
  return first && isMonthIndex(first[0]) && isMonthIndex(first[1]) ? first[1] - first[0] + 1 : 1
}

export function executionSchedule({
  startIndexes,
  runDurationMonths,
  basisMonths,
  autoPlaced = false,
}: ExecutionScheduleInput): CardExecutionSchedule {
  const starts = startIndexes
    ? [...new Set(startIndexes.filter(isMonthIndex))].sort((a, b) => a - b)
    : []
  const duration =
    typeof runDurationMonths === 'number' && Number.isFinite(runDurationMonths)
      ? Math.min(MONTH_SLOTS, Math.max(1, Math.round(runDurationMonths)))
      : 1
  // Compare runs within this card only. Independent cards may execute together.
  const overlaps = starts.some((start, index) => index > 0 && start < starts[index - 1]! + duration)
  return {
    scheduleMode: autoPlaced ? 'AUTO_PLACED' : 'USER_SELECTED',
    executionMonths:
      startIndexes && !overlaps && basisMonths.length === MONTH_SLOTS
        ? starts.map((index) => basisMonths[index]).filter((month): month is string => !!month)
        : [],
    runDurationMonths: duration,
    scheduleState:
      startIndexes === null ? 'OUT_OF_RANGE' : overlaps ? 'OVERLAPPING_RUNS' : starts.length ? 'READY' : 'NO_START_MONTHS',
  }
}

/** `SimWhen` 이 정한 회차 길이가 정본이다. 모르면 배치가 그린 첫 회차에서 센다. */
export const scheduleDuration = (
  schedule: CardSchedule | null | undefined,
  runs: readonly (readonly number[])[],
): number =>
  typeof schedule?.len === 'number' && Number.isFinite(schedule.len)
    ? schedule.len
    : runDurationOf(runs)

/**
 * 계약에 실을 **회차 시작 월 index 집합**.
 *
 * <p>`SimWhen` 이 정한 회차(`schedule.starts`)를 기준으로 삼고, `SimPlace` 가 카드를 옮긴 만큼
 * 전체를 같이 옮긴다. `simRuns` 가 첫 회차만 돌려주기 때문에 그 결과만 보면 나머지 회차가 사라진다.
 *
 * <h2>배치 위치는 사장님의 선택이 아니다</h2>
 * `schedule` 이 **없을 때만**(옛 초안 — `SimWhen` 회차 개념 자체가 없다) 배치가 말하는 그대로 둔다.
 * `schedule` 이 있는데 `starts` 가 비었으면 사장님이 시작 월을 하나도 고르지 않은 것이다.
 * 그때 `SimWhen` 은 배치용으로 임시 위치를 만들어 주는데(`starts` 가 비면 `[2, 2]`), 그것은
 * **고른 월이 아니다.** `USER_SELECTED` 의 실행 월은 사장님이 직접 고른 월이므로 빈 배열을 유지한다.
 *
 * <h2>기간 검사는 배치 유무와 무관하다</h2>
 * 배치가 아직 없어도(`runs` 가 빈 복원 초안·요청 조립 경계) 고른 회차가 1년을 넘을 수 있다.
 * `{ starts: [11], len: 3 }` 은 12월부터 3개월이라 넘친다. 이동량만 `0` 일 뿐 검사는 같다.
 *
 * @returns 고른 회차가 없으면 `[]`. 회차가 하나라도 1년 밖으로 나가거나 12칸 밖의 값이 섞여
 *          있으면 `null` — **일부만 골라 보내지 않는다** (`BR-047`).
 */
export function executionStartIndexes(
  schedule: CardSchedule | null | undefined,
  runs: readonly (readonly number[])[],
): number[] | null {
  const placed = runStartIndexes(runs)
  // 옛 초안 — 회차 개념이 없다. 배치가 말하는 그대로 둔다.
  if (!schedule) return placed

  const starts = Array.isArray(schedule.starts) ? schedule.starts : []
  // 시작 월을 하나도 고르지 않았다. 배치의 임시 위치를 확정 실행 월로 만들지 않는다.
  if (!starts.length) return []
  // 회차에 12칸 밖의 값이 섞였다. 성한 것만 골라 계속 진행하면 회차를 조용히 지우는 것이다.
  if (!starts.every(isMonthIndex)) return null

  const authored = [...new Set(starts)].sort((a, b) => a - b)
  const duration = Math.max(1, Math.round(scheduleDuration(schedule, runs)))
  // 배치가 없으면 옮길 것도 없다. 그래도 고른 회차 자체가 1년에 들어가는지는 확인한다.
  const shift = placed.length ? placed[0]! - authored[0]! : 0
  const moved = authored.map((start) => start + shift)
  const fits = (start: number) => isMonthIndex(start) && start + duration <= MONTH_SLOTS
  return moved.every(fits) ? moved : null
}
