import { useEffect, useRef, useState } from 'react'
import {
  readSocialCallback,
  socialFailure,
  useSocialLogin,
  type SocialCallback,
} from './useSocialLogin'

/**
 * 소셜 로그인 콜백 (AUTH-04 · FE-001-2).
 *
 * 제공자가 인가 코드를 달고 돌려보내는 자리다. 화면이라기보다 **거쳐 가는 지점**이라
 * 처리 결과에 따라 곧바로 다음 화면으로 보낸다.
 *
 * **인가 코드는 일회용이다.** 두 번 교환하면 두 번째는 401 이고 사용자에게는 "방금 됐는데
 * 왜 실패?"로 보인다. 그래서 시작과 동시에 주소에서 지우고, 한 번만 교환한다.
 */
export interface SocialCallbackScreenProps {
  /** 로그인이 끝났다. `isNewUser` 로 첫 로그인인지 알려준다 — 화면 문구가 갈린다 */
  onAuthenticated: (isNewUser: boolean) => void
  /** 실패했거나 처리할 것이 없다. 로그인 화면으로 되돌린다 */
  onFailed: (message: string | null) => void
}

export function SocialCallbackScreen({ onAuthenticated, onFailed }: SocialCallbackScreenProps) {
  const login = useSocialLogin()
  const [callback] = useState<SocialCallback>(() => readSocialCallback(window.location.search))
  const started = useRef(false)

  useEffect(() => {
    if (started.current) return
    started.current = true

    // 새로고침·뒤로가기로 같은 코드가 다시 오지 않게 먼저 지운다. 콜백 경로도 함께 떠난다 —
    // 이 앱의 다른 화면은 전부 루트의 해시다.
    //
    // **해시를 남긴다.** 이 앱은 해시로 화면을 기억하므로 `/` 만 남기면 셸이 곧바로
    // "해시가 없다 → 인트로" 로 되돌려 처리 중인 이 화면을 덮어쓴다.
    window.history.replaceState(null, '', '/#oauth')

    if (callback.kind === 'code') {
      login.mutate(
        { provider: callback.provider, code: callback.code, redirectUri: callback.redirectUri },
        {
          onSuccess: (res) => onAuthenticated(res.isNewUser),
          onError: (error) => onFailed(socialFailure(error, callback.provider).message),
        },
      )
      return
    }
    // 취소는 오류가 아니다. 사유 없이 로그인 화면으로 되돌린다 (FR-AUTH-010).
    if (callback.kind === 'cancelled') onFailed(null)
    else if (callback.kind === 'rejected') onFailed(callback.message)
    // 직접 주소를 친 경우다. 조용히 로그인 화면으로 보낸다.
    else onFailed(null)
  }, [])

  return (
    <div role="status" style={{
      minHeight: '100vh', display: 'flex', alignItems: 'center', justifyContent: 'center',
      font: 'var(--fw-regular) var(--fs-sm)/1.6 var(--font-ui)', color: 'var(--text-muted)',
    }}>
      로그인하는 중이에요…
    </div>
  )
}
