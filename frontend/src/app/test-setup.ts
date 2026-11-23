import '@testing-library/jest-dom/vitest'
// @testing-library/dom 에서 직접 가져오지 않는다. 그것은 package.json 에 선언되지
// 않은 전이 의존성이라 호이스팅이 달라지면 해석되지 않는다. react 패키지가 같은
// configure 를 re-export 한다.
import { configure } from '@testing-library/react'

// waitFor·findBy* 의 기본 상한은 1000ms 다. CI 부하에서 비동기 복원이 그 안에
// 끝나지 않아, 로직이 맞는데도 "버튼이 아직 disabled" 로 실패한 적이 있다
// (S15P21A308-419 — reevaluation.test.tsx).
//
// vite.config.ts 의 testTimeout(15초)보다 작게 둔다. 그래야 개별 대기가 먼저
// 끊기면서 "무엇을 기다리다 실패했는지" 가 오류에 남는다 — 테스트 전체가
// 먼저 죽으면 어느 waitFor 였는지 알 수 없다.
configure({ asyncUtilTimeout: 5_000 })

class ResizeObserverMock {
  observe() {}
  unobserve() {}
  disconnect() {}
}

globalThis.ResizeObserver = ResizeObserverMock as unknown as typeof ResizeObserver
