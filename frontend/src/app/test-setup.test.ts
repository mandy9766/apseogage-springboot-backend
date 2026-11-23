import { getConfig } from '@testing-library/react'
import { describe, expect, it } from 'vitest'

/**
 * 테스트 타임아웃 설정이 실제로 적용되는지 확인한다.
 *
 * 이 파일이 있는 이유: S15P21A308-419 는 코드가 아니라 **설정**만 바꾼 작업이다.
 * 설정은 테스트가 없으면 다음 리팩터링에서 조용히 사라지고, 그러면 CI 불안정이
 * 아무 신호 없이 돌아온다. 실패했던 두 건(draftWorkspace·reevaluation)은 로직이
 * 맞는데도 상한에 걸려 떨어졌었다.
 */
describe('테스트 타임아웃 설정', () => {
  it('waitFor 상한이 기본 1000ms 가 아니라 상향돼 있다', () => {
    // CI 는 공유 러너에서 26개 파일을 동시에 돌린다. 기본값으로는
    // 비동기 복원이 끝나기 전에 waitFor 가 포기한다.
    expect(getConfig().asyncUtilTimeout).toBeGreaterThanOrEqual(5_000)
  })

  it('테스트 상한이 waitFor 상한보다 크다', ({ task }) => {
    // 설정 삭제나 CLI 덮어쓰기도 감지하도록 복사한 상수가 아닌 실제 적용값을 검사한다.
    expect(task.timeout).toBeGreaterThan(getConfig().asyncUtilTimeout)
  })
})
