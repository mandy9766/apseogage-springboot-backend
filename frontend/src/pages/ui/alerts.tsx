// @ts-nocheck -- mechanically preserved v7 screen behavior; typed at the app boundary.
/* eslint-disable */
import React from 'react'
import { useAlerts, AlertStatus, alertDate, severityLabel } from '@/features/alerts'
import { A, DS, prototypeWindow } from '@/shared/lib/prototype-runtime'
const LFASSET = A;
(function () {
  const { Panel, Button, Badge, TipBox, InsightItem, LineChart, StatCard, DataTable, GameCard, Tabs } = prototypeWindow.DS;
  const A = n => LFASSET(n);

  /* ── 15. 알림 센터 ────────────────────────────────────────── */
  /* 헤더 알림 버튼에 붙는 드롭다운 */
  const CAT_TONE = {
    '평소와 다름': '#D92D20',
    '앞으로 걱정': '#D92D20',
    '정산 이상': '#1B62D4',
    '계획 재평가': '#7A5AF8',
    '고정비 변경': 'var(--text-muted)',
    '확인 요청': 'var(--text-muted)'
  };

  prototypeWindow.AlertPanel = function AlertPanel({ onDetail, onClose }) {
    const [tab, setTab] = React.useState('안 읽음');
    const [page, setPage] = React.useState(0);
    const alerts = useAlerts({ ...(tab === '안 읽음' ? {read: false} : tab === '확인함' ? {read: true} : {}), page });
    const totalPages = alerts.list.data?.page.totalPages;
    React.useEffect(() => {
      if (alerts.list.isSuccess && totalPages != null && page > Math.max(0, totalPages - 1)) {
        setPage(Math.max(0, totalPages - 1));
      }
    }, [alerts.list.isSuccess, totalPages, page]);
    const isRead = n => n.read;
    const unread = alerts.list.isError ? 0 : alerts.list.data?.unreadCount ?? 0;
    const list = alerts.list.isError ? [] : (alerts.list.data?.content || []).map(n => ({...n, id:n.alertId, cat: severityLabel(n.severity), when: alertDate(n.createdAt)}));
    const onRead = id => alerts.markRead.mutate(id);
    const onReadAll = () => alerts.markAll.mutate();
    return (
      <span style={{
        position: 'absolute', top: 'calc(100% + 12px)', right: 0, zIndex: 50, width: 520, maxWidth: 'calc(100vw - 32px)',
        display: 'flex', flexDirection: 'column',
        background: 'var(--white)', border: '1px solid var(--line-strong)', boxShadow: 'var(--shadow-modal)',
        animation: 'lfCollapse .18s cubic-bezier(.2,.8,.2,1) both', textAlign: 'left'
      }}>
        <span style={{ display: 'flex', alignItems: 'center', gap: 12, padding: '18px 20px 16px', borderBottom: '1px solid var(--line)' }}>
          <span style={{ flex: 1, display: 'flex', alignItems: 'baseline', gap: 7 }}>
            <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.2 var(--font-ui)', color: 'var(--text-title)' }}>변화 알림</span>
            {unread ? <span style={{ font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-num)', color: 'var(--brand)' }}>{unread}</span> : null}
          </span>
          {['안 읽음', '확인함', '전체'].map(t => (
            <button type="button" key={t} onClick={() => { setTab(t); setPage(0); }} style={{
              all: 'unset', cursor: 'pointer', font: 'var(--fw-' + (tab === t ? 'bold' : 'regular') + ') var(--fs-xs)/1 var(--font-ui)',
              color: tab === t ? 'var(--text-title)' : 'var(--text-muted)'
            }}>{t}</button>
          ))}
        </span>

        <span style={{ display: 'flex', flexDirection: 'column', maxHeight: 480, overflow: 'auto' }}>
          <AlertStatus enabled={alerts.enabled} pending={alerts.list.isPending} error={alerts.list.isError} retry={() => alerts.list.refetch()} />
          {alerts.readError && <span role="alert">읽음 상태를 저장하지 못했어요. 다시 눌러 주세요.</span>}
          {list.length === 0 && alerts.list.isSuccess ? (
            <span style={{ padding: '38px 18px', textAlign: 'center', font: 'var(--fw-regular) var(--fs-sm)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
              {tab === '안 읽음' ? '확인하지 않은 알림이 없어요.' : '해당하는 알림이 없어요.'}
            </span>
          ) : list.map((n, k) => {
            const done = isRead(n);
            return (
              <span key={n.id} style={{
                display: 'flex', alignItems: 'flex-start', gap: 12, padding: '16px 20px',
                borderTop: k ? '1px solid var(--line-soft)' : 'none',
                background: done ? 'var(--white)' : 'var(--ivory-50)'
              }}>
                <span style={{
                  width: 6, height: 6, flex: '0 0 auto', marginTop: 7, borderRadius: 3,
                  background: done ? 'transparent' : 'var(--brand)'
                }} />
                <button type="button" onClick={() => { alerts.selectAlert(n.id); onDetail && onDetail(n.id); onClose && onClose(); }} style={{
                  all: 'unset', cursor: 'pointer', flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 3
                }}>
                  <span style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                    <span style={{
                      flex: '0 0 auto', padding: '2px 7px',
                      border: '1px solid ' + (done ? 'var(--line)' : CAT_TONE[n.cat] || 'var(--line-strong)'),
                      color: done ? 'var(--ink-300)' : CAT_TONE[n.cat] || 'var(--text-muted)',
                      font: 'var(--fw-bold) 10px/1.5 var(--font-ui)', whiteSpace: 'nowrap'
                    }}>{n.cat}</span>
                    <span style={{ flex: 1 }} />
                    <span style={{ font: 'var(--fw-regular) 10px/1 var(--font-ui)', color: 'var(--text-muted)', whiteSpace: 'nowrap' }}>{n.when}</span>
                  </span>
                  <span style={{
                    font: 'var(--fw-bold) var(--fs-sm)/1.4 var(--font-ui)',
                    color: done ? 'var(--text-muted)' : 'var(--text-title)'
                  }}>{n.title}</span>
                  <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>{n.body}</span>
                </button>
                <button type="button" onClick={() => onRead && onRead(n.id)} disabled={done || alerts.markRead.isPending}
                  title={done ? '확인함' : '읽음으로 표시'} style={{
                    all: 'unset', cursor: done ? 'default' : 'pointer', flex: '0 0 auto', marginTop: 1,
                    width: 22, height: 22, borderRadius: 11, boxSizing: 'border-box',
                    display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
                    background: done ? 'var(--decision-dot)' : 'transparent',
                    border: '1px solid ' + (done ? 'var(--decision-dot)' : 'var(--line-strong)'),
                    color: done ? 'var(--white)' : 'var(--ink-300)',
                    font: 'var(--fw-bold) 11px/1 var(--font-ui)',
                    transition: 'background .18s, border-color .18s, color .18s'
                  }}>✓</button>
              </span>
            );
          })}
        </span>

        {(alerts.list.data?.page.totalPages ?? 0) > 1 && <span style={{display:'flex', gap:16, padding:'8px 20px'}}><button type="button" disabled={page===0} onClick={()=>setPage(p=>p-1)}>이전</button><span>{page+1} / {alerts.list.data.page.totalPages}</span><button type="button" disabled={page+1>=alerts.list.data.page.totalPages} onClick={()=>setPage(p=>p+1)}>다음</button></span>}
        <span style={{ display: 'flex', alignItems: 'center', gap: 10, padding: '14px 20px', borderTop: '1px solid var(--line)' }}>
          <button type="button" onClick={onReadAll} disabled={!unread || alerts.markAll.isPending} style={{
            all: 'unset', cursor: unread ? 'pointer' : 'default', flex: 1,
            font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-ui)',
            color: unread ? 'var(--text-title)' : 'var(--ink-300)'
          }}>모두 읽음으로 표시</button>
          <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
            기본 알림 간격은 24시간이에요
          </span>
        </span>
      </span>
    );
  };

  prototypeWindow.AlertCenter = function AlertCenter({ onDetail }) {
    const d = prototypeWindow.LF_DATA;
    const [tab, setTab] = React.useState('전체');
    const list = tab === '전체' ? d.notifications : d.notifications.filter(n => n.sev === '중요');
    const sevTone = { '중요': 'danger', '보통': 'warn', '참고': 'neutral' };
    return (
      <>
        <Panel style={{ flex: 1, minWidth: 0 }} icon={<span style={{ fontSize: 17 }}>🔔</span>}
          title="변화 알림" subtitle="사업의 현금 흐름에 영향을 주는 변화만 모아서 보여드려요."
          actions={<>
            <Tabs tabs={['전체', '중요만']} value={tab} onChange={setTab} />
            <Button variant="secondary" size="sm">모두 읽음</Button>
          </>}>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            <div style={{
              display: 'flex', alignItems: 'center', gap: 12, padding: '13px 15px', borderRadius: 'var(--radius-md)',
              background: 'var(--cream-200)', border: '1px solid var(--warn-line)'
            }}>
              <></>
              <span style={{ font: 'var(--fw-bold) var(--fs-h3)/1.6 var(--font-ui)', color: 'var(--text-title)' }}>
                오늘 현금 흐름에 영향을 줄 중요한 변화가 3건 있어요.
                <br /><span style={{ font: 'var(--fw-regular) var(--fs-sm)/1.6 var(--font-ui)', color: 'var(--text-body)' }}>
                  같은 종류의 변화는 하루에 한 번만 알려드려요.
                </span>
              </span>
            </div>

            {['오늘', '이전'].map(group => (
              <div key={group} style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.2 var(--font-ui)', color: 'var(--text-muted)' }}>{group}</span>
                {list.filter(n => (group === '오늘' ? n.when.startsWith('오늘') : !n.when.startsWith('오늘'))).map(n => (
                  <div key={n.id} onClick={onDetail} style={{
                    cursor: 'pointer', display: 'flex', alignItems: 'flex-start', gap: 11, padding: '12px 13px',
                    borderRadius: 'var(--radius-md)', background: n.read ? 'var(--ivory-100)' : 'var(--white)',
                    border: '1px solid ' + (n.read ? 'var(--line-soft)' : 'var(--line)'),
                    boxShadow: n.read ? 'none' : 'var(--shadow-card)'
                  }}>
                    <span style={{
                      width: 24, height: 24, flex: '0 0 auto', borderRadius: 'var(--radius-pill)',
                      display: 'flex', alignItems: 'center', justifyContent: 'center',
                      background: `var(--${n.tone}-bg)`, color: `var(--${n.tone}-text)`,
                      font: 'var(--fw-bold) var(--fs-sm)/1 var(--font-ui)'
                    }}>{n.icon}</span>
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <div style={{ display: 'flex', alignItems: 'center', gap: 7 }}>
                        <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.4 var(--font-ui)', color: 'var(--text-title)' }}>{n.title}</span>
                        {!n.read ? <span style={{ width: 6, height: 6, borderRadius: 3, background: 'var(--purple-600)' }} /> : null}
                      </div>
                      <div style={{ marginTop: 3, font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>{n.body}</div>
                    </div>
                    <div style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
                      <Badge tone={sevTone[n.sev]} size="sm">{n.sev}</Badge>
                      <Badge tone="neutral" size="sm">{n.cat}</Badge>
                      <span style={{ width: 62, textAlign: 'right', font: 'var(--fw-regular) 10px/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>{n.when}</span>
                    </div>
                  </div>
                ))}
              </div>
            ))}
          </div>
        </Panel>

        <Panel icon={<span>⚙</span>} title="알림 기준" subtitle="언제 알릴지 직접 정할 수 있어요."
          style={{ width: 300, flex: '0 0 auto' }}>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
            {[['매출 급감', '-15% 이상', '중요'], ['재료비 비율', '+3%p 이상', '중요'], ['정산 지연', '+1일 이상', '보통'], ['고정비 변경', '+5% 이상', '참고'], ['저장 계획 남는 돈', '-30% 이상', '중요']].map(([k, v, sev]) => (
              <div key={k} style={{ display: 'flex', alignItems: 'center', gap: 8, paddingBottom: 8, borderBottom: '1px solid var(--line-soft)' }}>
                <span style={{ flex: 1, font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>
                  {k}<br /><span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>{v}</span>
                </span>
                <Badge tone={sev === '중요' ? 'danger' : sev === '보통' ? 'warn' : 'neutral'} size="sm">{sev}</Badge>
              </div>
            ))}
            <TipBox tone="info">중요한 변화는 바로, 보통은 하루에 한 번 모아서, 참고는 대시보드에만 알려드려요.</TipBox>
          </div>
        </Panel>
      </>
    );
  };

  /* ── 16. 이상변화 상세 ─────────────────────────────────────── */
  prototypeWindow.AnomalyDetail = function AnomalyDetail({ onRescue, onBack }) {
    const a = prototypeWindow.LF_DATA.anomalyDetail;
    return (
      <>
        <Panel style={{ flex: 1, minWidth: 0 }} icon={<span style={{ fontSize: 17 }}>📉</span>}
          title={a.title} subtitle="앞서가게가 계산한 숫자와, 그 숫자가 사장님께 어떤 의미인지 나눠서 보여드려요."
          actions={<Button variant="ghost" size="sm" icon="←" onClick={onBack}>알림으로</Button>}>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(4, 1fr)', gap: 12 }}>
              <StatCard icon={<span>📉</span>} label="변화율" value={a.metric} tone="down" badge={<Badge tone="danger">중요</Badge>} caption="4주 동일 요일 평균 대비" />
              <StatCard icon={<span>🪙</span>} label="이번 월요일" value="112만원" caption="2025.08.25 (월)" />
              <StatCard icon={<span>📊</span>} label="기준 평균" value="145만원" caption="최근 4주 정상 영업 월요일" />
              <StatCard icon={<span>🛡</span>} label="영향받은 계획" value="2건" badge={<Badge tone="warn" size="sm">재평가됨</Badge>} caption="저장한 미래 중" />
            </div>

            <div style={{ display: 'grid', gridTemplateColumns: '1.1fr 1fr', gap: 12, alignItems: 'start' }}>
              <Panel title="앞서가게가 계산한 값" subtitle="규칙과 통계로 판정한 결과예요. AI가 추측한 값이 아니에요."
                pad={false} style={{ boxShadow: 'none' }}>
                <DataTable
                  columns={[{ key: 'k', label: '항목' }, { key: 'v', label: '기준' }, { key: 'n', label: '값', align: 'right', strong: true }]}
                  rows={a.rows.map(([k, v, n]) => ({ k, v, n }))} />
              </Panel>
              <Panel title="AI 도우미의 설명" subtitle="이 변화가 무슨 뜻인지 정리했어요." style={{ boxShadow: 'none' }}>
                <div style={{ display: 'flex', flexDirection: 'column', gap: 9 }}>
                  <div style={{
                    padding: '12px 13px', borderRadius: 'var(--radius-md)', background: 'var(--purple-50)',
                    border: '1px solid var(--purple-100)', font: 'var(--fw-bold) var(--fs-sm)/1.7 var(--font-ui)', color: 'var(--purple-800)'
                  }}>
                    월요일 매출만 4주 평균보다 22.8% 낮고, 같은 기간 재료비 비중은 올랐어요.
                    비수기 진입으로 보이고, 이대로면 지금 목표로 삼은 계획이 2월에 위험해져요.
                  </div>
                  {a.together.map(t => <InsightItem key={t.text} tone={t.tone} icon={t.icon}>{t.text}</InsightItem>)}
                  <TipBox tone="info">AI에게는 계좌번호나 거래 원본이 아니라, 위 계산 결과만 전달했어요.</TipBox>
                </div>
              </Panel>
            </div>

            <Panel title="영향받은 저장 계획" subtitle="현실 변화를 반영해 다시 계산했어요." style={{ boxShadow: 'none' }}>
              <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                {a.affected.map(s => (
                  <div key={s.name} style={{ display: 'flex', alignItems: 'center', gap: 12, padding: '11px 12px', border: '1px solid var(--line)', borderRadius: 'var(--radius-md)' }}>
                    <span style={{ flex: 1, font: 'var(--fw-bold) var(--fs-h4)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>{s.name}</span>
                    <span style={{ font: 'var(--fw-regular) var(--fs-sm)/1 var(--font-num)', color: 'var(--text-muted)', textDecoration: 'line-through', whiteSpace: 'nowrap' }}>{s.before}</span>
                    <span style={{ color: 'var(--ink-300)' }}>›</span>
                    <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1 var(--font-num)', whiteSpace: 'nowrap', color: s.state === '안전' ? 'var(--money-in)' : 'var(--warn-text)' }}>{s.after}</span>
                    <Badge tone={s.state === '안전' ? 'success' : 'warn'} size="sm">{s.state}</Badge>
                    <Button size="sm" trailing="›" onClick={onRescue}>시나리오 편집기로</Button>
                  </div>
                ))}
              </div>
            </Panel>
          </div>
        </Panel>

        <div style={{ width: 300, flex: '0 0 auto', display: 'flex', flexDirection: 'column', gap: 12 }}>
          <Panel icon={<span>🧾</span>} title="왜 알려드렸나요" subtitle="같은 조건이면 언제든 같은 결과가 나와요.">
            <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
              {[['자동 확인', '매출 급감 확인'], ['기준 구간', '최근 4주 동일 요일'], ['최소 표본', '3회'], ['경고 / 위험', '-15% / -25%'], ['예외 처리', '휴무일·공휴일 제외'], ['기준 데이터', '내 가게 사본 · 오늘 14:03 · 14:03']].map(([k, v]) => (
                <div key={k} style={{ display: 'flex', justifyContent: 'space-between', gap: 8, paddingBottom: 7, borderBottom: '1px solid var(--line-soft)' }}>
                  <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>{k}</span>
                  <span style={{ font: 'var(--fw-bold) var(--fs-xs)/1.4 var(--font-num)', color: 'var(--text-title)', textAlign: 'right' }}>{v}</span>
                </div>
              ))}
            </div>
          </Panel>
          <Panel icon={<span>👉</span>} title="지금 할 수 있는 일">
            <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
              <Button variant="primary" trailing="›" full onClick={onRescue}>시나리오 편집기에서 조정하기</Button>
              <Button variant="secondary" trailing="›" full>월요일 매출 자세히 보기</Button>
              <Button variant="secondary" trailing="›" full>재료비 변화 함께 보기</Button>
              <TipBox label="TIP">같은 변화는 24시간 안에 다시 알리지 않아요.</TipBox>
            </div>
          </Panel>
        </div>
      </>
    );
  };
})();


