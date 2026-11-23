/**
 * 결과 화면을 새로고침 없이 연다.
 *
 * <p>예전에는 `location.href = '/scenarios/result?resultId=…'` 로 페이지를 새로 불렀다. 그러면
 * 앱 셸이 다시 떠서 떠다니는 챗봇의 대화가 사라진다(2026-09-27 리허설). 결과 화면은 주소의
 * `resultId` 만 읽으므로, 주소를 바꾸고 해시 이동을 알리면 같은 화면이 뜬다. 경로는 그대로 둔다 —
 * 경로가 바뀌면 라우터가 앱 셸을 다시 만든다.
 */
export function openResult(resultId: string) {
  const url = new URL(window.location.href)
  url.searchParams.set('resultId', resultId)
  window.history.pushState(null, '', `${url.pathname}${url.search}#sim-result`)
  window.dispatchEvent(new HashChangeEvent('hashchange'))
}
