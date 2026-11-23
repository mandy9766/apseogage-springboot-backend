// @ts-nocheck -- mechanically preserved v7 screen behavior; typed at the app boundary.
/* eslint-disable */
import React from 'react'
import { A, DS, prototypeWindow } from '@/shared/lib/prototype-runtime'
const LFASSET = A;
(function () {
  const { Panel, Button, GameCard, LockRow, OptionCard, Input, TipBox, Badge, ProgressSteps, StatCard, LineChart, InsightItem } = prototypeWindow.DS;
  const D = () => prototypeWindow.LF_DATA;
  const px = (n, s) => prototypeWindow.pxIcon(n, s);

  prototypeWindow.Step1 = function Step1({ onNext, onSave, onLocks, drafts = [] }) {
    const d = D();
    const LETTERS = ['A', 'B', 'C', 'D', 'E', 'F'];
    const [plans, setPlans] = React.useState([{ id: 'A', name: 'A안', months: { ...d.planPresets.A } }]);
    /* 임시저장한 초안은 타임라인 탭으로 되살아납니다 */
    React.useEffect(() => {
      if (!drafts.length) return;
      setPlans(p => {
        const add = drafts.filter(t => !p.some(pl => pl.id === t.id));
        if (!add.length) return p;
        return [...p, ...add.map(t => ({ id: t.id, name: t.name, draft: true, months: { ...(d.planPresets[t.id] || d.planPresets.D) } }))];
      });
    }, [drafts.length]);
    const [active, setActive] = React.useState(0);
    const [editing, setEditing] = React.useState(null);
    const [locks, setLocks] = React.useState({ hire: true, machine: true });
    const [preview, setPreview] = React.useState(null);
    const [busy, setBusy] = React.useState(false);
    const plan = plans[active];
    const cards = Object.values(d.cards).map(c => ({ ...c, month: plan.months[c.id] || c.month }));

    /* 카드 배치가 바뀌면 예측을 다시 계산 (드롭 후 디바운스) */
    const IMPACT = { hire: -300, machine: -220, ads: -80, loan: 260, revenue: -180, settlement: -60, shock: -100 };
    const forecast = React.useMemo(() => {
      let cash = 1000;
      return d.months.map((_, i) => {
        cash += 120;
        cards.forEach(c => { if (c.month === i) cash += IMPACT[c.id] || 0; });
        return Math.round(cash);
      });
    }, [JSON.stringify(plan.months)]);
    const prevRef = React.useRef(forecast);
    React.useEffect(() => {
      setBusy(true);
      const t = setTimeout(() => { setPreview(forecast); setBusy(false); }, 320);
      return () => clearTimeout(t);
    }, [forecast]);
    React.useEffect(() => () => { prevRef.current = forecast; }, [forecast]);
    const shown = preview || forecast;
    const low = Math.min(...shown);
    const gap = low < 0 ? low : 0;
    const end = shown[shown.length - 1];
    const worstMonth = d.months[shown.indexOf(low)];
    const prevEnd = prevRef.current[prevRef.current.length - 1];
    const diff = end - prevEnd;
    const negCount = shown.filter(v => v < 0).length;

    const addPlan = () => {
      if (plans.length >= 6) return;
      const letter = LETTERS[plans.length];
      const preset = d.planPresets[letter] || d.planPresets.D;
      setPlans(p => [...p, { id: letter, name: letter + '안', months: { ...preset } }]);
      setActive(plans.length);
    };
    const rename = (i, name) => setPlans(p => p.map((pl, k) => (k === i ? { ...pl, name } : pl)));
    const apply = preset => setPlans(p => p.map((pl, k) => {
      if (k !== active) return pl;
      const months = { ...pl.months };
      Object.keys(preset).forEach(id => { if (!locks[id]) months[id] = preset[id]; });
      return { ...pl, months };
    }));
    const toggle = id => setLocks(v => ({ ...v, [id]: !v[id] }));
    const lockCount = Object.keys(locks).filter(k => locks[k]).length;
    React.useEffect(() => { if (onLocks) onLocks(Object.keys(locks).filter(k => locks[k])); }, [JSON.stringify(locks)]);

    const tabs = (
      <div style={{ display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
        {plans.map((pl, i) => {
          const on = i === active;
          return editing === i ? (
            <input key={pl.id} autoFocus value={pl.name}
              onChange={e => rename(i, e.target.value)}
              onBlur={() => setEditing(null)}
              onKeyDown={e => { if (e.key === 'Enter') setEditing(null); }}
              style={{
                all: 'unset', width: 96, textAlign: 'center', padding: '9px 14px', borderRadius: 'var(--radius-md)',
                background: 'var(--white)', border: '2px solid var(--purple-600)',
                font: 'var(--fw-bold) var(--fs-sm)/1 var(--font-ui)', color: 'var(--text-title)'
              }} />
          ) : (
            <button type="button" key={pl.id} onClick={() => setActive(i)} onDoubleClick={() => setEditing(i)} style={{
              all: 'unset', cursor: 'pointer', minWidth: 96, textAlign: 'center', padding: '9px 14px',
              borderRadius: 'var(--radius-md)', background: on ? 'var(--purple-50)' : 'var(--white)',
              border: (on ? 2 : 1) + 'px solid ' + (on ? 'var(--purple-600)' : 'var(--line)'),
              font: 'var(--fw-bold) var(--fs-sm)/1 var(--font-ui)', color: on ? 'var(--purple-800)' : 'var(--text-body)'
            }}>
              {pl.name}
              {pl.draft ? <span style={{
                marginLeft: 6, padding: '2px 5px', border: '1px solid var(--line)',
                font: 'var(--fw-regular) 9px/1.4 var(--font-ui)', color: 'var(--text-muted)'
              }}>임시</span> : null}
            </button>
          );
        })}
        <Button variant="ghost" size="sm" icon="+" onClick={addPlan}>추가하기</Button>
        <span style={{ marginLeft: 'auto', font: 'var(--fw-regular) var(--fs-xs)/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>
          방안 이름은 더블 클릭해서 바꿀 수 있어요.
        </span>
      </div>
    );

    const chart = (
      <div style={{ border: '1px solid var(--line)', borderRadius: 'var(--radius-md)', background: 'var(--white)', padding: '12px 14px 6px' }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: 10, marginBottom: 4 }}>
          <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.2 var(--font-ui)', color: 'var(--text-title)' }}>예상 현금 흐름</span>
          <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>
            카드를 옮기면 바로 다시 계산해요 (가벼운 미리보기)
          </span>
          <span style={{ marginLeft: 'auto', display: 'flex', alignItems: 'center', gap: 8 }}>
            {busy ? <Badge tone="neutral" size="sm">계산 중…</Badge> : null}
            <Badge tone={gap ? 'danger' : 'success'} size="sm">{gap ? '부족한 돈 ' + gap + '만원' : '부족한 돈 없음'}</Badge>
            <Badge tone="neutral" size="sm">가장 적은 잔액 {low.toLocaleString()}만원</Badge>
          </span>
        </div>
        <LineChart height={150} unit="만원" labels={d.months} valueLabels={false}
          series={[{ name: '이전 배치', color: 'var(--line-dash)', values: prevRef.current },
                   { name: plan.name, color: gap ? 'var(--sudden-text)' : 'var(--decision-dot)', values: shown }]} />
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(4, 1fr)', gap: 8, marginTop: 8 }}>
          {[['연말 잔액', end.toLocaleString() + '만원', end < 0],
            ['가장 적은 잔액', low.toLocaleString() + '만원 (' + worstMonth + ')', low < 0],
            ['이전 배치 대비', diff === 0 ? '—' : (diff > 0 ? '+' : '') + diff.toLocaleString() + '만원', diff < 0],
            ['잔액이 마이너스인 달', negCount + '개월', negCount > 0]
          ].map(([k, v, bad]) => (
            <div key={k} style={{ border: '1px solid var(--line)', borderRadius: 'var(--radius-md)', padding: '9px 10px' }}>
              <div style={{ font: 'var(--fw-regular) var(--fs-xs)/1.3 var(--font-ui)', color: 'var(--text-muted)' }}>{k}</div>
              <div style={{ marginTop: 3, font: 'var(--fw-bold) var(--fs-h4)/1.2 var(--font-num)', color: bad ? 'var(--money-out)' : 'var(--money-in)' }}>{v}</div>
            </div>
          ))}
        </div>
        <div style={{ display: 'flex', gap: 8, marginTop: 8, paddingBottom: 6 }}>
          <InsightItem tone={negCount ? 'danger' : 'success'} icon={negCount ? '↓' : '✓'} style={{ flex: 1 }}>
            {negCount
              ? worstMonth + '에 잔액이 ' + low.toLocaleString() + '만원만 남아요. 큰 지출 카드를 뒤로 옮겨보세요.'
              : '1년 내내 잔액이 0원 아래로 내려가지 않아요. 이 배치는 버틸 수 있어요.'}
          </InsightItem>
          <InsightItem tone={diff === 0 ? 'info' : diff > 0 ? 'success' : 'warn'} icon={diff === 0 ? 'ⓘ' : diff > 0 ? '↑' : '!'} style={{ flex: 1 }}>
            {diff === 0
              ? '카드를 옮기면 직전 배치와의 차이를 여기에 보여드려요.'
              : diff > 0
                ? '직전 배치보다 연말 잔액이 ' + diff.toLocaleString() + '만원 늘었어요.'
                : '직전 배치보다 연말 잔액이 ' + Math.abs(diff).toLocaleString() + '만원 줄었어요.'}
          </InsightItem>
        </div>
      </div>
    );

    return (
      <>
        <Panel icon={<span>🗂</span>} title="카드 구성" subtitle="드래그하여 타임라인에 배치하고, 🔒로 시점을 고정하세요"
          style={{ width: 'var(--sidebar-w)', flex: '0 0 auto' }}>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
            <Input label="자연어로 카드 만들기 ⓘ" placeholder="예) 3월에 신규 매장 오픈"
              trailing={<Button size="sm" icon="✨">카드 생성</Button>} />
            <div>
              <SectionLabel tone="decision" count={d.decisionIds.length}>의사결정 카드</SectionLabel>
              <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                {d.decisionIds.map(id => {
                  const c = d.cards[id];
                  return <LockRow key={id} icon={px(c.icon)} label={c.label} amount={c.amount}
                    checked={!!locks[id]} locked={!!locks[id]} onToggle={() => toggle(id)} />;
                })}
              </div>
            </div>
            <div>
              <SectionLabel tone="shock" count={d.shockIds.length}>갑작스런 변화 카드</SectionLabel>
              <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                {d.shockIds.map(id => {
                  const c = d.cards[id];
                  return <LockRow key={id} icon={px(c.icon)} label={c.label} amount={c.amount}
                    checked={!!locks[id]} locked={!!locks[id]} onToggle={() => toggle(id)} />;
                })}
              </div>
            </div>
            <TipBox label="TIP">
              고정한 카드({lockCount}장)는 AI 재배치에서도 시점이 바뀌지 않아요.
            </TipBox>
            <div style={{ display: 'flex', gap: 8 }}>
              <Button variant="secondary" full icon="✨" onClick={() => apply(d.strategyPresets['균형형'])}>AI 재배치</Button>
              <Button variant="secondary" full onClick={addPlan}>방안 추가</Button>
            </div>
            <div style={{ display: 'flex', gap: 8 }}>
              <Button variant="ghost" icon="💾" onClick={onSave}>임시 저장</Button>
              <Button variant="primary" trailing="›" full onClick={onNext}>이 미래 선택하기</Button>
            </div>
            <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
              아래 그래프는 가벼운 미리보기예요. 이 미래 선택하기를 누르면 상세한 시뮬레이션 결과를 보여드려요.
            </span>
          </div>
        </Panel>
        <prototypeWindow.TimelineStage cards={cards} locks={locks} header={tabs} below={chart}
          footerNote={plan.name + ' 배치예요. 드래그 & 드롭으로 카드를 이동하고, 사이드바 🔒로 시점을 고정할 수 있어요.'} />
      </>
    );
  };

  function SectionLabel({ tone, count, children }) {
    const color = tone ? `var(--${tone}-text)` : 'var(--text-body)';
    return (
      <div style={{ display: 'flex', alignItems: 'center', gap: 6, marginBottom: 7 }}>
        <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.2 var(--font-ui)', color }}>{children}</span>
        {count != null && (
          <span style={{ font: 'var(--fw-bold) 10px/1 var(--font-num)', color: 'var(--text-muted)', background: 'var(--ivory-100)', border: '1px solid var(--line)', borderRadius: 'var(--radius-pill)', padding: '3px 6px' }}>{count}</span>
        )}
      </div>
    );
  }

  function SummaryRow({ icon, label, value, note }) {
    return (
      <div style={{ display: 'flex', flexDirection: 'column', gap: 3, paddingBottom: 10, borderBottom: '1px solid var(--line-soft)' }}>
        <span style={{ display: 'flex', alignItems: 'center', gap: 6, font: 'var(--fw-bold) var(--fs-xs)/1.2 var(--font-ui)', color: 'var(--text-muted)' }}>{icon} {label}</span>
        <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>{value}</span>
        {note ? <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.45 var(--font-ui)', color: 'var(--text-muted)' }}>{note}</span> : null}
      </div>
    );
  }
  prototypeWindow.SectionLabel = SectionLabel;

})();

