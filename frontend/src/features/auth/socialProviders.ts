/**
 * 소셜 로그인 제공자 설정 (AUTH-04 · FE-001-2).
 *
 * **`client_id` 는 비밀이 아니다.** OAuth2 Authorization Code Flow 에서 브라우저 주소창에
 * 그대로 실려 나가도록 설계된 공개값이다. `client_secret` 은 여기 오지 않는다 — 인가 코드와
 * 토큰을 바꾸는 것은 Auth 서비스이고 프론트는 인가 코드만 넘긴다 (CLAUDE.md §9).
 *
 * **제공자를 코드로 특별 취급하지 않는다.** 필수 값이 하나라도 비면 그 버튼은 비활성이다.
 *
 * 토스는 OAuth 규격을 확보하지 못해 화면에서 내렸다 (S15P21A308-466). 규격이 생기면
 * 여기에 제공자를 다시 추가한다 — 백엔드 계약(`LOCAL|TOSS|KAKAO`)은 그대로 두었다.
 */

export type SocialProvider = 'KAKAO'

export interface SocialProviderConfig {
  /** 사용자를 보낼 제공자 인증 페이지 */
  authorizeUri: string
  clientId: string
  /** 제공자가 인가 코드를 돌려줄 주소. AUTH-04 요청 본문에도 같은 값을 보낸다 */
  redirectUri: string
}

const env = import.meta.env

/**
 * 콜백 주소 기본값 — 지금 열려 있는 오리진 그대로.
 *
 * 로컬(`http://localhost:5173`)과 배포(`https://j15a308.p.ssafy.io`)는 오리진만 다르고
 * 경로는 같다. 오리진을 빌드 시점 환경변수로 박으면 번들이 환경마다 달라지고,
 * `frontend/.env` 는 `.gitignore` 대상이라 배포 이미지에서는 이 값이 아예 비어
 * 카카오 버튼이 조용히 비활성이 된다 (S15P21A308-436).
 *
 * 그래서 런타임에 알아낸다. 제공자 콘솔에는 로컬·배포 주소를 **둘 다** 등록한다 —
 * 등록되지 않은 오리진은 제공자가 인가 단계에서 거부하므로 열린 리다이렉트가 되지 않는다.
 *
 * `VITE_*_REDIRECT_URI` 를 채우면 그 값이 이긴다 (별도 도메인·프리뷰 배포용).
 */
export const defaultRedirectUri = (globalThis.location?.origin ?? '') + '/oauth/callback'

export const SOCIAL_PROVIDERS: Record<SocialProvider, SocialProviderConfig> = {
  KAKAO: {
    // 카카오 공개 문서 기준값. `application.yml` 이 token-uri 를 같은 방식으로 다룬다.
    authorizeUri: env.VITE_KAKAO_AUTHORIZE_URI || 'https://kauth.kakao.com/oauth/authorize',
    clientId: env.VITE_KAKAO_CLIENT_ID || '',
    redirectUri: env.VITE_KAKAO_REDIRECT_URI || defaultRedirectUri,
  },
}

export const PROVIDER_LABELS: Record<SocialProvider, string> = {
  KAKAO: '카카오',
}

/** 이 제공자로 로그인을 시작할 수 있는가. 하나라도 비면 버튼은 비활성이다. */
export function socialEnabled(provider: SocialProvider): boolean {
  const c = SOCIAL_PROVIDERS[provider]
  return !!(c.authorizeUri && c.clientId && c.redirectUri)
}

/**
 * 지금 주소가 소셜 콜백 자리인가.
 *
 * 판정 기준을 상수로 따로 두지 않고 **설정된 `redirectUri` 의 경로**와 대조한다. 두 곳에
 * 적으면 언젠가 어긋나고, 어긋나면 제공자가 돌려보낸 인가 코드를 아무도 줍지 않는다.
 *
 * OAuth 리다이렉트 주소에는 `#fragment` 를 쓸 수 없어(제공자가 보내주지 않는다) 이 앱의
 * 해시 라우팅과 달리 **경로**로 판정한다.
 */
export function isSocialCallbackPath(pathname: string): boolean {
  return Object.values(SOCIAL_PROVIDERS).some((c) => {
    if (!c.redirectUri) return false
    try {
      return new URL(c.redirectUri).pathname === pathname
    } catch {
      return false // 설정이 URL 모양이 아니다. 그 제공자는 어차피 비활성이다
    }
  })
}
