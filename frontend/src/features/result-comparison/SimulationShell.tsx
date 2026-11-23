import type { ReactNode } from 'react'
import { Link } from 'react-router-dom'
import '../dashboard/dashboard.css'

/** Temporary result-page shell used until FE-002 is connected. */
export function SimulationShell({
  children,
  storeName,
  active,
  mainId,
}: {
  children: ReactNode
  storeName?: string
  active: 'dashboard' | 'result'
  mainId: string
}) {
  return (
    <div className="df-app">
      <a className="df-skip" href={`#${mainId}`}>
        본문 바로가기
      </a>
      <header className="df-header">
        <div className="df-account">
          <span>{storeName ?? '내 가게'}</span>
          <span className="df-account-divider" aria-hidden="true" />
          <Link to="/alerts">알림</Link>
          <Link to="/me">마이페이지</Link>
        </div>
        <div className="df-nav-row">
          <Link className="df-wordmark" to="/dashboard">
            <span>앞서</span>가게
          </Link>
          <nav aria-label="대시보드 주요 메뉴">
            <Link to="/diagnosis">내 가게 진단</Link>
            <Link to="/dashboard" aria-current={active === 'dashboard' ? 'page' : 'location'}>
              시뮬레이션 대시보드
            </Link>
            <Link to="/ai/chat">AI에게 물어보기</Link>
          </nav>
          <span className="df-nav-balance" aria-hidden="true" />
        </div>
      </header>
      <nav className="df-subnav" aria-label="시뮬레이션 메뉴">
        <Link to="/dashboard" aria-current={active === 'dashboard' ? 'page' : undefined}>
          시뮬레이션 돌려보기
        </Link>
        <Link to="/scenarios/result" aria-current={active === 'result' ? 'page' : undefined}>
          결과 분석
        </Link>
        <Link to="/scenarios/saved">시뮬레이션 히스토리</Link>
      </nav>
      <main id={mainId} className="df-main">
        {children}
      </main>
    </div>
  )
}
