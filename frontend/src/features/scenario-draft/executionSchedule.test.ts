import { describe, expect, it } from 'vitest'
import {
  executionSchedule,
  executionStartIndexes,
  runDurationOf,
  runStartIndexes,
  scheduleDuration,
  type ExecutionScheduleInput,
} from './executionSchedule'

/** 기본 예상 12개월. 화면 라벨('9월')과 달리 연도가 있다. */
const BASIS = [
  '2026-09',
  '2026-10',
  '2026-11',
  '2026-12',
  '2027-01',
  '2027-02',
  '2027-03',
  '2027-04',
  '2027-05',
  '2027-06',
  '2027-07',
  '2027-08',
]

const schedule = (patch: Partial<ExecutionScheduleInput> = {}) =>
  executionSchedule({
    startIndexes: [1],
    runDurationMonths: 1,
    basisMonths: BASIS,
    ...patch,
  })

describe('executionMonths 는 회차 시작 월이다 (BR-047 · FR-SCN-030)', () => {
  it('10~12월 한 회차는 시작 월 하나다 — 세 회차가 아니다', () => {
    const result = schedule({ startIndexes: [1], runDurationMonths: 3 })
    expect(result.executionMonths).toEqual(['2026-10'])
    expect(result.runDurationMonths).toBe(3)
  })

  it('비연속 회차를 그대로 싣는다', () => {
    expect(schedule({ startIndexes: [0, 4, 9] }).executionMonths).toEqual([
      '2026-09',
      '2027-01',
      '2027-06',
    ])
  })

  it('중복을 지우고 오름차순으로 만든다', () => {
    expect(schedule({ startIndexes: [4, 0, 4, 2] }).executionMonths).toEqual([
      '2026-09',
      '2026-11',
      '2027-01',
    ])
  })

  it('12칸 밖의 index 는 버린다', () => {
    expect(schedule({ startIndexes: [-1, 3, 12, 1.5] }).executionMonths).toEqual(['2026-12'])
  })
})

describe('사장님이 할 일에 따라 세 갈래로 나눈다 (BR-047)', () => {
  it('회차를 그대로 옮길 수 없으면 OUT_OF_RANGE 다', () => {
    const result = schedule({ startIndexes: null })
    expect(result.executionMonths).toEqual([])
    expect(result.scheduleState).toBe('OUT_OF_RANGE')
  })

  it('고른 회차가 없으면 NO_START_MONTHS 다 — 기간 정하기에서 고르면 풀린다', () => {
    const result = schedule({ startIndexes: [] })
    expect(result.executionMonths).toEqual([])
    expect(result.scheduleState).toBe('NO_START_MONTHS')
  })

  it('월 표기만 모르는 것은 READY 다 — 기본 예상이 와야 풀린다', () => {
    const noBasis = schedule({ basisMonths: [] })
    expect(noBasis.executionMonths).toEqual([])
    expect(noBasis.scheduleState).toBe('READY')
  })

  it('정상일 때는 READY 다', () => {
    expect(schedule().scheduleState).toBe('READY')
  })
})

describe('월을 지어내지 않는다', () => {
  it('기본 예상을 확인하지 못하면 빈 배열이다', () => {
    expect(schedule({ basisMonths: [] }).executionMonths).toEqual([])
  })

  it('12개월이 아니면 만들지 않는다 — 부분 표기를 섞지 않는다', () => {
    expect(schedule({ basisMonths: BASIS.slice(0, 6) }).executionMonths).toEqual([])
  })

  it('월을 몰라도 회차 길이는 남는다 — 둘은 별개 값이다', () => {
    expect(schedule({ basisMonths: [], runDurationMonths: 4 }).runDurationMonths).toBe(4)
  })
})

describe('회차 길이는 1~12 다', () => {
  it('0 이하는 1개월로 본다 — 일회 지출을 0번 실행하지 않는다', () => {
    expect(schedule({ runDurationMonths: 0 }).runDurationMonths).toBe(1)
  })

  it('12를 넘지 않는다', () => {
    expect(schedule({ runDurationMonths: 99 }).runDurationMonths).toBe(12)
  })

  it('숫자가 아니면 1개월이다', () => {
    expect(schedule({ runDurationMonths: Number.NaN }).runDurationMonths).toBe(1)
  })
})

describe('scheduleMode 를 명시한다 (FR-SCN-030)', () => {
  it('직접 고른 월은 USER_SELECTED 다', () => {
    expect(schedule().scheduleMode).toBe('USER_SELECTED')
  })

  it('앞서가게에 맡긴 카드는 AUTO_PLACED 다', () => {
    expect(schedule({ autoPlaced: true }).scheduleMode).toBe('AUTO_PLACED')
  })
})

describe('simRuns 어댑터', () => {
  it('회차 쌍에서 시작 월만 꺼낸다', () => {
    expect(
      runStartIndexes([
        [2, 4],
        [7, 9],
      ]),
    ).toEqual([2, 7])
  })

  it('첫 회차 길이를 센다', () => {
    expect(runDurationOf([[2, 4]])).toBe(3)
  })

  it('회차가 없으면 1개월이다', () => {
    expect(runDurationOf([])).toBe(1)
    expect(runStartIndexes([])).toEqual([])
  })
})

/**
 * `prototypeWindow.simRuns` 는 타임라인에 **첫 회차 하나만** 그린다 (`offs = [0]` 고정).
 * 그 결과만 계약에 실으면 사장님이 고른 비연속 회차가 한 달로 줄어든다.
 */
describe('회차 집합은 SimWhen 이 정하고 위치는 SimPlace 가 정한다 (FR-SCN-019 · BR-047)', () => {
  const authored = { starts: [1, 3, 5], len: 1 }

  it('배치가 첫 회차만 돌려줘도 고른 회차가 전부 남는다', () => {
    expect(executionStartIndexes(authored, [[1, 1]])).toEqual([1, 3, 5])
  })

  it('카드를 옮기면 회차 전체가 같이 움직이고 간격이 보존된다', () => {
    // 첫 회차를 1월(index 4)로 옮기면 +3 이동이다. 간격 2·2 는 그대로다.
    expect(executionStartIndexes(authored, [[4, 4]])).toEqual([4, 6, 8])
  })

  it('앞으로 옮겨도 간격이 보존된다', () => {
    expect(executionStartIndexes({ starts: [4, 7], len: 1 }, [[1, 1]])).toEqual([1, 4])
  })

  /* `BR-047` — 기간 초과를 확인 없이 수정하지 않는다. 세 회차 중 둘만 보내면
     사장님이 만들지 않은 계획을 계약에 싣는 것이다. */
  it('옮긴 회차 하나가 1년을 넘으면 일부만 보내지 않고 통째로 막는다', () => {
    // starts [0,6,9] · len 3 은 SimWhen 이 만들 수 있는 값이다 (9+3=12).
    // +2 로 옮기면 마지막 회차가 11+3=14 로 넘친다.
    expect(executionStartIndexes({ starts: [0, 6, 9], len: 3 }, [[2, 4]])).toBeNull()
  })

  it('딱 맞게 들어가면 막지 않는다 — 경계에서 과잉 차단하지 않는다', () => {
    // +0 이동. 마지막 회차 9+3=12 로 정확히 1년이다.
    expect(executionStartIndexes({ starts: [0, 6, 9], len: 3 }, [[0, 2]])).toEqual([0, 6, 9])
  })

  it('넘치는 이동을 되돌리면 다시 보낸다', () => {
    expect(executionStartIndexes({ starts: [0, 6, 9], len: 3 }, [[1, 3]])).toBeNull()
    expect(executionStartIndexes({ starts: [0, 6, 9], len: 3 }, [[0, 2]])).toEqual([0, 6, 9])
  })

  it('중복·역순으로 들어와도 정리한다', () => {
    expect(executionStartIndexes({ starts: [5, 1, 5, 3], len: 1 }, [[1, 1]])).toEqual([1, 3, 5])
  })

  it('회차 길이의 정본은 SimWhen 이다 — 배치 run 이 비어도 고른 기간이 남는다', () => {
    expect(scheduleDuration({ starts: [1], len: 3 }, [])).toBe(3)
    expect(
      executionSchedule({
        startIndexes: executionStartIndexes({ starts: [1], len: 3 }, []),
        runDurationMonths: scheduleDuration({ starts: [1], len: 3 }, []),
        basisMonths: BASIS,
      }),
    ).toMatchObject({ executionMonths: ['2026-10'], runDurationMonths: 3, scheduleState: 'READY' })
  })

  it('SimWhen 회차를 모르면 배치가 그린 첫 회차에서 길이를 센다', () => {
    expect(scheduleDuration(null, [[2, 4]])).toBe(3)
    expect(scheduleDuration(undefined, [])).toBe(1)
  })

  it('옛 초안처럼 회차 개념이 없으면 배치가 말하는 그대로 둔다', () => {
    expect(executionStartIndexes(null, [[2, 4]])).toEqual([2])
    expect(executionStartIndexes(undefined, [[2, 4]])).toEqual([2])
  })

  /* 배치 위치는 사장님의 선택이 아니다. `SimWhen` 은 starts 가 비면 배치용 임시 구간
     `[2, 2]` 를 만들어 주는데, 그것을 확정 실행 월로 보내면 고르지 않은 달을 계약에 싣는다. */
  it('시작 월을 하나도 고르지 않았으면 배치의 임시 위치를 실행 월로 만들지 않는다', () => {
    expect(executionStartIndexes({ starts: [], len: 1 }, [[2, 2]])).toEqual([])
    expect(executionStartIndexes({ starts: [], len: 3 }, [[2, 4]])).toEqual([])
  })

  /* 배치가 아직 없어도(복원 초안·조립 경계) 고른 회차 자체가 1년에 들어가는지는 확인한다.
     `{ starts: [11], len: 3 }` 은 12월부터 3개월이라 넘친다 — 이동량만 0 일 뿐 검사는 같다. */
  it('배치가 없어도 기간을 넘는 회차는 막는다', () => {
    expect(executionStartIndexes({ starts: [11], len: 3 }, [])).toBeNull()
    expect(executionStartIndexes({ starts: [6, 11], len: 2 }, [])).toBeNull()
  })

  it('배치가 없고 회차가 딱 들어가면 막지 않는다 — 경계에서 과잉 차단하지 않는다', () => {
    expect(executionStartIndexes({ starts: [9], len: 3 }, [])).toEqual([9])
    expect(executionStartIndexes({ starts: [11], len: 1 }, [])).toEqual([11])
  })

  it('회차에 12칸 밖의 값이 섞이면 성한 것만 골라 보내지 않는다 (BR-047)', () => {
    expect(executionStartIndexes({ starts: [1, 12], len: 1 }, [[1, 1]])).toBeNull()
    expect(executionStartIndexes({ starts: [-1, 3], len: 1 }, [[3, 3]])).toBeNull()
    expect(executionStartIndexes({ starts: [1, 2.5], len: 1 }, [[1, 1]])).toBeNull()
  })

  it('배치가 비어 있으면 고른 회차를 그대로 쓴다', () => {
    expect(executionStartIndexes(authored, [])).toEqual([1, 3, 5])
  })
})

describe('동일 카드 회차 겹침과 별도 카드 동시 실행을 구분한다 (BR-047)', () => {
  it('3개월 회차를 연속 월에 시작하면 겹침을 알리고 요청 월을 보내지 않는다', () => {
    const result = schedule({ startIndexes: [1, 2], runDurationMonths: 3 })
    expect(result.scheduleState).toBe('OVERLAPPING_RUNS')
    expect(result.executionMonths).toEqual([])
  })
  it('끝난 다음 달에 시작하는 회차는 그대로 허용한다', () => {
    expect(schedule({ startIndexes: [1, 4], runDurationMonths: 3 }).scheduleState).toBe('READY')
  })
  it('서로 다른 카드가 같은 월에 실행되는 것은 허용한다', () => {
    const firstCard = schedule({ startIndexes: [1], runDurationMonths: 3 })
    const secondCard = schedule({ startIndexes: [1], runDurationMonths: 3 })
    expect([firstCard.scheduleState, secondCard.scheduleState]).toEqual(['READY', 'READY'])
    expect(firstCard.executionMonths).toEqual(secondCard.executionMonths)
  })
})
