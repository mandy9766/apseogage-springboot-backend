import { readAnalysis } from './analysis'
import type { ImprovementCandidate } from './analysis'
import type { ComparisonSnapshot } from './model'
import { formatManWon } from '../dashboard/format'
import './analysis.css'

type Retry = { onRetryAnalysis?: () => void }
function Notes({ items, empty }: { items: string[]; empty: string }) {
  return items.length ? (
    <ul className="rc-analysis-notes">
      {items.map((item, i) => (
        <li key={i}>{item}</li>
      ))}
    </ul>
  ) : (
    <p>{empty}</p>
  )
}

function Candidate({ item }: { item: ImprovementCandidate }) {
  return (
    <details className="rc-candidate">
      <summary>
        <span>
          <b>{item.change}</b>
          <small>
            {item.riskResolution === 'DAILY'
              ? '가장 빠듯할 때 남을 돈 · 기존 계획과 비교'
              : '가장 빠듯한 월말의 잔액 · 기존 계획과 비교'}
          </small>
        </span>
        <strong
          className={
            item.minimumBalanceDelta > 0
              ? 'df-positive'
              : item.minimumBalanceDelta < 0
                ? 'df-negative'
                : ''
          }
        >
          {item.minimumBalanceDelta === 0
            ? '남는 금액이 같아요'
            : `${formatManWon(Math.abs(item.minimumBalanceDelta))} ${item.minimumBalanceDelta > 0 ? '더' : '덜'} 남아요`}
        </strong>
        <span className="rc-expand-icon" aria-hidden="true" />
      </summary>
      <div className="rc-candidate-detail">
        <dl>
          <div>
            <dt>
              {item.riskResolution === 'DAILY'
                ? '이렇게 바꾸면 가장 적게 남을 돈'
                : '이렇게 바꾸면 월말에 가장 적게 남을 돈'}
            </dt>
            <dd>{formatManWon(item.minimumBalance)}</dd>
          </div>
        </dl>
        <h4>함께 고려할 점</h4>
        {item.tradeoffs === null ? (
          <p>불리한 영향에 대한 정보가 아직 없어요. 불리한 점이 없다는 뜻은 아니에요.</p>
        ) : (
          <Notes
            items={item.tradeoffs}
            empty="제공된 고려 사항이 없어요. 다른 영향이 없음을 보장하지는 않아요."
          />
        )}
        <h4>어떤 조건으로 계산했나요?</h4>
        <Notes items={item.evidence} empty="자세한 계산 근거는 아직 확인할 수 없어요." />
        <Notes
          items={item.limitations}
          empty="반영하지 못한 영향이 있는지는 아직 확인할 수 없어요."
        />
        <p>다른 방법이 더 나을 수도 있어요. 아직 기존 계획은 바뀌지 않았어요.</p>
        <button
          type="button"
          className="rc-action"
          disabled
          title="현재는 결과만 확인할 수 있고, 배치에 적용할 수는 없어요."
        >
          이 방법 적용하기
        </button>
      </div>
    </details>
  )
}

export function AnalysisPanels({ data, onRetryAnalysis }: { data: ComparisonSnapshot } & Retry) {
  const analysis = readAnalysis(data),
    cause = analysis.cause,
    improvements = analysis.improvements
  const messages = {
    unavailable: '개선안을 아직 받지 못했어요. 더 안전한 배치인지 확인할 수 없어요.',
    loading: '개선안을 준비하고 있어요.',
    error: '개선안을 불러오지 못했어요.',
    invalid: '개선안의 계산 기준을 확인할 수 없어요.',
    mismatch: '현재 결과와 분석 기준이 달라 개선안을 표시하지 않아요.',
  }
  const retry = [cause.status, improvements.status, analysis.explanation.status].some(
    (s) => s === 'error' || s === 'invalid',
  )
  return (
    <div className="rc-causes-grid">
      <section className="rc-cause-panel" aria-label="위험 원인">
        <span className="rc-eyebrow">
          가장 적게 남는 시점 · {data.plan.summary.minimumBalanceAt}
        </span>
        {cause.status === 'ready' ? (
          <>
            <h3>{cause.data.title}</h3>
            <p>{cause.data.description}</p>
            <dl>
              {cause.data.rows.map((row, i) => (
                <div key={i}>
                  <dt>{row.label}</dt>
                  <dd className={row.amount < 0 ? 'df-negative' : ''}>
                    {formatManWon(row.amount)}
                  </dd>
                </div>
              ))}
            </dl>
            <Notes items={cause.data.evidence} empty="원인을 뒷받침할 자세한 자료는 아직 없어요." />
            {analysis.explanation.status === 'ready' && <p>{analysis.explanation.data}</p>}
            {(analysis.explanation.status === 'error' ||
              analysis.explanation.status === 'invalid') && (
              <p>AI 설명을 불러오지 못했어요. 위 계산 결과와 근거는 계속 확인할 수 있어요.</p>
            )}
            {analysis.explanation.status === 'loading' && (
              <p role="status">AI 설명을 준비하고 있어요.</p>
            )}
          </>
        ) : (
          <>
            <h3>
              {cause.status === 'loading'
                ? '원인 분석을 준비하고 있어요.'
                : cause.status === 'unavailable'
                  ? '원인 분석을 아직 받지 못했어요.'
                  : '원인 분석을 표시할 수 없어요.'}
            </h3>
            <p>
              {cause.status === 'mismatch'
                ? '현재 결과와 분석 기준이 달라 원인을 표시하지 않아요.'
                : '원인을 설명할 자료가 아직 없어, 무엇 때문인지는 확인할 수 없어요.'}
            </p>
          </>
        )}
      </section>
      <section className="rc-improvement-panel" aria-label="개선 방법">
        <span className="rc-eyebrow">개선 방법</span>
        <h3>이렇게 바꿔보면</h3>
        <p>
          실행 시기나 규모를 바꾸면 돈이 얼마나 남을까요? 각 방법을 눌러 예상 금액과 주의할 점을
          확인하세요.
        </p>
        {data.isSample && improvements.status === 'ready' && (
          <p>화면 확인용 예시이며, 실제로 계산한 결과가 아니에요.</p>
        )}
        {improvements.status === 'ready' ? (
          improvements.data.length ? (
            improvements.data.map((item) => <Candidate key={JSON.stringify(item)} item={item} />)
          ) : (
            <p className="rc-pending">
              계산된 개선안이 없어요. 지금 계획이 가장 좋거나 안전하다는 뜻은 아니에요.
            </p>
          )
        ) : (
          <p className="rc-pending" role={improvements.status === 'loading' ? 'status' : undefined}>
            {messages[improvements.status]}
          </p>
        )}
        {improvements.status === 'unavailable' && (
          <button className="rc-action" type="button" disabled title="개선 결과가 아직 없어요.">
            개선안 확인하기 ›
          </button>
        )}
        {retry && (
          <button
            className="rc-action"
            type="button"
            onClick={onRetryAnalysis}
            disabled={!onRetryAnalysis}
            title={!onRetryAnalysis ? '현재는 분석을 다시 불러올 수 없어요.' : undefined}
          >
            분석 다시 불러오기
          </button>
        )}
      </section>
    </div>
  )
}

export function AnalysisEvidence({ data, onRetryAnalysis }: { data: ComparisonSnapshot } & Retry) {
  const section = readAnalysis(data).evidence
  if (section.status !== 'ready')
    return (
      <div className="rc-evidence-status">
        <p>
          {section.status === 'mismatch'
            ? '현재 결과와 분석 기준이 달라 상세 출처를 표시하지 않아요.'
            : section.status === 'loading'
              ? '상세 출처를 준비하고 있어요.'
              : section.status === 'unavailable'
                ? '상세 출처·계산 근거는 아직 제공되지 않았어요.'
                : '상세 출처를 불러오지 못했어요.'}
        </p>
        {(section.status === 'error' || section.status === 'invalid') && (
          <button
            className="rc-action"
            type="button"
            onClick={onRetryAnalysis}
            disabled={!onRetryAnalysis}
          >
            출처 다시 불러오기
          </button>
        )}
      </div>
    )
  const value = section.data
  return (
    <details className="rc-evidence">
      <summary>계산에 사용한 자료와 조건 보기</summary>
      <div>
        <dl>
          <div>
            <dt>계산한 시각</dt>
            <dd>{data.asOf}</dd>
          </div>
        </dl>
        {value.sources.length ? (
          value.sources.map((source, i) => (
            <section className="rc-source" key={i}>
              <h4>{source.label}</h4>
              <dl>
                <div>
                  <dt>어느 기간의 자료인가요?</dt>
                  <dd>{source.period ?? '아직 확인할 수 없어요'}</dd>
                </div>
                <div>
                  <dt>자료를 마지막으로 업데이트한 시각</dt>
                  <dd>{source.asOf ?? '아직 확인할 수 없어요'}</dd>
                </div>
                <div>
                  <dt>자료 상태</dt>
                  <dd>{source.quality ?? '아직 확인할 수 없어요'}</dd>
                </div>
              </dl>
            </section>
          ))
        ) : (
          <p>어떤 자료를 사용했는지 아직 확인할 수 없어요.</p>
        )}
        <h4>계산할 때 가정한 내용</h4>
        <Notes items={value.assumptions} empty="어떤 가정을 사용했는지 아직 확인할 수 없어요." />
        <h4>결과를 볼 때 유의할 점</h4>
        <Notes
          items={value.limitations}
          empty="반영하지 못한 영향이 있는지는 아직 확인할 수 없어요."
        />
      </div>
    </details>
  )
}
