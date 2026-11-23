import { useEffect, useState } from 'react'
import { readPersisted, restoreSession, useSession } from './session'

/**
 * 새로고침 뒤 세션 복원 (FR-AUTH-003).
 *
 * 복원이 끝나기 전에 보호 화면을 그리면 401 을 한 번 맞고 로그인 화면으로 튀었다가
 * 되돌아온다. 그래서 `restoring` 동안 앱 셸이 화면을 잡아 둔다.
 *
 * 되살릴 것이 없으면 — 저장분이 없거나, 이미 메모리에 세션이 있으면 — **첫 렌더부터
 * `restoring` 이 `false`** 다. 빈 화면을 한 프레임도 보이지 않고 서버도 부르지 않는다.
 * 기다리는 것은 "저장분은 있는데 메모리에는 없다", 즉 새로고침 직후뿐이다.
 * StrictMode 의 이중 mount 로 두 번 불려도 재발급은 하나만 돈다 (`refreshSession` single-flight).
 */
export function useSessionRestore(): { restoring: boolean } {
  const [restoring, setRestoring] = useState(
    () => useSession.getState().accessToken == null && readPersisted() != null,
  )

  useEffect(() => {
    let alive = true
    void restoreSession().finally(() => {
      if (alive) setRestoring(false)
    })
    return () => {
      alive = false
    }
  }, [])

  return { restoring }
}
