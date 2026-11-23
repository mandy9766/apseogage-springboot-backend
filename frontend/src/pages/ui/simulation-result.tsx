// @ts-nocheck -- mechanically preserved v7 screen behavior; typed at the app boundary.
/* eslint-disable */
import React from 'react'
import { PrototypeResultReport } from '@/features/result-comparison'
import { basisAmount, readRippleBasis, rippleAmount } from '@/features/card-effect'
import { wonToManWon } from '@/shared/lib/money'
import { A, DS, prototypeWindow } from '@/shared/lib/prototype-runtime'
const LFASSET = A;
(function () {
  const { Panel, Button, Badge, StatCard, InsightItem, LineChart, DataTable, GameCard, Tabs, IconButton } = prototypeWindow.DS;

  /* ── 시뮬레이션 결과 · 분석 리포트 ─────────────────────── */
  /* ── 시뮬레이션 결과 · 분석 리포트 ─────────────────────── */
  /* ── 시뮬레이션 결과 · 분석 리포트 ─────────────────────── */
  /* 카드 배치 화면과 같은 계산식을 씁니다 */
  prototypeWindow.SIM_MONTHS = ['9월', '10월', '11월', '12월', '1월', '2월', '3월', '4월', '5월', '6월', '7월', '8월'];
  /* 지난 1년 달마다 들어온 돈 (만원) — 진단 차트와 챗봇이 같이 씁니다 */
  prototypeWindow.SALES_M = [1180, 1240, 1390, 1520, 1090, 1010, 1150, 1240, 1310, 1420, 1380, 1530];
  /* 소상공인365에서 받아오는 우리 동네 값 — 챗봇 답이 모두 이 값을 씁니다 */
  prototypeWindow.MARKET = {
    cafes: 84, avgSales: 1140, myAvg: 1288, survive3: 62, close3: 38,
    open1y: 12, close1y: 9, deliveryAvg: 23, myDelivery: 20
  };
  const SIM_BASE = [1000, 1080, 1110, 1150, 1120, 1220, 1140, 1230, 930, 1010, 1090, 1160];
  const SIM_PAST = [820, 880, 930, 970, 890, 910, 950, 1000, 1030, 1060, 980, 1000];
  /* 결정 카드가 한 달에 움직이는 돈 (만원) — 배치·결과·저장 화면이 함께 씁니다 */
  prototypeWindow.SIM_MONEY = { '직원 채용': -280, '알바 채용': -120, '급여 인상 · 보너스': -60, '근무시간 변경': -40, '외주 활용': -30,
    '장비 구매': -500, '장비 렌탈': -35, '인테리어 공사': -800, '매장 확장 · 이전': -2000, '리모델링 · 유지보수': -300,
    '광고비 집행': -100, '배달앱 입점': 180, '신메뉴 출시': -80, '가격 인상': 76, '멤버십 · 쿠폰': -20,
    '대출 상환': -300, '추가 대출': 1000, '임대료 재계약': 20, '보험 · 세금 정리': 12,
    '원재료 거래처 변경': -45, '대량 선구매': -400, '재고 관리 개선': -50,
    '원재료비 상승': -70, '정산 지연': 0, '매출 급감': -230, '돌발 지출': -100 };
  /* 카드마다 따라오는 일 — 켜둔 항목만 계산에 들어갑니다.
     m: 만원/월, when: 'during'(하는 동안) | 'after'(끝난 다음 달부터) */
  /* 카드마다 따라오는 일 — 그 달 매출의 몇 %가 몇 달 동안 오가는지로 잡습니다.
     [이름, 방향(+1 수입 / -1 지출), 비율(%), 기간(달), 시작(start=하는 달부터 / after=끝난 다음 달부터), 기본 켜짐] */
  const RIP_TABLE = {
    '직원 채용': [['매출이 올라요', 1, 12, 12, 'start', 1], ['재료비가 같이 올라요', -1, 4, 12, 'start', 1],
      ['4대 보험료가 붙어요', -1, 2, 12, 'start', 1], ['일이 나뉘어 영업시간을 늘릴 수 있어요', 1, 3, 6, 'after', 0]],
    '알바 채용': [['피크타임 매출이 올라요', 1, 6, 12, 'start', 1], ['재료비가 같이 올라요', -1, 2, 12, 'start', 1],
      ['교육하는 동안 손이 가요', -1, 2, 2, 'start', 0]],
    '광고비 집행': [['새 손님이 늘어요', 1, 10, 6, 'start', 1], ['재료비가 같이 올라요', -1, 3, 6, 'start', 1],
      ['광고를 멈추면 손님이 줄어요', -1, 4, 6, 'after', 0], ['새 손님이 단골이 되면 더 늘어요', 1, 4, 6, 'after', 0]],
    '장비 구매': [['음료 만드는 속도가 빨라져요', 1, 9, 12, 'start', 1], ['전기료가 올라요', -1, 1, 12, 'start', 1],
      ['소모품비가 늘어요', -1, 2, 12, 'start', 1], ['줄이 줄어 손님이 더 앉아요', 1, 3, 12, 'after', 0]],
    '신메뉴 출시': [['메뉴가 다양해져 매출이 올라요', 1, 9, 9, 'start', 1], ['재료 종류가 늘어요', -1, 4, 9, 'start', 1],
      ['준비에 손이 더 가요', -1, 2, 3, 'start', 0]],
    '가격 인상': [['한 잔당 남는 돈이 늘어요', 1, 8, 12, 'start', 1], ['손님이 조금 줄어요', -1, 3, 12, 'start', 1],
      ['단골이 떠날 수도 있어요', -1, 4, 6, 'after', 0]],
    '배달앱 입점': [['배달 매출이 생겨요', 1, 22, 12, 'start', 1], ['수수료가 나가요', -1, 7, 12, 'start', 1],
      ['포장재비가 늘어요', -1, 2, 12, 'start', 1], ['리뷰 이벤트를 하면 더 늘어요', 1, 5, 3, 'after', 0]],
    '대출 상환': [['이자 부담이 줄어요', 1, 4, 12, 'after', 1], ['갚는 동안 여윳돈이 적어요', -1, 3, 12, 'start', 0]],
    '인테리어 공사': [['손님이 더 오래 머물러요', 1, 11, 12, 'after', 1], ['공사하는 동안 장사를 못 해요', -1, 14, 1, 'start', 1],
      ['청소·관리비가 늘어요', -1, 3, 12, 'after', 1]]
  };
  /* 프리셋이 없는 카드는 나비효과 후보를 만들지 않는다. 예전에는 SIM_EFFECT 에서
     비율을 지어냈는데(없으면 40), FR-SCN-014 가 "AI 자동 수치 입력을 제공하지 않는다" 고
     정했다. 사용자가 직접 입력할 때까지 비어 있는 것이 맞다. */
  prototypeWindow.cardRipples = function (n) {
    return RIP_TABLE[n] || [];
  };
  /* 나비효과 비율의 분모. 기본 예상에서 읽어 넣는다 — 화면이 직접 계산하지 않는다.
     주입 전에는 null 이고, 그때 금액 대신 미제공을 표시한다 (BR-034 · twin.md TWIN-05). */
  let RIPPLE_BASIS = null;
  prototypeWindow.setRippleBasis = function (baseline) {
    RIPPLE_BASIS = readRippleBasis(baseline);
    return RIPPLE_BASIS;
  };
  prototypeWindow.rippleBasisReady = function () { return RIPPLE_BASIS != null; };
  /* 실행 월 표기(YYYY-MM). 화면 라벨('9월')에는 연도가 없어 CARD-09 의 기간 가드가 대조할 수
     없다. 기본 예상이 없으면 빈 배열이고, 월을 지어내지 않는다. */
  prototypeWindow.rippleBasisMonths = function () {
    return RIPPLE_BASIS ? RIPPLE_BASIS.months.map(m => m.month) : [];
  };
  /* up 은 매출이 오르는 쪽, down 은 지출이 나가는 쪽이다. 분모가 서로 다르다. */
  const SIDE_BASIS = { up: 'BASELINE_REVENUE', down: 'BASELINE_OPERATING_EXPENSE' };

  /* 사용자가 만질 수 있는 값 — 켜짐 / 비율 / 기간 */
  /* 표의 항목들을 오르는 쪽(+)과 나가는 쪽(-) 두 묶음으로 모읍니다 */
  prototypeWindow.ripAgg = function (n) {
    const items = prototypeWindow.cardRipples(n);
    const side = sign => {
      const rows = items.filter(r => (sign > 0 ? r[1] > 0 : r[1] < 0));
      if (!rows.length) return { pct: 0, months: 12, when: 'start', labels: [], parts: [], merged: false, suggested: null };
      /* 6번째 열이 '기본 켜짐' 이다. 꺼진 행은 기본 계산에 들어가지 않으므로 값에도 합계
         제안에도 넣지 않는다 (FR-SCN-020) — 넣으면 확인을 받더라도 틀린 숫자를 확인시킨다.
         목록에는 남겨 그런 효과가 있다는 것을 알리고, 원하면 직접 넣게 한다. */
      const on = rows.filter(r => r[5]);
      /* 기본 적용이 둘 이상 겹치면 합쳐서 그대로 쓰지 않는다 (BR-042). 미입력으로 두고 근거를
         펼쳐 보여준 뒤 사장님이 단일 비율을 확정한다 (FR-SCN-014). 합계는 제안일 뿐이다.
         하나면 합칠 것이 없고, 하나도 없으면 기본 상태가 '효과 없음' 이라 0 이다 —
         null 로 두면 입력한 적 없는 효과 때문에 실행이 영구히 막힌다. */
      const merged = on.length > 1;
      const basis = on.length ? on : rows;
      return {
        pct: merged ? null : (on.length === 1 ? on[0][2] : 0),
        months: Math.max.apply(null, basis.map(r => r[3])),
        when: basis[0][4],
        labels: on.map(r => r[0]),
        parts: rows.map(r => [r[0], r[2], !!r[5]]),
        merged,
        suggested: on.length ? on.reduce((s2, r) => s2 + r[2], 0) : null
      };
    };
    return { up: side(1), down: side(-1) };
  };
  prototypeWindow.ripConfig = function (cards) {
    const out = {};
    cards.forEach(n => {
      const a = prototypeWindow.ripAgg(n);
      out[n] = {
        on: true,
        up: { pct: a.up.pct, months: a.up.months, when: a.up.when },
        down: { pct: a.down.pct, months: a.down.months, when: a.down.when }
      };
    });
    return out;
  };
  prototypeWindow.ripCfgOf = function (n, rip) {
    if (rip && rip[n] && rip[n].up) return rip[n];
    return prototypeWindow.ripConfig([n])[n];
  };
  /* 그 카드의 나비효과가 걸리는 달 구간 */
  prototypeWindow.ripRange = function (spans, plans, n, rip, side) {
    const c = prototypeWindow.ripCfgOf(n, rip)[side];
    if (!c || !c.pct) return null;
    if (c.from != null && c.to != null) return [Math.max(0, c.from), Math.min(11, Math.max(c.from, c.to))];
    if (!c.months) return null;
    const runs = prototypeWindow.simRuns(spans, plans, n);
    const first = runs[0], last = runs[runs.length - 1];
    const from = c.when === 'after' ? Math.min(11, last[1] + 1) : first[0];
    return [from, Math.min(11, from + c.months - 1)];
  };
  /* 달마다 얼마가 오가는지 */
  /* 달마다 얼마가 오가는지. 분모를 모르는 달이 하나라도 있으면 **null** 을 돌려준다 —
     0 으로 메우면 "영향이 없다" 는 다른 뜻이 되고, 샘플로 메우면 데모 숫자가 된다. */
  prototypeWindow.ripDeltas = function (spans, plans, n, rip) {
    const out = new Array(12).fill(0);
    const cfg = prototypeWindow.ripCfgOf(n, rip);
    if (!cfg.on) return out;
    let unresolved = false;
    /* 분모는 원 단위 정수로 오고 이 화면의 수식은 만원이다. 경계에서 한 번만 바꾼다. */
    const add = (m, pct, sign) => {
      const won = rippleAmount(basisAmount(RIPPLE_BASIS, m, SIDE_BASIS[sign > 0 ? 'up' : 'down']), pct);
      if (won == null) { unresolved = true; return; }
      out[m] += wonToManWon(won) * sign;
    };
    [['up', 1], ['down', -1]].forEach(([side, sign]) => {
      const c = cfg[side];
      /* 미입력(null)은 금액을 만들 수 없다. 확정된 0 과 달리 미해결로 둬야 화면이 0 만원 대신
         미제공을 보여준다 — 미입력과 0 은 다른 상태다 (FR-SCN-014). */
      if (c && c.pct == null) { unresolved = true; return; }
      if (!c || !c.pct) return;
      if (c.from != null && c.to != null) {
        /* 사장님이 직접 정한 구간 */
        for (let m = Math.max(0, c.from); m <= Math.min(11, c.to); m++) add(m, c.pct, sign);
        return;
      }
      prototypeWindow.simRuns(spans, plans, n).forEach(([a, b]) => {
        const from = c.when === 'after' ? b + 1 : a;
        for (let k = 0; k < c.months && from + k < 12; k++) add(from + k, c.pct, sign);
      });
    });
    return unresolved ? null : out;
  };
  prototypeWindow.ripSideSum = function (spans, plans, n, rip, side) {
    const cfg = prototypeWindow.ripCfgOf(n, rip);
    const one = Object.assign({}, cfg, { on: true });
    one.up = side === 'up' ? cfg.up : { pct: 0, months: 0, when: 'start', from: null, to: null };
    one.down = side === 'down' ? cfg.down : { pct: 0, months: 0, when: 'start', from: null, to: null };
    const d = prototypeWindow.ripDeltas(spans, plans, n, Object.assign({}, rip, { [n]: one }));
    return d ? d.reduce((s2, v) => s2 + v, 0) : null;
  };

  /* 카드가 끝난 다음 달부터 매달 남는 효과 (만원) */
  prototypeWindow.SIM_EFFECT = { '직원 채용': 60, '알바 채용': 24, '급여 인상 · 보너스': 18, '근무시간 변경': 22, '외주 활용': 12,
    '장비 구매': 84, '장비 렌탈': 20, '인테리어 공사': 96, '매장 확장 · 이전': 180, '리모델링 · 유지보수': 40,
    '광고비 집행': 80, '배달앱 입점': 176, '신메뉴 출시': 70, '가격 인상': 76, '멤버십 · 쿠폰': 32,
    '대출 상환': 45, '추가 대출': -45, '임대료 재계약': 20, '보험 · 세금 정리': 12,
    '원재료 거래처 변경': 36, '대량 선구매': 48, '재고 관리 개선': 30,
    '원재료비 상승': -70, '정산 지연': -12, '매출 급감': -120, '돌발 지출': 0 };
  const SIM_ICON = { '직원 채용': 'people', '알바 채용': 'people', '급여 인상 · 보너스': 'people',
    '장비 구매': 'store', '인테리어 공사': 'store', '장비 렌탈': 'store', '매장 확장 · 이전': 'store',
    '광고비 집행': 'megaphone', '배달앱 입점': 'megaphone', '신메뉴 출시': 'megaphone', '가격 인상': 'megaphone',
    '대출 상환': 'money', '추가 대출': 'money', '임대료 재계약': 'money' };
  const simCost = n => (prototypeWindow.SIM_MONEY[n] != null ? prototypeWindow.SIM_MONEY[n] : -150);
  const simLift = n => (prototypeWindow.SIM_EFFECT[n] != null ? prototypeWindow.SIM_EFFECT[n] : 40);

  /* 저장한 계획 목록도 리포트와 같은 식으로 계산합니다 */
  prototypeWindow.simPlanStats = function (cards) {
    if (!cards || !cards.length) return null;
    const out = SIM_BASE.slice();
    cards.forEach(([n, a, b, len, offs]) => {
      const L = len || (b - a + 1);
      const runs = (offs && offs.length ? offs : [0])
        .map(o => [a + o, Math.min(11, a + o + L - 1)]).filter(r => r[0] <= 11);
      runs.forEach(([ra, rb]) => { for (let m = ra; m <= rb; m++) out[m] += simCost(n); });
      const last = runs[runs.length - 1][1];
      for (let m = last + 1; m < 12; m++) out[m] += simLift(n);
    });
    const from = Math.min.apply(null, cards.map(c => c[1]));
    let lv = out[from], li = from;
    for (let k = from; k < 12; k++) if (out[k] < lv) { lv = out[k]; li = k; }
    return { low: lv, lowM: li, end: out[11] };
  };

  /* 카드 하나가 차지하는 모든 구간 — 회차 길이는 기간 정하기에서 정한 len을 씁니다 */
  prototypeWindow.simRunLen = function (spans, plans, n) {
    const p = plans && plans[n];
    if (p && p.len) return p.len;
    const sp = (spans && spans[n]) || [2, 3];
    return sp[1] - sp[0] + 1;
  };
  prototypeWindow.simRuns = function (spans, plans, n) {
    const sp = (spans && spans[n]) || [2, 3];
    const p = plans && plans[n];
    const len = prototypeWindow.simRunLen(spans, plans, n);
    /* 유형에 맞는 최적 배치 하나만 보여줍니다 — 기간은 그대로, 시작 월은 하나 */
    const offs = [0];
    return offs.map(o => [sp[0] + o, Math.min(11, sp[0] + o + len - 1)]).filter(r => r[0] <= 11);
  };

  prototypeWindow.SimReport = function SimReport({ onEdit, hideTopEdit, live, onEmpty }) {
    return <PrototypeResultReport onEdit={onEdit} hideTopEdit={hideTopEdit} live={live} onEmpty={onEmpty} />;
  };

  prototypeWindow.ResultScreen = function ResultScreen({ onDetail, onEdit, onSave }) {
    const d = prototypeWindow.LF_DATA;
    return (
      <Panel style={{ flex: 1, minWidth: 0 }}
        icon={<span style={{ fontSize: 17 }}>🏆</span>}
        title="시뮬레이션 결과" subtitle="선택한 계획과 기준안을 비교한 결과입니다.">
        <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(4, 1fr)', gap: 12 }}>
            <StatCard icon={<span>🪙</span>} label="기준안 가장 적은 잔액" value="-840,000원" tone="down"
              badge={<Badge tone="danger">위험</Badge>} caption="예상 부족한 돈" />
            <StatCard icon={<span>📋</span>} label="내 계획 가장 적은 잔액" value="+620,000원" tone="up"
              badge={<Badge tone="success">개선 ↑</Badge>} caption="기준안 대비 +1,460,000원 개선" />
            <StatCard icon={<span>📆</span>} label="부족한 돈 발생 시점" value="2월"
              badge={<Badge tone="success" size="sm">3개월 지연 ↑</Badge>} caption="지금 그대로: 11월 → 내 계획: 2월" />
            <StatCard icon={<span>🛡</span>} label="남는 돈" value="+620,000원" tone="up"
              badge={<Badge tone="success">안전</Badge>} caption="가장 적은 잔액이 0보다 큰 금액" />
          </div>
          <div style={{ display: 'grid', gridTemplateColumns: '300px 1fr', gap: 12, alignItems: 'start' }}>
            <Panel icon={<span>💡</span>} title="핵심 인사이트" style={{ boxShadow: 'none' }}>
              <div style={{ display: 'flex', flexDirection: 'column', gap: 7 }}>
                {d.insights.map((i, k) => <InsightItem key={k} tone={i.tone} icon={i.icon}>{i.text}</InsightItem>)}
              </div>
            </Panel>
            <Panel title="월별 현금 흐름 비교" style={{ boxShadow: 'none' }}
              actions={<Button variant="secondary" size="sm" icon="✏️" onClick={onEdit}>시나리오 수정</Button>}>
              <LineChart height={230} unit="원" labels={d.months}
                series={[{ name: '기준안', color: 'var(--blue-500)', values: d.baseline },
                         { name: '내 계획', color: 'var(--decision-dot)', values: d.plan }]} />
            </Panel>
          </div>
          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 12 }}>
            <Button variant="secondary" size="lg" trailing="›" full onClick={onDetail} icon="📊">세부 비교 보기</Button>
            <Button variant="primary" size="lg" full onClick={onSave} icon="✨">이 미래 살리기</Button>
          </div>
          <span style={{ textAlign: 'center', font: 'var(--fw-regular) var(--fs-sm)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
            이 미래 살리기를 누르면 이 계획이 대시보드에 반영돼요.
          </span>
        </div>
      </Panel>
    );
  };

  prototypeWindow.DetailScreen = function DetailScreen({ onBack, onEdit, onSave }) {
    const d = prototypeWindow.LF_DATA;
    return (
      <Panel style={{ flex: 1, minWidth: 0 }}
        title="결과 상세 비교"
        actions={<>
          <Button variant="ghost" size="sm" icon="←" onClick={onBack}>결과로 돌아가기</Button>
          <Button variant="primary" size="lg" icon="✨" onClick={onSave}>이 미래 살리기</Button>
        </>}>
        <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          <div style={{ display: 'grid', gridTemplateColumns: '1.55fr 1fr', gap: 12, alignItems: 'start' }}>
            <Panel title="월별 재무 비교" subtitle="지금 그대로(현재 계획을 유지했을 때)과 내 계획의 현금 잔액을 비교해보세요."
              style={{ boxShadow: 'none' }}
              >
              <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>(단위: 만원)</span>
              <LineChart height={210} unit="" labels={d.months}
                series={[{ name: '지금 그대로', color: 'var(--blue-500)', values: d.baselineM },
                         { name: '내 계획', color: 'var(--decision-dot)', values: d.planM }]} />
              <div style={{ display: 'grid', gridTemplateColumns: 'repeat(4, 1fr)', gap: 10, marginTop: 10 }}>
                <MiniStat label="연말 현금 잔액" note="(12월 기준)" a={['지금 그대로', '-1,120만원', 'down']} b={['내 계획', '+620만원', 'up']} c={['차이', '+1,740만원', 'up']} />
                <MiniStat label="연간 최저 현금 잔액" a={['지금 그대로', '-1,120만원', 'down']} b={['내 계획', '+50만원', 'up']} />
                <MiniStat label="부족한 돈 발생 월" a={['지금 그대로', '3월', 'down']} b={['내 계획', '없음', 'up']} />
                <MiniStat label="연간 총 개선 효과 ⓘ" a={['', '+1,740만원', 'up']} />
              </div>
            </Panel>
            <Panel title="차이가 큰 구간" subtitle="지금 그대로 대비 내 계획의 차이가 큰 상위 구간입니다." style={{ boxShadow: 'none' }}>
              <div style={{ display: 'flex', flexDirection: 'column', gap: 7 }}>
                {d.gaps.map(g => (
                  <div key={g.month} style={{ display: 'flex', alignItems: 'center', gap: 10, padding: '8px 10px', border: '1px solid var(--line-soft)', borderRadius: 'var(--radius-md)' }}>
                    <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1 var(--font-ui)', color: 'var(--text-body)', width: 34 }}>{g.month}</span>
                    <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1 var(--font-num)', color: 'var(--money-in)', width: 96 }}>{g.delta}</span>
                    {prototypeWindow.pxIcon(g.icon)}
                    <span style={{ flex: 1, minWidth: 0, font: 'var(--fw-regular) var(--fs-xs)/1.5 var(--font-ui)', color: 'var(--text-body)' }}>
                      {g.label}<br /><span style={{ color: 'var(--text-muted)' }}>{g.note}</span>
                    </span>
                  </div>
                ))}
                <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>ⓘ 차이는 (내 계획 − 지금 그대로) 값입니다.</span>
              </div>
            </Panel>
          </div>
          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1.2fr', gap: 12, alignItems: 'start' }}>
            <Panel title="가정값 한눈에 보기" subtitle="이번 시뮬레이션에서 사용된 주요 가정값입니다." pad={false}
              style={{ boxShadow: 'none' }} actions={<Button variant="secondary" size="sm" icon="✏️">가정값 수정</Button>}>
              <DataTable
                columns={[{ key: 'item', label: '항목' }, { key: 'value', label: '값', align: 'right', strong: true },
                          { key: 'src', label: '출처' }, { key: 'note', label: '비고' }]}
                rows={d.assumptions} />
            </Panel>
            <Panel title="주요 결정 타임라인" subtitle="이번 계획에서 적용된 주요 결정과 시점을 확인하세요." style={{ boxShadow: 'none' }}>
              <div style={{ position: 'relative', paddingTop: 18 }}>
                <div style={{ position: 'absolute', top: 8, left: 0, right: 0, height: 2, background: 'var(--line)' }} />
                <div style={{ display: 'flex', gap: 8, overflowX: 'auto', paddingBottom: 4 }}>
                  {Object.values(d.cards).map(c => (
                    <GameCard key={c.id} category={c.category} label={c.timelineLabel} amount={c.amount} icon={prototypeWindow.pxIcon(c.icon)} style={{ flex: '0 0 auto' }} />
                  ))}
                </div>
                <span style={{ display: 'block', marginTop: 10, font: 'var(--fw-regular) var(--fs-xs)/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>
                  💡 각 결정 카드를 클릭하면 해당 월의 상세 타임라인으로 이동할 수 있어요.
                </span>
              </div>
            </Panel>
          </div>
        </div>
      </Panel>
    );
  };

  function MiniStat({ label, note, a, b, c }) {
    const row = ([k, v, tone]) => v ? (
      <div key={k + v} style={{ display: 'flex', justifyContent: 'space-between', gap: 8 }}>
        <span style={{ font: 'var(--fw-regular) 10px/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>{k}</span>
        <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.2 var(--font-num)', color: tone === 'down' ? 'var(--money-out)' : 'var(--money-in)' }}>{v}</span>
      </div>
    ) : null;
    return (
      <div style={{ border: '1px solid var(--line)', borderRadius: 'var(--radius-md)', padding: '9px 10px', background: 'var(--white)' }}>
        <div style={{ font: 'var(--fw-bold) var(--fs-xs)/1.3 var(--font-ui)', color: 'var(--text-title)', marginBottom: 6 }}>
          {label} {note ? <span style={{ color: 'var(--text-muted)', fontWeight: 400 }}>{note}</span> : null}
        </div>
        {[a, b, c].filter(Boolean).map(row)}
      </div>
    );
  }

  /* 시나리오 편집 중 다른 메뉴로 나가려 할 때 */
  prototypeWindow.LeaveGuardModal = function LeaveGuardModal({ onDraft, onDiscard, onClose, name = 'B안' }) {
    const { Modal, Button } = prototypeWindow.DS;
    return (
      <Modal width={460} title="아직 저장하지 않았어요" onClose={onClose}
        footer={<>
          <Button variant="secondary" onClick={onDiscard}>무시하기</Button>
          <Button variant="primary" onClick={onDraft}>임시저장하기</Button>
        </>}>
        <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          <span style={{ font: 'var(--fw-regular) var(--fs-body)/1.75 var(--font-ui)', color: 'var(--text-body)', textWrap: 'pretty' }}>
            지금 나가면 편집 중인 카드 배치가 사라져요. 임시저장하면 1년 타임라인에 그대로 남겨두고 나중에 이어서 할 수 있어요.
          </span>
          <span style={{ display: 'flex', flexDirection: 'column', gap: 8, padding: '14px 16px', border: '1px solid var(--line)' }}>
            {[['임시저장할 이름', name], ['배치한 카드', '5장 · 잠근 카드 2장'], ['마지막 변경', '방금 전']].map(([k, v]) => (
              <span key={k} style={{ display: 'flex', alignItems: 'baseline', gap: 12 }}>
                <span style={{ flex: 1, font: 'var(--fw-regular) var(--fs-xs)/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>{k}</span>
                <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.4 var(--font-ui)', color: 'var(--text-title)' }}>{v}</span>
              </span>
            ))}
          </span>
        </div>
      </Modal>
    );
  };

  prototypeWindow.SaveModal = function SaveModal({ onClose }) {
    const { Modal, Tabs, Input, Select, Button, Badge } = prototypeWindow.DS;
    const d = prototypeWindow.LF_DATA;
    const [tab, setTab] = React.useState('불러오기');
    const [sel, setSel] = React.useState(0);
    return (
      <Modal title="시나리오 저장 / 불러오기" icon={<span>💾</span>} width={860} onClose={onClose}
        toolbar={<Tabs tabs={['저장', '불러오기']} value={tab} onChange={setTab} />}
        footer={<Button variant="secondary" onClick={onClose}>취소</Button>}>
        <div style={{ display: 'grid', gridTemplateColumns: '1.25fr 1fr', gap: 14 }}>
          <div>
            <div style={{ display: 'flex', gap: 8, marginBottom: 10 }}>
              <Input size="sm" icon="⌕" placeholder="시나리오 이름을 검색하세요" wrapStyle={{ flex: 1 }} />
              <Select size="sm" options={['최근 수정 순', '이름 순', '가장 적은 잔액 순']} />
            </div>
            <div style={{ display: 'flex', flexDirection: 'column', gap: 7 }}>
              {d.scenarios.map((s, i) => (
                <div key={s.name} onClick={() => setSel(i)} style={{
                  display: 'flex', alignItems: 'center', gap: 10, padding: '10px 11px', cursor: 'pointer',
                  borderRadius: 'var(--radius-md)', background: sel === i ? 'var(--blue-50)' : 'var(--white)',
                  border: '1px solid ' + (sel === i ? 'var(--blue-200)' : 'var(--line)')
                }}>
                  <span style={{ fontSize: 18 }}>{s.emoji}</span>
                  <div style={{ flex: 1, minWidth: 0 }}>
                    <div style={{ font: 'var(--fw-bold) var(--fs-h4)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>{s.name}</div>
                    <div style={{ font: 'var(--fw-regular) var(--fs-xs)/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>{s.date}</div>
                  </div>
                  <Badge tone="accent" size="sm">{s.type}</Badge>
                  <Badge tone={s.state === '안전' ? 'success' : 'warn'} size="sm">{s.state}</Badge>
                  <Button size="sm">불러오기</Button>
                  <Button size="sm" variant="secondary">이름 변경</Button>
                </div>
              ))}
            </div>
          </div>
          <div style={{ border: '1px solid var(--line)', borderRadius: 'var(--radius-md)', padding: 12 }}>
            <div style={{ font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-title)', marginBottom: 8 }}>선택한 시나리오 미리보기</div>
            <div style={{ display: 'flex', alignItems: 'center', gap: 8, marginBottom: 10 }}>
              <span style={{ fontSize: 18 }}>{d.scenarios[sel].emoji}</span>
              <div>
                <div style={{ font: 'var(--fw-bold) var(--fs-h4)/1.2 var(--font-ui)', color: 'var(--text-title)' }}>{d.scenarios[sel].name}</div>
                <div style={{ font: 'var(--fw-regular) 10px/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>마지막 수정일 {d.scenarios[sel].date}</div>
              </div>
            </div>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(6, 1fr)', gap: 2, marginBottom: 10 }}>
              {d.months.slice(0, 6).map(m => (
                <div key={m} style={{ font: 'var(--fw-bold) 9px/1 var(--font-ui)', color: 'var(--text-muted)', textAlign: 'center', padding: '4px 0', background: 'var(--ivory-100)', borderRadius: 4 }}>{m}</div>
              ))}
            </div>
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: 5, marginBottom: 12 }}>
              {['hire', 'machine', 'ads', 'revenue', 'settlement', 'loan'].map(id => {
                const c = d.cards[id];
                return <GameCard key={id} variant="chip" category={c.category} label={c.label} icon={prototypeWindow.pxIcon(c.icon, 12)} style={{ transform: 'scale(.9)', transformOrigin: 'left center' }} />;
              })}
            </div>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: 8, borderTop: '1px solid var(--line-soft)', paddingTop: 10 }}>
              {[['🗂 카드 수', '7개'], ['🔒 고정 카드 수', '3개'], ['🪙 예상 가장 적은 잔액', '10,160,000원']].map(([k, v]) => (
                <div key={k}>
                  <div style={{ font: 'var(--fw-regular) 10px/1.3 var(--font-ui)', color: 'var(--text-muted)' }}>{k}</div>
                  <div style={{ font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-num)', color: 'var(--text-title)' }}>{v}</div>
                </div>
              ))}
            </div>
            <div style={{ marginTop: 10, font: 'var(--fw-regular) var(--fs-xs)/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>💡 시나리오를 불러오면 현재 구성은 덮어써지게 됩니다.</div>
          </div>
        </div>
      </Modal>
    );
  };

})();

