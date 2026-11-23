/** Presents the existing preview values; never calculates or fetches a result. */
export function PreviewBalanceTable({
  months,
  balances,
  targets,
  keepMode,
  sample = true,
}: {
  months: string[]
  balances: number[]
  targets: number[]
  keepMode: boolean
  sample?: boolean
}) {
  return (
    <details className="preview-balance-table">
      <summary>월별 금액 표 보기</summary>
      <div role="region" aria-label="월별 금액 표 스크롤" tabIndex={0}>
        <table>
          <caption>{sample ? '예시 ' : ''}월별 예상 월말 잔액 · 단위 만원</caption>
          <thead>
            <tr>
              <th scope="col">월</th>
              <th scope="col">예상 월말 잔액</th>
              {keepMode && <th scope="col">남겨둘 목표</th>}
              <th scope="col">상태</th>
            </tr>
          </thead>
          <tbody>
            {months.map((month, i) => (
              <tr key={month}>
                <th scope="row">{month}</th>
                <td>{balances[i]?.toLocaleString('ko-KR')}</td>
                {keepMode && <td>{targets[i]?.toLocaleString('ko-KR')}</td>}
                <td>
                  {balances[i]! < 0
                    ? '0원 미만'
                    : keepMode && balances[i]! < targets[i]!
                      ? '목표 미달'
                      : keepMode
                        ? '목표 이상'
                        : '0원 이상'}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </details>
  )
}
