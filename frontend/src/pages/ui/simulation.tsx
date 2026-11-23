// @ts-nocheck -- mechanically preserved v7 screen behavior; typed at the app boundary.
/* eslint-disable */
import { parseManWonInput } from '@/shared/lib/money'
import React from 'react'
import { SimulationGuide } from '@/features/simulation-guide/SimulationGuide'
import { CustomCardForm } from '@/features/card-library/CustomCardForm'
import { customAmountDisplay } from '@/features/scenario-draft/customCardInput'
import { useSession } from '@/features/auth'
import { PrototypeDialog, PrototypeDialogTitle } from '@/shared/ui/PrototypeDialog'
import { A, DS, prototypeWindow } from '@/shared/lib/prototype-runtime'
import { createLayoutHistory, layoutHistory } from '@/features/scenario-draft/layoutHistory'
import { customCardId } from '@/features/scenario-draft/cardDraft'
import { RESERVE_PERCENT_MAX, RESERVE_PERCENT_MIN, profileLabel } from '@/features/scenario-draft/operatingPolicy'
import { reconcilePlacement, validPreviewLayout } from '@/features/scenario-draft/previewPlacement'
import { impactRequest, isRippleConfirmed, rippleBlockers, rippleFingerprint, useCardImpact } from '@/features/card-effect'
import { CARD_CATEGORIES, findCardPreset, isCashOutflow, listCardPresets, recurrenceOf, unitLabelOf } from '@/entities/scenario-card'
import { WON_PER_MAN, formatManWon, wonToManWon } from '@/shared/lib/money'
import {
  IDLE_AMOUNT_EDIT, IDLE_CLASSIFICATION, SOURCE_LABELS, beginAmountEdit, beginClassification, cancelAmountEdit,
  changeAmountText, commitAmountEdit, resolveClassification, unavailableClassifier, useRecommendation,
  usePublicCardCatalog, publicPresetDisplay, suggestionTone
} from '@/features/card-library'
import { RecommendationPlaceholder } from '@/features/card-effect/LiveCardEffects'
import { PlacementTrendChart } from '@/features/scenario-draft/PlacementTrendChart'
const LFASSET = A;
(function () {
  const { Panel, Button, Badge, TipBox, StatCard, GameCard, LineChart, InsightItem, Input, IconButton, Tabs } = prototypeWindow.DS;
  const A = n => LFASSET(n);

  /* ── 시뮬레이션 돌려보기: 인트로 · 카드 선택 · 유형 선택 ───────── */
  const SIM_STEPS = [['카드 고르기', 'pick'], ['기간 정하기', 'when'], ['유형 정하기', 'type'], ['카드 배치하기', 'place'], ['결과 보기', 'result']];

  const SimStepBar = prototypeWindow.SimStepBar = ({ at }) => (
    <div className="simulation-steps" aria-label="시뮬레이션 진행 단계" style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
      {SIM_STEPS.map(([label, key], k) => {
        const done = k < at, on = k === at;
        return (
          <React.Fragment key={key}>
            {k ? <span style={{ width: 26, height: 1, background: done || on ? 'var(--ink-900)' : 'var(--line)' }} /> : null}
            <span style={{ display: 'flex', alignItems: 'center', gap: 7 }}>
              <span style={{
                width: 20, height: 20, borderRadius: 10, boxSizing: 'border-box',
                display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
                background: done ? 'var(--ink-900)' : on ? 'var(--brand)' : 'transparent',
                border: '1px solid ' + (done || on ? 'transparent' : 'var(--line-strong)'),
                color: done || on ? 'var(--white)' : 'var(--text-muted)',
                font: 'var(--fw-bold) 10px/1 var(--font-num)'
              }}>{done ? '✓' : k + 1}</span>
              <span style={{
                font: 'var(--fw-' + (on ? 'bold' : 'regular') + ') var(--fs-sm)/1 var(--font-ui)',
                color: on ? 'var(--text-title)' : 'var(--text-muted)'
              }}>{label}</span>
            </span>
          </React.Fragment>
        );
      })}
    </div>
  );

  /* 1. 인트로 — 다섯 단계 사용 가이드 */
  prototypeWindow.SimIntro = function SimIntro({ onNext, onSkip }) {
    return <SimulationGuide onStart={onNext || onSkip} />;
  };

  /* 2. 카드 고르기 — 분류 레일 · 카드 목록 · 나비효과 패널 */
  /* 카드 목록은 entities/scenario-card 프리셋에서 파생한다 (FE-012).
     튜플 모양 [name, cost, eff, icon, categoryLabel, presetId, source] 은 화면이 그대로 쓰도록 유지한다.
     금액은 정수 원 절댓값이고 부호는 카드의 방향이 정한다 — 예시 금액을 확정값으로 채우지 않는다. */
  const costLabelOf = preset => {
    const { exampleValue, valueUnit } = preset.directInputSchema;
    const unit = unitLabelOf(preset);
    if (valueUnit !== 'KRW' || exampleValue == null) return unit + ' —';
    return unit + ' ' + (isCashOutflow(preset.directInputSchema) ? '-' : '+') + formatManWon(exampleValue);
  };
  const buildPickCats = industry => CARD_CATEGORIES.map(c => [
    c.label, c.icon,
    listCardPresets({ category: c.code, industry }).map(p => [p.title, costLabelOf(p), p.exampleEffectLabel, p.icon, undefined, p.presetId])
  ]);

  /* 이 줄의 숫자가 어디서 나온 값인지 */
  const SRC_OF = t => {
    if (/급여|시급|렌탈료|공사비|장비값|광고비|수수료|원금|보증금|비용을|관리 도구|개발과|할인 비용|외주|목돈|수리비를|렌탈/.test(t)) return ['내가 정하는 값', 'set'];
    if (/매출|주문|손님|객단가|재방문|신규|회전율|단가가 올라|이탈|좌석/.test(t)) return ['소상공인365 동네 평균', 'gov'];
    if (/재료비|원가|폐기|재고|유지보수|임대료|이자|상환|정산|잔액|입금|포장재|공과금|보험/.test(t)) return ['내 거래 내역', 'own'];
    return ['추정', 'guess'];
  };
  const SRC_TONE = { set: 'var(--text-muted)', gov: 'var(--brand)', own: 'var(--money-in)', guess: 'var(--ink-300)' };

  const LINE_PATHS = {
    people: 'M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2 M9 7a4 4 0 1 0 0 8 4 4 0 0 0 0-8 M22 21v-2a4 4 0 0 0-3-3.87 M16 3.13a4 4 0 0 1 0 7.75',
    store: 'M3 9.5 5 3h14l2 6.5 M3 9.5a3 3 0 0 0 6 0 3 3 0 0 0 6 0 3 3 0 0 0 6 0 M5 12v9h14v-9 M9 21v-6h6v6',
    megaphone: 'M3 11v3a1 1 0 0 0 1 1h2l4 4V6L6 10H4a1 1 0 0 0-1 1Z M15 8a5 5 0 0 1 0 8 M18.5 5a9 9 0 0 1 0 14',
    money: 'M2 6h20v12H2z M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6 M6 10v.01 M18 14v.01',
    box: 'M21 8 12 3 3 8v8l9 5 9-5V8Z M3 8l9 5 9-5 M12 13v8',
    bolt: 'M13 2 4 14h7l-1 8 9-12h-7l1-8Z',
    pencil: 'M17 3a2.8 2.8 0 0 1 4 4L7.5 20.5 2 22l1.5-5.5Z M15 5l4 4',
    lock: 'M5 11h14v10H5z M8 11V7a4 4 0 0 1 8 0v4',
    unlock: 'M5 11h14v10H5z M8 11V7a4 4 0 0 1 7.7-1.5',
    chart: 'M3 3v18h18 M7 15l4-5 3 3 4-6',
    butterfly: 'M12 6.6v10.8 M12 17.4c-3.2 3.6-6.1 1.6-6.1 1.6-2.5-1.6-2-5.2-.4-6.2-2.7-.8-3.4-4.9.5-6.3C9.6 5.3 12 8.2 12 8.2 M12 17.4c3.2 3.6 6.1 1.6 6.1 1.6 2.5-1.6 2-5.2.4-6.2 2.7-.8 3.4-4.9-.5-6.3C14.4 5.3 12 8.2 12 8.2 M12 6.6 9.8 3.8 M12 6.6 14.2 3.8'
  };
  prototypeWindow.lineIcon = (name, size = 18) => (
    <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor"
      strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" style={{ flex: '0 0 auto' }}>
      {(LINE_PATHS[name] || LINE_PATHS.box).split(' M').map((d, i) => (
        <path key={i} d={i ? 'M' + d : d} />
      ))}
    </svg>
  );

  prototypeWindow.SimPick = function SimPick(props) {
    const userId = useSession(s => s.user?.userId ?? null);
    // An expired live session must not silently become the anonymous prototype.
    const connectedOnce = React.useRef(false);
    if (userId) connectedOnce.current = true;
    return userId ? <ConnectedSimPick key={userId} {...props} userId={userId} />
      : connectedOnce.current ? <SimPickContent key="signed-out" {...props} publicCatalog={{ requiresLogin: true }} />
      : <SimPickContent key="preview" {...props} />;
  };
  function ConnectedSimPick({ userId, ...props }) {
    const catalog = usePublicCardCatalog(userId);
    return <SimPickContent {...props} publicCatalog={catalog} />;
  }
  function SimPickContent({ onNext, onBack, picked, amounts, draftState, onDraftChange, classifier = unavailableClassifier, publicCatalog, existingCards = [], recommendationContext = null, recommender, persistenceEnabled = false, saving = false, onCreateCustom }) {
    const connected = !!publicCatalog;
    const catalogPending = connected && publicCatalog.isPending;
    const publicPresets = publicCatalog?.isSuccess ? publicCatalog.data : [];
    const publicById = Object.fromEntries(publicPresets.map(p => [p.presetId, p]));
    const storedCards = persistenceEnabled ? existingCards.filter(card => card.status !== 'INACTIVE') : [];
    const storedById = Object.fromEntries(storedCards.map(card => [card.cardId, card]));
    const displayName = key => connected ? storedById[key]?.title || publicById[key]?.title || key : key;
    const PICK_CATS = React.useMemo(() => connected
      ? CARD_CATEGORIES.map(c => [c.label, c.icon, publicPresets.filter(p => p.category === c.code)
        .flatMap(p => {
          const stored = storedCards.filter(card => card.presetId === p.presetId);
          return (stored.length ? stored.map(card => card.cardId) : [p.presetId])
            .map(id => [id, publicPresetDisplay(p).unit + ' —', '', p.icon, undefined, p.presetId]);
        })])
      : buildPickCats((prototypeWindow.SHOP && prototypeWindow.SHOP.industry) || null), [connected, publicCatalog?.data, publicCatalog?.isSuccess, existingCards, persistenceEnabled]);
    const [sel, setSel] = React.useState(() => connected ? (persistenceEnabled ? picked ?? [] : []) : picked ?? ['직원 채용', '광고비 집행']);
    const [moneyValues, setMoneyValues] = React.useState(() => connected ? (persistenceEnabled ? amounts ?? {} : {}) : ({ ...(amounts || prototypeWindow.SIM_MONEY) }));
    /* 금액 편집과 사용자 정의 카드 분류는 features/card-library 의 순수 상태 기계를 쓴다 (FE-012) */
    const [amountEdit, setAmountEdit] = React.useState(IDLE_AMOUNT_EDIT);
    const classification = React.useRef(IDLE_CLASSIFICATION);
    const classifyRequest = React.useRef(0);
    const classifyAbort = React.useRef(null);
    React.useEffect(() => () => { if (classifyAbort.current) classifyAbort.current.abort(); }, []);
    const [cat, setCat] = React.useState('인력');
    const [q, setQ] = React.useState('');
    const [mine, setMine] = React.useState(() => connected ? [] : structuredClone(draftState?.mine || []));
    const [draft, setDraft] = React.useState({ name: '' });
    const [making, setMaking] = React.useState(null);
    const [chainEdit] = React.useState(() => connected ? {} : structuredClone(draftState?.chainEdit || {}));
    const [recommendationDrafts] = React.useState(() => connected ? {} : structuredClone(draftState?.recommendationDrafts || {}));
    const [confirmedDirectEffects, setConfirmedDirectEffects] = React.useState(() => connected ? {} : structuredClone(draftState?.confirmedDirectEffects || {}));
    React.useEffect(() => { if (!connected || persistenceEnabled) onDraftChange?.(sel, moneyValues, { mine, chainEdit, recommendationDrafts, confirmedDirectEffects }); }, [sel, moneyValues, mine, chainEdit, recommendationDrafts, confirmedDirectEffects, connected]);
    const MAX = Infinity;

    const MINE_CAT = ['직접 입력', 'pencil', connected ? storedCards.filter(card => !card.presetId).map(card => [card.cardId, (customAmountDisplay(card)?.unit || '') + ' —', '', 'pencil']) : mine];
    const meta = Object.fromEntries([...PICK_CATS, MINE_CAT].flatMap(([g, , items]) => items.map(it => [it[0], { g: it[4] || g, cost: it[1], eff: it[2], icon: it[3], preset: connected ? publicById[it[5]] : it[5] ? findCardPreset(it[5]) : null }])));
    /* 화면 계약·Jira 구현 범위의 "전체/6개 카테고리" — 전체 탭은 모든 프리셋을 한 목록으로 */
    const ALL_CATS = [['전체', 'chart', PICK_CATS.flatMap(c => c[2])], ...PICK_CATS, MINE_CAT];
    /* 검색 원본은 프리셋과 사용자 정의 카드에서 한 번만 만든다.
       전체 탭은 같은 프리셋을 한 벌 더 들고 있는 표시용 묶음이라, ALL_CATS 를 훑으면
       모든 카드가 두 번 걸린다 (아래 cardKeyOf 와 한 쌍이다). */
    const SEARCH_ITEMS = [...PICK_CATS, MINE_CAT].flatMap(([, , its]) => its);
    /* 렌더링 키는 카드 식별자다. 이름을 키로 쓰면 같은 이름이 두 번 들어올 때 React 가
       행을 정리하지 못해, 검색어를 좁힌 뒤에도 이전 행이 남는다. */
    const cardKeyOf = it => connected ? it[0] : it[5] || customCardId(it[0]);
    const toggle = n => setSel(v => (v.includes(n) ? v.filter(x => x !== n) : v.length >= MAX ? v : [...v, n]));
    /* 금액이 필요한 카드에 값이 없으면 다음 단계로 가지 않는다 — 가정값으로 대체하지 않는다 (FR-SCN-004) */
    const needsAmount = n => {
      const preset = (meta[n] || {}).preset;
      const schema = preset ? preset.directInputSchema : null;
      return (schema ? schema.required && ['KRW', 'RATE'].includes(schema.valueUnit) : true) && moneyValues[n] == null;
    };
    const missingAmount = sel.filter(needsAmount);
    const unsupportedPreset = id => { if(customAmountDisplay(storedById[id])) return false; const p = (meta[id] || {}).preset; return !p?.actionType || !publicPresetDisplay(p).editable; };
    const unsupportedSelection = persistenceEnabled && sel.some(unsupportedPreset);

    const searching = q.trim().length > 0;
    const items = searching
      ? SEARCH_ITEMS.filter(it => displayName(it[0]).includes(q))
      : (ALL_CATS.find(c => c[0] === cat) || ALL_CATS[0])[2];
    /* 사용자 정의 카드 — 분류(카테고리·일회/반복)는 CARD-10 제안 또는 로컬 규칙, 값은 사용자 입력.
       늦은 응답은 requestId 로 버린다 (CARD-10 §4). 예시 금액을 채우지 않는다. */
    const addMine = () => {
      const n = draft.name.trim();
      if (!n || meta[n] || making) return;
      setMaking(n);
      setDraft({ name: '' });
      const requestId = ++classifyRequest.current;
      classification.current = beginClassification(classification.current, n, requestId);
      const controller = new AbortController();
      classifyAbort.current = controller;
      classifier({ title: n, signal: controller.signal })
        .catch(err => { if (err && err.name === 'AbortError') throw err; return null; })
        .then(result => {
          const next = resolveClassification(classification.current, requestId, result);
          if (next === classification.current) return; // 늦은 응답 — 버린다
          classification.current = next;
          const sug = next.suggestion || {};
          const label = (CARD_CATEGORIES.find(c => c.code === sug.category) || {}).label || '직접 입력';
          const unit = sug.effectType && sug.effectType.startsWith('ONE_TIME') ? '한 번' : '매월';
          /* 7·8 번 칸은 초안 어댑터가 읽는다. effectType 을 단위 문자열로만 쓰고 버리면
             화면은 "한 번" 이라 해놓고 초안은 반복 비용이 된다 (FR-AI-013). */
          setMine(v => [...v, [n, unit + ' —', '효과 확인 중', 'pencil', label, null, next.source,
            sug.effectType || null, next.status]]);
          setSel(v => (v.includes(n) ? v : [...v, n]));
          setMaking(null);
        }, () => setMaking(null));
    };


    return (
      <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 20 }}>

        {/* 제목 + 고른 카드 */}
        <div className="simulation-heading" style={{ display: 'flex', alignItems: 'flex-end', gap: 20 }}>
          <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 6 }}>
            <SimStepBar at={0} />
            <span style={{ font: '700 24px/1.35 var(--font-ui)', color: 'var(--text-title)', letterSpacing: '-.01em', paddingTop: 10 }}>
              올해 해보려는 일을 골라주세요
            </span>
          </span>
          <span style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
            <Button variant="secondary" size="lg" icon="‹" onClick={onBack}>이전</Button>
            <Button variant="primary" size="lg" trailing="›" disabled={(connected && (!persistenceEnabled || !publicCatalog.isSuccess)) || saving || unsupportedSelection || !sel.length || missingAmount.length > 0} onClick={() => onNext && onNext(sel, moneyValues, publicPresets)}>
              {catalogPending ? '카드 목록 불러오는 중' : saving ? '저장하는 중' : unsupportedSelection ? '입력 기준 확인이 필요한 카드예요' : connected && !persistenceEnabled ? '계획 저장 연결 준비 중' : !sel.length ? '카드를 골라주세요' : missingAmount.length ? '금액을 입력해주세요 (' + missingAmount.length + '장)' : sel.length + '장으로 시작'}
            </Button>
          </span>
        </div>

        <div style={{
          display: 'flex', alignItems: 'flex-start', gap: 10,
          padding: '13px 16px', border: '1px solid var(--line)'
        }}>
          <span style={{ flex: '0 0 auto', alignSelf: 'center', font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>
            고른 카드 <span style={{ fontFamily: 'var(--font-num)', color: 'var(--text-title)' }}>{sel.length}</span>
          </span>
          <span style={{ width: 1, alignSelf: 'stretch', minHeight: 16, background: 'var(--line)' }} />
          <span style={{ flex: 1, minWidth: 0, display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
          {sel.length === 0 ? (
            <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>아직 고른 카드가 없어요.</span>
          ) : sel.map(n => (
            <span key={n} style={{
              display: 'inline-flex', alignItems: 'center', gap: 7, padding: '6px 8px 6px 7px',
              background: 'var(--ivory-100)', border: '1px solid var(--line)'
            }}>
              <span style={{ display: 'inline-flex', color: 'var(--text-muted)' }}>{prototypeWindow.lineIcon((meta[n] || {}).icon || 'box', 14)}</span>
              <span style={{
                font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-title)'
              }}>{displayName(n)}</span>
              <button type="button" onClick={() => toggle(n)} aria-label="빼기" style={{
                all: 'unset', cursor: 'pointer', color: 'var(--text-muted)', font: 'var(--fw-regular) 13px/1 var(--font-ui)'
              }}>×</button>
            </span>
          ))}
          </span>
          {sel.length ? (
            <button type="button" onClick={() => setSel([])} style={{
              all: 'unset', cursor: 'pointer', flex: '0 0 auto', alignSelf: 'center',
              display: 'inline-flex', alignItems: 'center', gap: 5,
              font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)'
            }}>
              <span style={{ font: 'var(--fw-regular) 13px/1 var(--font-ui)' }}>↺</span>
              모두 지우기
            </button>
          ) : null}
        </div>

        <div className="simulation-pick-columns" style={{ display: 'grid', gridTemplateColumns: '190px minmax(0, 1fr)', gap: 24, alignItems: 'start' }}>

          {/* 분류 레일 */}
          <div style={{ display: 'flex', flexDirection: 'column', gap: 12, position: 'sticky', top: 12 }}>
            <input value={q} onChange={e => setQ(e.target.value)} placeholder="카드 검색"
              style={{
                all: 'unset', boxSizing: 'border-box', width: '100%', padding: '10px 12px',
                border: '1px solid var(--line-strong)',
                font: 'var(--fw-regular) var(--fs-xs)/1.4 var(--font-ui)', color: 'var(--text-title)'
              }} />
            <div style={{ display: 'flex', flexDirection: 'column' }}>
            {ALL_CATS.map(([g, ic, its], k) => {
              const on = !searching && cat === g;
              const picked = its.filter(it => sel.includes(it[0])).length;
              return (
                <button type="button" key={g} onClick={() => { setQ(''); setCat(g); }} style={{
                  all: 'unset', cursor: 'pointer', display: 'flex', alignItems: 'center', gap: 9,
                  padding: '13px 12px', boxSizing: 'border-box',
                  borderTop: '1px solid ' + (k ? 'var(--line-soft)' : 'var(--line)'),
                  background: on ? 'var(--ink-900)' : 'transparent',
                  transition: 'background .16s'
                }}>
                  <span style={{ display: 'inline-flex', color: on ? 'var(--white)' : 'var(--text-muted)' }}>{prototypeWindow.lineIcon(ic, 17)}</span>
                  <span style={{
                    flex: 1, minWidth: 0, font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)',
                    color: on ? 'var(--white)' : 'var(--text-body)'
                  }}>{g}</span>
                  <span style={{
                    font: 'var(--fw-bold) 10px/1 var(--font-num)',
                    color: on ? 'var(--white)' : picked ? 'var(--brand)' : 'var(--ink-300)'
                  }}>{catalogPending ? '—' : picked ? picked + '/' + its.length : its.length}</span>
                </button>
              );
            })}
            <span style={{ borderTop: '1px solid var(--line)' }} />
            </div>
          </div>

          {/* 카드 목록 */}
          <div style={{ display: 'flex', flexDirection: 'column', gap: 12, minWidth: 0 }}>
            {connected && <div role={publicCatalog.isError ? 'alert' : 'status'} style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
              {publicCatalog.requiresLogin ? '로그인이 필요해요. 다시 로그인한 뒤 실제 카드 목록을 불러올 수 있어요.'
                : publicCatalog.isPending ? '카드 목록을 불러오고 있어요.' : publicCatalog.isError ? '카드 목록을 불러오지 못했어요.'
                : persistenceEnabled ? '입력한 내용은 다음 단계로 이동할 때 저장돼요. 효과와 금액 기준이 준비된 카드만 담을 수 있어요.' : '실제 카드 목록이에요. 선택과 금액은 이 화면에서만 보관해요. 계획 초안을 서버에 만들고 불러오는 기능이 아직 연결되지 않아 저장과 계산을 진행할 수 없어요.'}
              {publicCatalog.isError && <button type="button" onClick={() => publicCatalog.refetch()} disabled={publicCatalog.isFetching}>카드 목록 다시 불러오기</button>}
            </div>}
            {!connected && <div role="status" style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
              화면 확인용 예시예요. 로그인 후에는 실제 카드 목록을 불러와요.
            </div>}
            <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>
              {searching ? '‘' + q + '’ 검색 결과 ' + items.length + '개'
                : cat === '직접 입력' ? '내가 만든 카드 ' + items.length + '개'
                : cat + ' ' + items.length + '개'}
            </span>

            {(
              <div style={{ display: cat === '직접 입력' && !searching ? 'flex' : 'none', flexDirection: 'column', gap: 12, padding: 20, border: '1px solid var(--line-strong)' }}>
                <span style={{ display: 'flex', flexDirection: 'column', gap: 3 }}>
                  <span style={{ font: 'var(--fw-bold) var(--fs-body)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>카드 직접 만들기</span>
                  <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
                    {connected && !onCreateCustom ? '계획을 시작하면 직접 만든 카드를 저장할 수 있어요.' : '목록에 없는 일도 적어주세요. 금액과 효과는 직접 확인해 주세요.'}
                  </span>
                </span>
                {connected && onCreateCustom ? <CustomCardForm busy={saving} classifier={classifier} onCreate={onCreateCustom} onAdded={card => {
                  const effect = card.effects.find(effect => effect.effectRole === 'DIRECT' && effect.valueUnit === 'KRW');
                  setSel(values => values.includes(card.cardId) ? values : [...values,card.cardId]);
                  if(effect?.value != null) setMoneyValues(values => ({...values,[card.cardId]:(customAmountDisplay(card)?.outflow ? -1 : 1)*effect.value/10000}));
                }} /> : <span style={{ display: 'flex', gap: 8 }}>
                  <input value={draft.name} onChange={e => setDraft(d => ({ ...d, name: e.target.value }))}
                    onKeyDown={e => { if (e.key === 'Enter') addMine(); }}
                    disabled={connected || !!making}
                    placeholder="무엇을 하실 건가요? (예: 커피 트럭 운영)"
                    style={{
                      all: 'unset', boxSizing: 'border-box', flex: 1, padding: '11px 13px',
                      border: '1px solid var(--line-strong)',
                      font: 'var(--fw-regular) var(--fs-sm)/1.4 var(--font-ui)', color: 'var(--text-title)'
                    }} />
                  <Button variant="primary" size="lg" disabled={connected || !draft.name.trim() || !!making} onClick={addMine}>
                    카드 만들기
                  </Button>
                </span>}

                {making ? (
                  <span style={{
                    display: 'flex', alignItems: 'center', gap: 12, padding: '16px 4px',
                    animation: 'lfRise .3s cubic-bezier(.22,.8,.2,1) both'
                  }}>
                    <span style={{
                      width: 20, height: 20, flex: '0 0 auto', borderRadius: 10, boxSizing: 'border-box',
                      border: '2px solid var(--line)', borderTopColor: 'var(--ink-900)',
                      animation: 'lfSpin .8s linear infinite'
                    }} />
                    <span style={{ display: 'flex', flexDirection: 'column', gap: 3 }}>
                      <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.4 var(--font-ui)', color: 'var(--text-title)' }}>
                        AI를 활용해 나비효과를 분석중이에요
                      </span>
                      <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>
                        ‘{making}’ 카드를 만드는 중이에요. 잠시만 기다려주세요.
                      </span>
                    </span>
                  </span>
                ) : null}
              </div>
            )}

            <div style={{
              display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(min(340px, 100%), 1fr))',
              columnGap: 28, alignContent: 'start'
            }}>
              {items.length === 0 ? (
                <span style={{ gridColumn: '1 / -1', padding: '40px 0', textAlign: 'center', font: 'var(--fw-regular) var(--fs-sm)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
                  {connected && !publicCatalog.isSuccess ? '' : connected && publicPresets.length === 0 ? '등록된 카드가 없어요.' : cat === '직접 입력' ? (making ? '' : '위에서 카드를 만들면 여기에 쌓여요.') : '맞는 카드가 없어요.'}
                </span>
              ) : items.map((it, k) => {
                const [name, cost, eff, ic] = it;
                const on = sel.includes(name);
                const full = !on && sel.length >= MAX;
                return (
                  <React.Fragment key={cardKeyOf(it)}>
                  <div style={{
                    display: 'flex', alignItems: 'center', gap: 10, padding: '13px 4px',
                    borderTop: '1px solid ' + (k > 1 ? 'var(--line-soft)' : 'var(--line)'),
                    background: 'transparent',
                    boxShadow: 'none',
                    opacity: full ? 0.45 : 1, transition: 'background .16s'
                  }}>
                    <span style={{ flex: 1, minWidth: 0, display: 'flex', alignItems: 'center', gap: 12 }}>
                      <span style={{
                        width: 32, height: 32, flex: '0 0 auto', display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
                        background: 'var(--white)', border: '1px solid var(--line)', color: 'var(--text-body)'
                      }}>{prototypeWindow.lineIcon(ic, 17)}</span>
                      <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 3 }}>
                        <span style={{ display: 'flex', alignItems: 'center', gap: 7 }}>
                          <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>{displayName(name)}</span>
                          {it[4] ? <span style={{
                            padding: '2px 6px', background: 'var(--ivory-100)',
                            font: 'var(--fw-bold) 9px/1.4 var(--font-ui)', color: 'var(--text-muted)'
                          }}>{it[6] === 'AI' ? 'AI 분류' : '추정 분류'} · {it[4]}</span> : null}
                        </span>
                      </span>
                    </span>
                    <span style={{ flex: '0 0 auto', display: 'flex', alignItems: 'center', gap: 14 }}>
                      {(() => {
                        const money = moneyValues[name];
                        const m = meta[name] || {};
                        const schema = m.preset ? m.preset.directInputSchema : { valueUnit: 'KRW', min: 0, max: 1000000000000 };
                        const publicDisplay = connected ? (m.preset ? publicPresetDisplay(m.preset) : customAmountDisplay(storedById[name])) : null;
                        const editable = connected ? !!publicDisplay?.editable : schema.valueUnit === 'KRW';
                        const outflow = publicDisplay ? publicDisplay.outflow : m.preset ? isCashOutflow(schema) : true;
                        const unit = publicDisplay ? publicDisplay.unit : m.preset ? unitLabelOf(m.preset) : cost.split(' ')[0];
                        const commit = () => {
                          const { state, commit: result } = commitAmountEdit(amountEdit, schema);
                          setAmountEdit(state);
                          if (result.kind === 'SAVED') {
                            setMoneyValues(values => ({ ...values, [name]: (outflow ? -1 : 1) * wonToManWon(result.won) }));
                            // 예시 금액은 확정 효과가 아니다. 직접 편집을 확인한 뜻만 추천에 전달한다.
                            if (m.preset) setConfirmedDirectEffects(values => ({ ...values, [name]: {
                              effectType: schema.effectType, direction: schema.direction, rateBasis: null,
                            } }));
                          }
                          if (result.kind === 'CLEARED') {
                            setMoneyValues(values => ({ ...values, [name]: null }));
                            setConfirmedDirectEffects(values => ({ ...values, [name]: null }));
                          }
                        };
                        if (editable && schema.valueUnit === 'RATE') {
                          const saveRate = () => {
                            if (amountEdit.settled) return;
                            if (!amountEdit.text.trim()) { setMoneyValues(v => ({ ...v, [name]: null })); setAmountEdit(cancelAmountEdit()); return; }
                            const parsed = parseManWonInput(amountEdit.text);
                            const ratio = parsed.status === 'OK' ? parsed.won / 1000000 : NaN;
                            if (!Number.isFinite(ratio) || ratio < schema.min || schema.max != null && ratio > schema.max) {
                              setAmountEdit(v => ({ ...v, error: '0 이상의 비율을 소수 넷째 자리까지 입력해 주세요.' })); return;
                            }
                            setMoneyValues(v => ({ ...v, [name]: (outflow ? -1 : 1) * parsed.won / 10000 }));
                            setConfirmedDirectEffects(v => ({ ...v, [name]: { effectType: schema.effectType, direction: schema.direction, rateBasis: schema.rateBasis } }));
                            setAmountEdit(cancelAmountEdit());
                          };
                          return amountEdit.cardId === name ? <span style={{display: 'flex', flexDirection: 'column', maxWidth: 180}}>
                            <span><input autoFocus aria-label={displayName(name) + ' 비율 (%)'} value={amountEdit.text}
                              onChange={e => setAmountEdit(v => changeAmountText(v, e.target.value))} onBlur={saveRate}
                              onKeyDown={e => { if(e.key === 'Enter') saveRate(); if(e.key === 'Escape') setAmountEdit(cancelAmountEdit()); }}
                              style={{width: 72, padding: 6}} /> %</span>
                            {amountEdit.error && <span role="alert">{amountEdit.error}</span>}
                          </span> : <button type="button" title="비율 고치기"
                            onClick={() => setAmountEdit({cardId: name, text: money == null ? '' : String(Math.abs(money)), error: null, settled: false})}
                            style={{border: 0, background: 'transparent', padding: 8, cursor: 'pointer', fontWeight: 700}}>
                            {schema.rateBasis === 'BASELINE_REVENUE' ? '매출' : '운영비'} {money == null ? '—' : Math.abs(money)}% {schema.direction === 'INCREASE' ? '증가' : '감소'} ✎
                          </button>;
                        }
                        if (!editable) {
                          return (
                            <span style={{ minWidth: 108, textAlign: 'right', whiteSpace: 'nowrap',
                              font: 'var(--fw-bold) 15px/1 var(--font-num)', color: 'var(--ink-300)' }}>
                              {publicDisplay ? publicDisplay.placeholder : cost.split(' ').slice(1).join(' ')}
                            </span>
                          );
                        }
                        if (amountEdit.cardId === name) {
                          return (
                            <span style={{ minWidth: 108, display: 'inline-flex', alignItems: 'center', justifyContent: 'flex-end', gap: 4 }}>
                              <input autoFocus aria-label={displayName(name) + ' 금액 (만원)'} value={amountEdit.text}
                                onChange={e => setAmountEdit(s2 => changeAmountText(s2, e.target.value))}
                                onKeyDown={e => { if (e.key === 'Enter') commit(); if (e.key === 'Escape') setAmountEdit(cancelAmountEdit()); }}
                                onBlur={commit}
                                onClick={e => e.stopPropagation()}
                                style={{
                                  all: 'unset', boxSizing: 'border-box', width: 66, textAlign: 'right',
                                  padding: '5px 7px', background: 'var(--white)', border: '1.5px solid var(--ink-900)',
                                  borderRadius: 7, fontVariantNumeric: 'tabular-nums',
                                  font: 'var(--fw-bold) 14px/1 var(--font-num)', color: 'var(--text-title)'
                                }} />
                              <span style={{ font: 'var(--fw-regular) 11px/1 var(--font-ui)', color: 'var(--text-muted)' }}>만원</span>
                              {amountEdit.error && <span role="alert" style={{ maxWidth: 180, whiteSpace: 'normal', fontSize: 12 }}>{amountEdit.error}</span>}
                            </span>
                          );
                        }
                        return (
                          <button type="button" title="금액 고치기"
                            onClick={e => { e.stopPropagation(); setAmountEdit(beginAmountEdit(name, money == null ? null : Math.round(Math.abs(money) * WON_PER_MAN))); }}
                            style={{
                              all: 'unset', cursor: 'pointer', boxSizing: 'border-box', minWidth: 108,
                              display: 'inline-flex', alignItems: 'baseline', justifyContent: 'flex-end', gap: 5,
                              padding: '4px 6px', borderRadius: 8, whiteSpace: 'nowrap'
                            }}>
                            <span style={{ font: 'var(--fw-regular) 11px/1 var(--font-ui)', color: 'var(--text-muted)' }}>{unit}</span>
                            <span style={{
                              fontVariantNumeric: 'tabular-nums',
                              font: 'var(--fw-bold) 15px/1 var(--font-num)',
                              color: money == null ? 'var(--ink-300)' : money < 0 ? 'var(--brand-deep)' : 'var(--money-in)'
                            }}>{money == null
                              ? '—'
                              /* 입력은 만원 소수 넷째 자리까지 받는다 (parseManWonInput).
                                 toLocaleString() 기본 자릿수로 찍으면 1 원이 -0만원이 되어
                                 저장한 값과 화면이 어긋난다. 부호는 따로 붙인다 (FR-NORM-003). */
                              : (money > 0 ? '+' : money < 0 ? '-' : '')
                                + formatManWon(Math.round(Math.abs(money) * WON_PER_MAN))}</span>
                            <span style={{ display: 'inline-flex', alignSelf: 'center', color: 'var(--ink-300)' }}>{prototypeWindow.lineIcon('pencil', 12)}</span>
                          </button>
                        );
                      })()}
                      <button type="button" onClick={() => toggle(name)} disabled={full || (!on && persistenceEnabled && unsupportedPreset(name))} title={persistenceEnabled && unsupportedPreset(name) ? '효과와 금액 기준을 확인 중인 카드예요.' : undefined} style={{
                        all: 'unset', cursor: full ? 'default' : 'pointer',
                        padding: '7px 13px', border: '1px solid ' + (on ? 'var(--ink-900)' : 'var(--line-strong)'),
                        background: on ? 'var(--ink-900)' : 'transparent',
                        color: on ? 'var(--white)' : 'var(--text-body)',
                        font: 'var(--fw-bold) var(--fs-xs)/1.4 var(--font-ui)', whiteSpace: 'nowrap'
                      }}>{on ? '✓ 담음' : '담기'}</button>
                    </span>
                  </div>
                  </React.Fragment>
                );
              })}
              <span style={{ borderTop: '1px solid var(--line)' }} />
            </div>
          </div>

        </div>

      </div>
    );
  };

  /* 3. 유형 고르기 */
  /* 3. 기간 정하기 — 고른 카드를 언제 할지 */
  const WHEN_MONTHS = prototypeWindow.SIM_MONTHS;

  prototypeWindow.SimWhen = function SimWhen({ onNext, onBack, picked, spans, plans, autos, onDraftChange, liveMonths, cardLabels = {}, saving = false }) {
    const WHEN_MONTHS = liveMonths || prototypeWindow.SIM_MONTHS;
    const label = n => cardLabels[n] || n;
    const CARDS = picked && picked.length ? picked : liveMonths ? [] : ['직원 채용', '광고비 집행', '장비 구매'];
    /* 카드는 한 번 실행합니다. 시작 달을 여러 개 고르면 그중 하나를 고를 후보가 됩니다 (BR-047) */
    const [plan, setPlan] = React.useState(() =>
      Object.fromEntries(CARDS.map((n, k) => {
        if (plans?.[n]) return [n, structuredClone(plans[n])];
        const sp = spans && spans[n];
        return [n, sp ? { starts: [sp[0]], len: Math.max(1, sp[1] - sp[0] + 1) } : { starts: liveMonths ? [] : [2 + (k % 6)], len: 1 }];
      })));
    const [auto, setAuto] = React.useState(() => Object.fromEntries(CARDS.filter(n => autos && Object.hasOwn(autos, n)).map(n => [n, autos[n]])));
    const endOf = (m, len) => Math.min(11, m + len - 1);
    const toggleStart = (n, m) => setPlan(s2 => {
      const p = s2[n];
      const has = p.starts.includes(m);
      const starts = has ? p.starts.filter(x => x !== m) : p.starts.concat(m).sort((x, y) => x - y);
      return { ...s2, [n]: { starts, len: p.len } };
    });
    const bumpLen = (n, d) => setPlan(s2 => {
      const p = s2[n];
      return { ...s2, [n]: { ...p, len: Math.max(1, Math.min(12, p.len + d)) } };
    });
    const toggleAuto = n => setAuto(a => ({ ...a, [n]: !a[n] }));
    const fixed = CARDS.filter(n => !auto[n] && plan[n].starts.length);
    const span = Object.fromEntries(CARDS.map(n => {
      const p = plan[n];
      if (!p.starts.length) return [n, [2, 2]];
      return [n, [p.starts[0], endOf(p.starts[0], p.len)]];
    }));
    React.useEffect(() => { onDraftChange?.(span, auto, plan); }, [plan, auto]);

    /* 시작 달 — 여러 달을 고르면 그중 하나로 해드립니다. 맡기면 12개월 전부가 후보입니다 */
    const renderStartRail = ({ n, disabled }) => {
      const p = plan[n];
      const allMonths = !!liveMonths && !!auto[n];
      const covered = mk => p.starts.some(st => mk >= st && mk <= endOf(st, p.len));
      const pastYear = !allMonths && p.starts.some(st => st + p.len > 12);
      return (
        <span style={{ display: 'flex', flexDirection: 'column', gap: 4, opacity: disabled ? 0.35 : 1 }}>
          <span style={{ display: 'grid', gridTemplateColumns: 'repeat(12, 1fr)', gap: 2 }}>
            {WHEN_MONTHS.map((m, mk) => {
              const si = allMonths ? mk : p.starts.indexOf(mk);
              const isStart = si > -1;
              const inRange = covered(mk);
              const SHADES = ['#171514', '#4A4441', '#7C746F', '#ADA49D'];
              return (
                <button type="button" key={m} title={m} disabled={disabled || allMonths} onClick={() => toggleStart(n, mk)} aria-label={m + (allMonths ? ' 후보' : ' 시작')} aria-pressed={isStart} style={{
                  all: 'unset', cursor: disabled || allMonths ? 'default' : 'pointer', boxSizing: 'border-box',
                  minWidth: 0, height: 32, display: 'flex', alignItems: 'center', justifyContent: 'center',
                  background: isStart ? SHADES[si % SHADES.length] : inRange ? 'var(--ink-200, #E4E0D8)' : 'var(--ivory-100)',
                  color: isStart ? (si % 4 === 3 ? 'var(--ink-900)' : 'var(--white)') : 'var(--text-muted)',
                  font: 'var(--fw-' + (inRange ? 'bold' : 'regular') + ') 10px/1 var(--font-num)',
                  transition: 'background .16s, color .16s'
                }}>{/^\d{4}-\d{2}$/.test(m) ? Number(m.slice(5)) : m.replace('월', '')}</button>
              );
            })}
          </span>
          {pastYear && (
            <span style={{ font: 'var(--fw-regular) 10px/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>
              1년 뒤 부분은 계산에 넣지 않아요
            </span>
          )}
        </span>
      );
    };

    /* 몇 달 할지 — 빼기·더하기로 정합니다 */
    const renderLenStepper = ({ n, disabled }) => {
      const p = plan[n], lim = 12;
      const btn = (label, d, off) => (
        <button type="button" disabled={disabled || off} onClick={() => bumpLen(n, d)}
          aria-label={n + (d < 0 ? ' 기간 줄이기' : ' 기간 늘리기')} style={{
            all: 'unset', cursor: disabled || off ? 'default' : 'pointer', boxSizing: 'border-box',
            width: 32, height: 32, display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
            border: '1px solid ' + (off ? 'var(--line)' : 'var(--line-strong)'),
            color: off ? 'var(--ink-300)' : 'var(--text-title)',
            font: 'var(--fw-bold) 15px/1 var(--font-ui)'
          }}>{label}</button>
      );
      return (
        <span style={{ display: 'inline-flex', alignItems: 'center', gap: 8, opacity: disabled ? 0.35 : 1 }}>
          {btn('−', -1, p.len <= 1)}
          <span style={{
            minWidth: 56, textAlign: 'center', whiteSpace: 'nowrap',
            font: 'var(--fw-bold) 15px/1 var(--font-num)', color: 'var(--text-title)'
          }}>{p.len}달</span>
          {btn('+', 1, p.len >= lim)}
        </span>
      );
    };

    return (
      <div style={{ flex: 1, minWidth: 0, minHeight: 0, display: 'flex', flexDirection: 'column', gap: 20 }}>
        <div className="simulation-heading" style={{ flex: '0 0 auto', display: 'flex', alignItems: 'flex-end', gap: 16 }}>
          <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 6 }}>
            <SimStepBar at={1} />
            <span style={{ font: '700 24px/1.35 var(--font-ui)', color: 'var(--text-title)', letterSpacing: '-.01em', paddingTop: 10 }}>
              언제부터 몇 달 하실 건지 정해주세요
            </span>
            <span style={{ font: 'var(--fw-regular) var(--fs-sm)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
먼저 몇 달 할지 정하고, 시작 달을 고르세요. 여러 달을 고르면 그중 가장 좋은 달로 해드려요.
            </span>
          </span>
          <span style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
            <Button variant="secondary" size="lg" icon="‹" onClick={onBack}>이전</Button>
            <Button variant="primary" size="lg" trailing="›" disabled={saving || (liveMonths && CARDS.some(n => !auto[n] && !plan[n].starts.length))} onClick={() => onNext && onNext(span, auto, plan)}>카드 배치하러 가기</Button>
          </span>
        </div>

        {/* 위 달력 — 정한 기간이 한눈에 */}
        <div style={{
          flex: '0 0 auto', display: 'flex', flexDirection: 'column', gap: 10,
          padding: '18px 20px 16px', background: 'var(--bg-app)',
          borderBottom: '1px solid var(--line-strong)'
        }}>
          <span style={{ display: 'flex', alignItems: 'baseline', gap: 10 }}>
            <span style={{ flex: 1, font: 'var(--fw-bold) var(--fs-sm)/1 var(--font-ui)', color: 'var(--text-title)' }}>앞으로 1년</span>
            <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>
              기간을 정한 카드 {fixed.length}장 · 맡긴 카드 {CARDS.length - fixed.length}장
            </span>
          </span>

          <div className="schedule-overview-scroll" role="region" aria-label="정한 기간 달력" tabIndex={0}>
          <div className="schedule-overview-grid">
          <span style={{ display: 'grid', gridTemplateColumns: 'repeat(12, 1fr)', gap: 2 }}>
            {WHEN_MONTHS.map((m, k) => (
              <span key={m} style={{
                textAlign: 'center', padding: '5px 0', whiteSpace: 'nowrap',
                font: 'var(--fw-regular) 11px/1 var(--font-ui)', color: 'var(--text-muted)',
                borderLeft: '1px solid ' + (k ? 'var(--line-soft)' : 'var(--line)'),
                borderRight: k === 11 ? '1px solid var(--line)' : 'none'
              }}>{/^\d{4}-\d{2}$/.test(m) ? (k === 0 || m.endsWith('-01') ? m.slice(0, 4) + '년 ' : '') + Number(m.slice(5)) + '월' : m}</span>
            ))}
          </span>

          <span style={{ display: 'flex', flexDirection: 'column', gap: 5 }}>
            {fixed.length === 0 ? (
              <span style={{ padding: '14px 0', textAlign: 'center', font: 'var(--fw-regular) var(--fs-xs)/1.5 var(--font-ui)', color: 'var(--ink-300)' }}>
                {liveMonths ? '시작 연월을 직접 선택해 주세요.' : '모든 카드를 앞서가게에 맡겼어요.'}
              </span>
            ) : fixed.flatMap(n => {
              const p = plan[n];
              /* 겹치는 후보는 줄을 나눠 그린다 — 한 줄에 두면 서로 가린다 */
              const lanes = [];
              p.starts.forEach((st, si) => {
                const lane = lanes.find(l => endOf(l[l.length - 1].st, p.len) < st);
                lane ? lane.push({ st, si }) : lanes.push([{ st, si }]);
              });
              return lanes.map((lane, li) => (
                <span key={n + ':' + li} style={{ position: 'relative', display: 'grid', gridTemplateColumns: 'repeat(12, 1fr)', gap: 2, height: 26 }}>
                  {WHEN_MONTHS.map((m, k) => (
                    <span key={m} style={{ borderLeft: '1px solid ' + (k ? 'var(--line-soft)' : 'var(--line)'), borderRight: k === 11 ? '1px solid var(--line)' : 'none' }} />
                  ))}
                  {lane.map(({ st, si }) => {
                    const len = endOf(st, p.len) - st + 1;
                    const SHADES = ['#171514', '#4A4441', '#7C746F', '#ADA49D'];
                    return (
                      <span key={st} style={{
                        position: 'absolute', top: 2, bottom: 2,
                        left: 'calc(' + (st / 12) * 100 + '% + 2px)',
                        width: 'calc(' + (len / 12) * 100 + '% - 4px)',
                        display: 'flex', alignItems: 'center', gap: 6, padding: '0 8px', boxSizing: 'border-box',
                        background: SHADES[si % SHADES.length],
                        color: si % 4 === 3 ? 'var(--ink-900)' : 'var(--white)',
                        boxShadow: '0 0 0 1.5px var(--white)',
                        transition: 'left .2s cubic-bezier(.2,.8,.2,1), width .2s cubic-bezier(.2,.8,.2,1)'
                      }}>
                        <span style={{
                          flex: 1, minWidth: 0, font: 'var(--fw-bold) 9px/1.3 var(--font-ui)',
                          overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap'
                        }}>{label(n) + (p.starts.length > 1 ? ' · 후보 ' + (si + 1) : '')}</span>
                        <span style={{ flex: '0 0 auto', font: 'var(--fw-bold) 9px/1.3 var(--font-num)', opacity: .75 }}>{len}달</span>
                      </span>
                    );
                  })}
                </span>
              ));
            })}
          </span>
          </div></div>
        </div>

        {/* 카드별 시작 달과 기간 */}
        <div className="simulation-period-list" style={{
          overflowY: 'visible',
          display: 'flex', flexDirection: 'column', paddingRight: 4
        }}>
          <span className="simulation-period-header" style={{
            position: 'sticky', top: 0, zIndex: 5, background: 'var(--bg-app)',
            display: 'flex', alignItems: 'center', gap: 16, padding: '0 2px 9px',
            font: 'var(--fw-regular) 11px/1 var(--font-ui)', color: 'var(--text-muted)'
          }}>
            <span style={{ flex: 1, paddingLeft: 10 }}>카드</span>
            <span style={{ width: 148, flex: '0 0 auto', paddingLeft: 16, borderLeft: '1px solid var(--line)' }}>몇 달 할까요</span>
            <span style={{ width: 300, flex: '0 0 auto', paddingLeft: 16, borderLeft: '1px solid var(--line)' }}>시작 달 (여러 개면 후보)</span>
            <span style={{ width: 150, flex: '0 0 auto', paddingLeft: 16, borderLeft: '1px solid var(--line)' }}>시작 달 맡기기</span>
          </span>
          {CARDS.map((n, k) => {
            const off = !!auto[n];
            const p = plan[n];
            return (
              <span className="simulation-period-row" key={n} style={{
                display: 'flex', alignItems: 'center', gap: 16, padding: '14px 2px',
                borderTop: '1px solid ' + (k ? 'var(--line-soft)' : 'var(--line)')
              }}>
                <span style={{ flex: 1, minWidth: 0, display: 'flex', alignItems: 'center', gap: 10, opacity: off ? 0.45 : 1 }}>
                  <span style={{
                    width: 30, height: 30, flex: '0 0 auto', display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
                    border: '1px solid var(--line)', color: 'var(--text-body)'
                  }}>{prototypeWindow.lineIcon('box', 16)}</span>
                  <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>{label(n)}</span>
                </span>

                <span style={{ width: 148, flex: '0 0 auto', paddingLeft: 16, borderLeft: '1px solid var(--line-soft)' }}>
                  {renderLenStepper({ n: n, disabled: false })}
                </span>
                <span style={{
                  width: 300, flex: '0 0 auto', paddingLeft: 16, borderLeft: '1px solid var(--line-soft)',
                  position: 'relative'
                }}>
                  <span style={{ display: 'block', opacity: off && !liveMonths ? 0.32 : 1, pointerEvents: off && !liveMonths ? 'none' : 'auto' }}>
                    {liveMonths && <span className="schedule-year-label">{WHEN_MONTHS[0].slice(0, 4)}년 — {WHEN_MONTHS[11].slice(0, 4)}년</span>}
                    {renderStartRail({ n: n, disabled: (off && !liveMonths) || saving })}
                  </span>
                  {off && !liveMonths ? (
                    <span style={{
                      position: 'absolute', left: 16, right: 0, top: '50%', transform: 'translateY(-50%)',
                      display: 'flex', alignItems: 'center', gap: 7, pointerEvents: 'none'
                    }}>
                      <span style={{
                        display: 'inline-flex', alignItems: 'center', gap: 6, boxSizing: 'border-box',
                        padding: '6px 11px', borderRadius: 999, background: 'var(--ink-200)',
                        border: '1px solid var(--line)', color: 'var(--text-body)',
                        font: 'var(--fw-bold) 11px/1 var(--font-ui)', whiteSpace: 'nowrap'
                      }}>시작 달은 상관없어요</span>
                      <span style={{ font: 'var(--fw-regular) 10px/1.4 var(--font-ui)', color: 'var(--text-muted)', whiteSpace: 'nowrap' }}>
                        AI가 가장 좋은 달을 골라드려요
                      </span>
                    </span>
                  ) : null}
                </span>

                <span style={{
                  width: 150, flex: '0 0 auto', display: 'flex', justifyContent: 'flex-start',
                  paddingLeft: 16, borderLeft: '1px solid var(--line-soft)'
                }}>
                  <button type="button" disabled={saving} title={liveMonths ? "12개월 전부를 후보로 두고 가장 좋은 달을 골라드려요." : undefined} aria-pressed={off} onClick={() => toggleAuto(n)} style={{
                    all: 'unset', cursor: 'pointer', display: 'inline-flex', alignItems: 'center', gap: 7
                  }}>
                    <span style={{
                      width: 16, height: 16, flex: '0 0 auto', borderRadius: 3, boxSizing: 'border-box',
                      display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
                      background: off ? 'var(--ink-900)' : 'transparent',
                      border: '1px solid ' + (off ? 'var(--ink-900)' : 'var(--line-strong)'),
                      color: 'var(--white)', font: 'var(--fw-bold) 9px/1 var(--font-ui)'
                    }}>{off ? '✓' : ''}</span>
                    <span style={{
                      font: 'var(--fw-' + (off ? 'bold' : 'regular') + ') var(--fs-xs)/1.4 var(--font-ui)',
                      color: off ? 'var(--text-title)' : 'var(--text-muted)', whiteSpace: 'nowrap'
                    }}>알아서 정해주세요</span>
                  </button>
                </span>
              </span>
            );
          })}
          <span style={{ borderTop: '1px solid var(--line)' }} />
        </div>
      </div>
    );
  };

  /* 4. 카드 배치하기 — 왼쪽 카드 목록 · 오른쪽 타임라인과 잔액 */
  /* FE-013 — 운영 유형은 KEEP_RESERVE·MAX_REVENUE 둘뿐이다 (BR-040). 구형 세 유형은
     `prototype-v6.md:25` 가 역사 조회 전용으로 돌렸고 이 화면이 고를 수 없다. */
  prototypeWindow.PLACE_FLOORS = { KEEP_RESERVE: 0, MAX_REVENUE: 0 };
  /* 지금 목표로 삼은 계획 이름 — 화면마다 같은 이름을 씁니다 */
  /* 받침에 따라 을/를, 은/는 을 골라줍니다 */
  prototypeWindow.withParticle = function (word, pair) {
    const c = word.charCodeAt(word.length - 1);
    const hasJong = c >= 0xac00 && c <= 0xd7a3 && (c - 0xac00) % 28 !== 0;
    return word + (hasJong ? pair[0] : pair[1]);
  };
  /* 목표 계획의 지표 — 카드 배치에서 계산합니다 */
  prototypeWindow.activePlanStats = function () {
    const st = prototypeWindow.simPlanStats && prototypeWindow.simPlanStats(prototypeWindow.ACTIVE_PLAN_CARDS);
    return st || { low: 0, lowM: 0, end: 0, gain: 0 };
  };

  prototypeWindow.SimPlace = function SimPlace({ onNext, onBack, picked, spans, plans, autos, amounts, placement, placementSource = {}, inputVersion = 0, onPlacementChange, draftName, onManageDraft, type = 'KEEP_RESERVE', pct = 30, onType, onRipples, executionBlocked = false, executionStatus, live = null, recommendationContext = null, confirmedDirectEffects = null }) {
    const LIVE_REASON = '계산하는 동안에는 바꿀 수 없어요. 시작 달 후보와 기간은 이전 단계에서 바꿀 수 있어요.';
    const previewReady = !live || (live.previewReady !== false && live.monthly.length === 12);
    const scheduleReady = !live || live.scheduleReady !== false;
    const WHEN_MONTHS = live ? (live.months ?? live.monthly.map(row => row.month)) : prototypeWindow.SIM_MONTHS;
    const label = id => live?.labels?.[id] ?? id;
    /* 화면 표기만 바꾼다 — 첫 칸과 1월에만 연도를 붙인다(기간 정하기와 같은 규칙). 저장·비교 값은 WHEN_MONTHS 그대로 */
    const ym = m => /^\d{4}-\d{2}$/.test(m);
    const monthText = (m, k) => ym(m) ? (k === 0 || m.endsWith('-01') ? m.slice(0, 4) + '년 ' : '') + Number(m.slice(5)) + '월' : m;
    const periodText = (a, b) => {
      const ma = WHEN_MONTHS[a], mb = WHEN_MONTHS[b];
      if (!ym(ma) || !ym(mb)) return ma + '–' + mb;
      return ma.slice(0, 4) + '년 ' + Number(ma.slice(5)) + '월–' + (mb.slice(0, 4) === ma.slice(0, 4) ? '' : mb.slice(0, 4) + '년 ') + Number(mb.slice(5)) + '월';
    };
    const CARDS = live ? picked ?? [] : picked && picked.length ? picked : ['직원 채용', '광고비 집행', '장비 구매'];
    const [mode, setMode] = React.useState(type === 'MAX_REVENUE' ? 'MAX_REVENUE' : 'KEEP_RESERVE');
    /* 지키기형은 달마다 매출의 pct%가 목표선 — 최고 매출형은 마이너스만 막습니다 */
    const SALES = live ? [] : prototypeWindow.SALES_M;
    const goalUnavailable = live && mode !== 'MAX_REVENUE' && live.goals?.length !== 12;
    const keepMode = mode !== 'MAX_REVENUE' && (!live || live.goals?.length === 12);
    /* BR-046의 순현금흐름 목표를 월초 잔액에 더해 잔액 축에 표시한다.
       미달 판정은 결과 화면과 동일하게 엔진 shortfall을 사용한다. */
    const TGT = live ? live.monthly.map(row => keepMode
      ? (row.endingBalance - row.netCashFlow + live.goals.find(goal => goal.month === row.month).targetBalance) / 10000
      : 0) : SALES.map(v => (keepMode ? Math.round(v * (pct || 30) / 100) : 0));
    const GOAL_SHORT = live && keepMode ? live.monthly.map(row => (live.goals.find(goal => goal.month === row.month)?.shortfall ?? 0) > 0) : null;
    const below = (v, m) => (GOAL_SHORT ? GOAL_SHORT[m] : v < TGT[m]);
    /* 잔액 막대 위에 목표선·목표 미달 빨강을 그릴지. 연결된 판은 현금 유보 탭이 목표를 제 단위(순현금)로
       보여주므로 잔액 탭에서는 그리지 않는다 — 빨강은 마이너스만 뜻한다 (Spec 2026-09-27 balance-tab-without-goal-line). */
    const goalOnBalance = keepMode && !live;
    /* live 목표는 기본 예상(기준) 순현금흐름 × 비율 (BR-046). 오프라인 샘플은 매출 기준 그림을 그대로 쓴다. */
    const GOAL_RULE = (live ? '기준 순현금흐름의 ' : '매출의 ') + (pct || 30) + '%';
    const FLOOR = Math.round(TGT.reduce((s2, v) => s2 + v, 0) / 12);
    const BASE = live ? live.monthly.map(row => row.endingBalance / 10000) : [1000, 1080, 1110, 1150, 1120, 1220, 1140, 1230, 930, 1010, 1090, 1160];
    const COST = live ? (live.amounts ?? amounts ?? {}) : amounts || prototypeWindow.SIM_MONEY;
    const LIFT = prototypeWindow.SIM_EFFECT;

    /* 첫 회차를 옮기면 나머지 회차도 같은 간격으로 따라옵니다 */
    const runsOf = (sp, n) => live && !sp[n] ? [] : prototypeWindow.simRuns(sp, plans, n);
    /* 회차 사이의 빈 달에는 그 카드가 돌지 않습니다 */
    const inRun = (n, m) => runsOf(SPAN, n).some(([ra, rb]) => m >= ra && m <= rb);
    const initial = () => spans || (live ? {} : Object.fromEntries(CARDS.map((n, k) => [n, [2 + (k % 6), 3 + (k % 6)]])));
    const [restoredPlacement] = React.useState(() => live ? {span: live.editedLayout?.span ?? initial(), locks: live.editedLayout?.locks ?? live.locks ?? {}, rip: {}} : reconcilePlacement(CARDS, initial(), placementSource, prototypeWindow.ripConfig(CARDS), placement));
    const [layout, dispatchLayout] = React.useReducer(layoutHistory, null, () => createLayoutHistory({ span: restoredPlacement.span, locks: restoredPlacement.locks }, live?.versions ?? []));
    const { span, locks } = layout.present;
    /* live 판은 저장 없이 옮긴다 — 초안에는 다시 찾기·결과 보기·이전을 누를 때만 올린다 (Spec 2026-09-25 F-10) */
    const liveEditable = !!live && scheduleReady && !live.busy && !live.error;
    const liveDirty = !!live && CARDS.some(n => JSON.stringify(span[n]) !== JSON.stringify(initial()[n]) || !!locks[n] !== !!live.locks?.[n]);
    const { memos: saves, activeMemoId: vAct } = layout;
    const setSpan = value => dispatchLayout({ type: 'change', layout: { span: value, locks } });
    /* 카드 끌기 — HTML5 드래그는 `all: unset` 이 크롬의 끌기 속성을 지우고, 광고차단 브라우저 등에서
       dragstart 가 화면 코드에 닿지 않아 동작하지 않았다. 항상 도달하는 pointer 이벤트로 직접 받는다.
       Spec docs/specs/2026-09-25-live-placement-pointer-drag-and-lanes.md §A */
    const [dragPreview, setDragPreview] = React.useState(null);
    const pointerDrag = React.useRef(null);
    const skipClick = React.useRef(false);
    const timeline = React.useRef(null);
    const keyboardTarget = React.useRef(null);
    React.useLayoutEffect(() => {
      const target = keyboardTarget.current;
      if (!target) return;
      const button = Array.from(timeline.current?.querySelectorAll('[data-placement-card]') || []).find(el => el.dataset.placementCard === target);
      if (button) { button.focus(); button.scrollIntoView?.({ block: 'nearest', inline: 'nearest' }); keyboardTarget.current = null; }
    }, [span]);
    const [sel, setSel] = React.useState(CARDS[0]);
    const [busy, setBusy] = React.useState(false);
    const [tip, setTip] = React.useState(null);
    const [ripOpen, setRipOpen] = React.useState(0);
    const liveEffectsBlocked = !!live && (live.busy || live.error);
    /* 효과를 저장하면 초안 버전이 바뀌므로 지금 판을 먼저 올린다 */
    const editLiveEffects = n => { if (!liveEffectsBlocked) live?.onEditEffects?.(n, { span, locks }); };

    const [ripModal, setRipModal] = React.useState(null);
    const [hover, setHover] = React.useState(null);
    const [confirm, setConfirm] = React.useState(false);
    /* 카드가 많으면 스크롤 대신 페이지로 나눠서 보여줍니다 */
    const PER = 6;
    const pages = Math.max(1, Math.ceil(CARDS.length / PER));
    const [page, setPage] = React.useState(0);
    const pg = Math.min(page, pages - 1);
    const shown = pages > 1 ? CARDS.slice(pg * PER, pg * PER + PER) : CARDS;
    const goPage = p => {
      const np = Math.max(0, Math.min(pages - 1, p));
      setPage(np);
      setTip(null);
      const first = CARDS[np * PER];
      if (first) setSel(first);
    };
    const clampStart = (n, to) => {
      const [a, b] = span[n], w = b - a;
      const starts = plans?.[n]?.starts ?? [a]; const spread = live ? Math.max(...starts) - Math.min(...starts) : 0;
      return Math.max(0, Math.min(11 - w - spread, to));
    };
    const move = (n, to) => {
      if ((live && !liveEditable) || (!live && locks[n])) return;
      setNote(null);
      const w = span[n][1] - span[n][0], na = clampStart(n, to);
      /* live 는 옮긴 카드를 잠근다 — 잠금은 "다시 찾기 때 이 자리에 고정"이다 (Spec 2026-09-25 F-6) */
      dispatchLayout({ type: 'change', layout: { span: { ...span, [n]: [na, na + w] }, locks: live ? { ...locks, [n]: true } : locks } });
    };
    const cancelDrag = () => { pointerDrag.current = null; setDragPreview(null); };
    /* 끄는 동안에는 미리보기 자리에 그린다 — 줄 배치(lanes)는 원래 자리 기준이라 카드가 줄을 옮겨 다니지 않는다 */
    const shownSpan = dragPreview ? { ...span, [dragPreview.card]: [dragPreview.start, dragPreview.start + span[dragPreview.card][1] - span[dragPreview.card][0]] } : span;
    /* 후보 밖에 잠가 둔 카드를 풀면 가장 가까운 후보 달(같으면 이른 달)로 돌아간다 (BR-041) */
    const [snapNote, setSnapNote] = React.useState(null);
    const toggleLock = n => {
      if (live && !liveEditable) return;
      let next = span;
      const cands = live && locks[n] && span[n] ? live.candidates?.[n] : null;
      if (cands?.length && !cands.includes(span[n][0])) {
        const at = span[n][0];
        const to = cands.reduce((b, m) => Math.abs(m - at) < Math.abs(b - at) || (Math.abs(m - at) === Math.abs(b - at) && m < b) ? m : b);
        next = { ...span, [n]: [to, to + span[n][1] - span[n][0]] };
        setSnapNote(label(n) + ' 카드가 후보 달(' + WHEN_MONTHS[to] + ')로 돌아왔어요.');
      } else setSnapNote(null);
      dispatchLayout({ type: 'change', layout: { span: next, locks: { ...locks, [n]: !locks[n] } } });
    };

    /* 나비효과 — 항목마다 비율(%)과 기간(달)을 사장님이 정합니다 */
    const [rip, setRip] = React.useState(() => restoredPlacement.rip);
    React.useEffect(() => { onPlacementChange?.({ span, locks, rip }); }, [span, locks, rip]);
    /* live 그래프는 판이 바뀔 때마다 서버가 다시 그린다 — 저장하지 않는 미리보기 (F-7) */
    React.useEffect(() => { live?.onLayout?.({ span, locks }); }, [span, locks]);
    /* 지문이 담는 기준 실행 월. 찍는 곳과 대조하는 곳이 **같은 값**을 봐야 확정이 살아남는다 —
       두 곳에서 따로 세면 확정이 영영 맞지 않는다 (S15P21A308-462). */
    const ripAnchorOf = n => {
      const first = (prototypeWindow.simRuns(span, plans, n) || [])[0];
      return first ? first[0] : 0;
    };
    const editRip = (n, side, patch) => setRip(v => {
      const cur = prototypeWindow.ripCfgOf(n, v);
      if (side === 'on') return Object.assign({}, v, { [n]: Object.assign({}, cur, patch) });
      const nextSide = Object.assign({}, cur[side], patch);
      /* 값·기간을 만진 순간이 확정이다. 그때의 값과 **해결된 적용 구간·기준 실행 월**을 지문으로
         남겨 이후 비율이나 배치가 바뀌면 확정이 저절로 풀린다 (BR-035 · FR-AI-004).
         프리셋이 자동으로 채운 값은 이 지문이 없어 CARD-09 로 나가지 않는다.
         기준 월까지 담는 이유는 effectForm.ts 의 rippleFingerprint 주석에 있다. */
      const probe = Object.assign({}, v, { [n]: Object.assign({}, cur, { [side]: nextSide }) });
      const r = prototypeWindow.ripRange(span, plans, n, probe, side);
      const stamped = Object.assign({}, nextSide, {
        confirmedAt: rippleFingerprint(ripAnchorOf(n), nextSide.pct, r ? r[0] : null, r ? r[1] : null)
      });
      return Object.assign({}, v, { [n]: Object.assign({}, cur, { [side]: stamped }) });
    });
    const ripOnOf = n => live ? !!live.effectBands?.[n]?.length : !!prototypeWindow.ripCfgOf(n, rip).on;
    /**
     * 타임라인 나비효과 띠의 이름 (S15P21A308-463).
     *
     * 띠 안에는 `+12%` 같은 숫자만 보이므로 이름에 **카드명·효과·기간**을 함께 담는다.
     * 0% 인 쪽은 배지도 없으므로 이름에도 넣지 않는다 — 보이는 값과 읽히는 값을 맞춘다.
     * 매출은 유입, 지출은 유출이라 화면에서 부호가 갈리지만 둘 다 `증가` 가정이다.
     */
    const ripBandLabel = (n, cfg, from, to) => {
      const parts = [];
      if (cfg.up.pct > 0) parts.push('매출 ' + cfg.up.pct + '% 증가');
      if (cfg.down.pct > 0) parts.push('지출 ' + cfg.down.pct + '% 증가');
      parts.push(WHEN_MONTHS[from] + '부터 ' + WHEN_MONTHS[to] + '까지');
      return n + ' 나비효과, ' + parts.join(', ');
    };
    React.useEffect(() => { if (onRipples) onRipples(rip); }, [rip]);
    /* 켠 카드에 값·기간이 빈 효과가 있으면 실행을 막는다 (FR-SCN-014). 판정은 features 가 하고
       화면은 모양만 옮긴다 — 같은 검증기를 카드 추천 폼도 쓴다. */
    /* 한 카드의 확정 입력 모양. 실행 차단 판정과 CARD-09 요약이 같은 것을 본다. */
    const ripInputOf = React.useCallback(n => {
      const c = prototypeWindow.ripCfgOf(n, rip);
      const a = prototypeWindow.ripAgg(n);
      /* 계약의 startOffsetMonths 는 기준 실행 월부터 센다. 첫 회차 시작 월을 넘겨
         features 가 절대 월을 상대 월로 옮기게 한다. 확정 지문도 같은 값을 본다. */
      const anchorMonth = ripAnchorOf(n);
      const sideOf = sd => {
        const r = prototypeWindow.ripRange(span, plans, n, rip, sd);
        const from = r ? r[0] : null, to = r ? r[1] : null;
        const mark = c[sd].confirmedAt;
        return {
          pct: c[sd].pct, from, to, has: a[sd].labels.length > 0,
          /* 지문이 지금 값·구간·기준 실행 월과 같을 때만 확정이다. 저장된 옛 초안에는 지문이
             없어 미확정으로 떨어진다 — 안전한 쪽이다.
             카드를 옮기면 구간이 절대 월로 고정돼 있어도 기준 월이 달라져 확정이 풀린다.
             사장님이 바뀐 기간을 다시 확인할 때까지 계약에 싣지 않는다 (S15P21A308-462). */
          confirmed: isRippleConfirmed(mark, anchorMonth, c[sd].pct, from, to)
        };
      };
      return { on: !!c.on, anchorMonth, up: sideOf('up'), down: sideOf('down') };
    }, [rip, span, plans]);
    const ripBlockers = React.useMemo(
      () => rippleBlockers(Object.fromEntries(CARDS.map(n => [n, ripInputOf(n)]))),
      [CARDS.join(), ripInputOf]);
    const ripBlocked = ripBlockers.length > 0;
    /* 카드 이름 → 프리셋 ID. CARD-10 은 프리셋이면 presetId 로 근거를 잡는다 (계약 §요청). */
    const presetIdOf = React.useMemo(() => Object.fromEntries(
      buildPickCats((prototypeWindow.SHOP && prototypeWindow.SHOP.industry) || null)
        .flatMap(([, , items]) => items.map(it => [it[0], it[5] || null]))
    ), []);
    /* 모달이 연 카드의 CARD-10 추천. 요청 구동·늦은 응답 폐기·STALE 은 features 가 한다.
       직접 효과는 아직 확정 입력이 없어 빈 목록이다 — CARD-10 은 입력 전 안내다. */
    const noDirectEffects = React.useMemo(() => [], []);
    const ripCard = ripModal && CARDS.includes(ripModal) ? ripModal : '';
    /* CARD-10 에 보낼 카드. 카드 키는 한글 제목·프리셋 ID·`custom:이름`·저장 카드 ID 중 하나다.
       풀 수 없는 키(저장 카드 ID 등)는 부르지 않는다 — ID 를 카드 이름으로 LLM 에 보내지 않는다 (NFR-034). */
    const ripTarget = React.useMemo(() => {
      if (!ripCard) return null;
      if (presetIdOf[ripCard]) return { presetId: presetIdOf[ripCard], title: ripCard };
      const preset = findCardPreset(ripCard);
      if (preset) return { presetId: preset.presetId, title: preset.title };
      if (ripCard.startsWith(customCardId(''))) return { presetId: null, title: ripCard.slice(customCardId('').length) };
      return null;
    }, [ripCard, presetIdOf]);
    const ripAdvice = useRecommendation({
      context: recommendationContext,
      presetId: ripTarget ? ripTarget.presetId : null,
      title: ripTarget ? ripTarget.title : '',
      directEffects: noDirectEffects
    });
    const askRipAdvice = ripAdvice.request;
    React.useEffect(() => {
      /* 카드를 열 때 한 번만 묻는다. 같은 카드가 열려 있는 동안 request 동일성이 유지된다. */
      if (ripTarget && !ripAdvice.unavailable) void askRipAdvice();
    }, [ripTarget, ripAdvice.unavailable, askRipAdvice]);

    /* CARD-09 요약에 보낼 확정 입력.
       직접 효과는 **확정 기록이 있을 때만** 싣는다. amounts 는 SIM_MONEY 예시값으로 차 있어
       "값이 있다" 가 "사장님이 정했다" 가 아니다 (BR-035 · FR-AI-004). 단위 환산은 features 가 한다. */
    const ripImpact = React.useMemo(() => {
      if (!ripCard) return { effects: [], months: [], scheduleMode: 'USER_SELECTED', scheduleState: 'READY' };
      const preset = presetIdOf[ripCard] ? findCardPreset(presetIdOf[ripCard]) : null;
      return impactRequest({
        card: ripCard,
        ripple: ripInputOf(ripCard),
        runs: prototypeWindow.simRuns(span, plans, ripCard) || [],
        /* simRuns 는 타임라인에 첫 회차만 그린다. 회차 집합은 기간 정하기가 정한 것이다 —
           그것을 넘기지 않으면 비연속 실행 월이 한 달로 줄어든다 (BR-047). */
        schedule: (plans && plans[ripCard]) || null,
        basisMonths: prototypeWindow.rippleBasisMonths(),
        confirmed: (confirmedDirectEffects && confirmedDirectEffects[ripCard]) || null,
        manWon: amounts ? amounts[ripCard] : null,
        recurrence: preset ? recurrenceOf(preset.directInputSchema.effectType) : 'NONE',
        /* "알아서 정해주세요" 를 고른 카드의 월은 SimWhen 이 만든 임시값이라 확정 실행 월이 아니다.
           계약이 그 경우 allowedMonths 를 요구하는데 화면에 허용 월 개념이 없다 (card.md §카드 수정). */
        autoPlaced: !!(autos && autos[ripCard])
      });
    }, [ripCard, ripInputOf, span, plans, amounts, autos, presetIdOf, confirmedDirectEffects]);
    const ripSummary = useCardImpact({
      context: recommendationContext,
      card: ripCard,
      effects: ripImpact.effects,
      months: ripImpact.months,
      scheduleMode: ripImpact.scheduleMode,
      scheduleState: ripImpact.scheduleState
    });
    const askRipSummary = ripSummary.request;

    const balance = React.useCallback(sp => {
      if (live) return BASE.slice();
      const out = BASE.slice();
      CARDS.forEach(n => {
        const c = COST[n] != null ? COST[n] : -150;
        runsOf(sp, n).forEach(([a, b]) => { for (let m = a; m <= b; m++) out[m] += c; });
        /* 분모를 모르면 나비효과를 빼고 직접 효과만 그린다. 0 으로 메우지 않는다. */
        const d = prototypeWindow.ripDeltas(sp, plans, n, rip);
        if (d) for (let m = 0; m < 12; m++) out[m] += d[m];
      });
      return out;
    }, [CARDS.join(), rip, COST, plans, live, live?.monthly]);

    const curve = React.useMemo(() => balance(span), [span, balance]);
    const low = curve.length ? Math.min(...curve) : null;
    const lowM = curve.indexOf(low);
    const breaks = curve.filter(below).length;
    /* 0을 기준으로 위아래로 그립니다 — 마이너스 달이 아래로 내려가게 */
    const chTop = Math.max(...curve, ...(goalOnBalance ? TGT : []), goalOnBalance ? FLOOR : 0, 0) * 1.14;
    const chBot = Math.min(...curve, ...(goalOnBalance ? TGT : []), 0) * 1.14;
    const chSpan = (chTop - chBot) || 1;
    const H_CH = 152;
    const zeroY = ((chTop - 0) / chSpan) * H_CH;
    const maxV = chTop;

    /* 가장 적게 남는 달을 최대한 두껍게 — 기준선 위반은 크게 감점 */
    const [note, setNote] = React.useState(null);
    const scoreOf = (sp, floor) => {
      const c = balance(sp);
      const under = c.reduce((sum, v) => sum + Math.max(0, floor - v), 0);
      return under * 1000 - Math.min(...c) - c[11] / 100;
    };
    const rearrange = (floor = FLOOR) => {
      setBusy(true);
      setNote(null);
      setTimeout(() => {
        const free = CARDS.filter(n => !locks[n]);
        const current = scoreOf(span, floor);
        let best = span, bestScore = current;
        for (let t = 0; t < 400; t++) {
          const trial = { ...span };
          free.forEach(n => {
            const [a, b] = span[n], w = b - a;
            const na = Math.floor(Math.random() * (12 - w));
            trial[n] = [na, na + w];
          });
          const sc = scoreOf(trial, floor);
          if (sc < bestScore) { bestScore = sc; best = trial; }
        }
        if (bestScore < current) { setSpan(best); }
        setBusy(false);
      }, 900);
    };

    const save = () => {
      /* live 는 같은 판(자리·잠금)을 다시 저장하면 새 버전을 만들지 않고 있던 버전을 고른다 (F-11) */
      const same = live && saves.find(m => JSON.stringify(m.layout) === JSON.stringify(layout.present));
      if (same) dispatchLayout({ type: 'restore', id: same.id, validate: () => true });
      else dispatchLayout({ type: 'save', basis: String(inputVersion) });
    };
    React.useEffect(() => { live?.onVersions?.(saves); }, [saves]);
    const restore = sv => dispatchLayout({ type: 'restore', id: sv.id, validate: value => validPreviewLayout(value, CARDS, initial(), plans) });

    const lockCount = CARDS.filter(n => locks[n]).length;

    /* 기간이 겹치지 않는 카드는 한 줄에 나란히 놓아 줄 수를 줄입니다 */
    const LANE_CAP = 6;
    const [openLanes, setOpenLanes] = React.useState(false);
    /* 추천 두 안 — 유형 정하기에서 고른 기준을 그대로 씁니다 */
    const shortOf = c => c.reduce((s2, v, m) => s2 + Math.max(0, TGT[m] - v), 0);
    const REC_DEFS = [
      ['KEEP_RESERVE', GOAL_RULE + '를 최대한 남기게',
        c => shortOf(c) * 100 - Math.min.apply(null, c)],
      ['MAX_REVENUE', '1년 매출이 가장 많아지게',
        (c, st) => Math.max(0, -Math.min.apply(null, c)) * 5000 - c.reduce((s2, v) => s2 + v, 0) + st * 40]
    ];
    const RECS = React.useMemo(() => {
      if (live) return REC_DEFS.map(([key, why]) => ({ key, label: profileLabel(key), why, span: { ...initial(), ...live.recs?.[key]?.span } }));
      const base = initial();
      const WID = Object.fromEntries(CARDS.map(n => [n, prototypeWindow.simRunLen(base, plans, n) - 1]));
      /* 고정한 카드는 지금 자리를 그대로 지킵니다 */
      const pinned = Object.fromEntries(CARDS.filter(n => locks[n]).map(n => [n, [span[n][0], span[n][0] + WID[n]]]));
      const scoreWith = (sp, obj) => {
        const c2 = balance(sp);
        const st = CARDS.reduce((s2, n) => s2 + sp[n][0], 0) / CARDS.length;
        return obj(c2, st);
      };
      return REC_DEFS.map(([key, why, obj]) => {
        /* 카드마다 12칸을 모두 시험해 더 나은 자리로 옮기고, 나아지지 않을 때까지 반복합니다 */
        let best = Object.fromEntries(CARDS.map(n => [n, pinned[n] ? pinned[n].slice() : [0, WID[n]]]));
        let bestScore = scoreWith(best, obj);
        for (let pass = 0; pass < 6; pass++) {
          let moved = false;
          CARDS.forEach(n => {
            if (pinned[n]) return;
            for (let m = 0; m + WID[n] < 12; m++) {
              if (m === best[n][0]) continue;
              const trial = Object.assign({}, best, { [n]: [m, m + WID[n]] });
              const sc = scoreWith(trial, obj);
              if (sc < bestScore - 1e-9) { best = trial; bestScore = sc; moved = true; }
            }
          });
          if (!moved) break;
        }
        const c = balance(best);
        const lo = Math.min.apply(null, c);
        return { key, label: profileLabel(key), why, span: best, curve: c, low: lo, lowM: c.indexOf(lo), end: c[11],
          kept: c.filter((v, m) => v >= TGT[m]).length, sum: c.reduce((s2, v) => s2 + v, 0) };
      });
    }, [CARDS.join(), pct, mode, rip, locks, CARDS.map(n => span[n]?.[0]).join(','), live, live?.recStamp]);
    const [recPick, setRecPick] = React.useState(null);
    /* 추천 배치로 갈아탈 때 — 계산하는 동안 보여주는 화면 */
    const [recLoad, setRecLoad] = React.useState(null);
    const [loadStep, setLoadStep] = React.useState(0);
    /* 아래에서 무엇을 바꾸면 추천이 다시 계산됩니다 — 그 순간을 짧게 알려줍니다 */
    const [recFresh, setRecFresh] = React.useState(false);
    const recSigRef = React.useRef(null);
    const recSig = JSON.stringify([CARDS.map(n => span[n]?.[0]), locks, rip, pct, mode]);
    React.useEffect(() => {
      if (recSigRef.current === null) { recSigRef.current = recSig; return; }
      if (recSigRef.current === recSig) return;
      recSigRef.current = recSig;
      /* 손을 멈춘 뒤에만 조용히 한 번 알려줍니다 */
      const t0 = setTimeout(() => setRecFresh(true), 650);
      const t = setTimeout(() => setRecFresh(false), 2350);
      return () => { clearTimeout(t0); clearTimeout(t); };
    }, [recSig]);
    /* live 유형 버튼 — 받아 둔 그 유형 1등으로 판과 잠금을 통째로 바꾼다. 계산하지 않는다 (F-5) */
    const applyLiveRec = key => {
      const r = live?.recs?.[key];
      if (!r) return;
      setRecPick(REC_DEFS.findIndex(d => d[0] === key));
      setSnapNote(null);
      dispatchLayout({ type: 'change', layout: { span: { ...span, ...r.span }, locks: { ...r.locks } } });
      live.onRecType?.(key);
    };
    /* 새 탐색 결과가 오면 고른 유형의 1등을 판에 올린다. 화면을 다시 그렸을 뿐이면 올리지 않는다 (F-4) */
    const seenStamp = React.useRef(live?.recStamp ?? null);
    React.useEffect(() => {
      if (!live?.recStamp || live.recStamp === seenStamp.current) return;
      seenStamp.current = live.recStamp;
      const key = live.recs?.[live.recType] ? live.recType : REC_DEFS.map(d => d[0]).find(k => live.recs?.[k]);
      if (key) applyLiveRec(key);
    }, [live?.recStamp]);
    const liveStale = !!live && live.recBasis != null && live.lockSignature?.({ span, locks }) !== live.recBasis;
    const liveFree = !!live && CARDS.some(n => (live.candidates?.[n]?.length ?? 0) > 0 && !locks[n]);
    const researchReason = !live ? null : !CARDS.some(n => (live.candidates?.[n]?.length ?? 0) > 0)
      ? '맡긴 카드가 없어 다시 찾을 배치가 없어요.'
      : !liveFree ? '모든 카드가 고정돼 있어요. 하나 이상 고정을 풀면 다시 찾을 수 있어요.'
      : live.recBasis != null && !liveStale ? '카드를 옮기거나 고정을 바꾸면 다시 찾을 수 있어요.' : null;
    const applyRec = i => {
      if (live) return applyLiveRec(REC_DEFS[i][0]);
      setRecPick(i);
      setSpan(Object.assign({}, RECS[i].span));
      setMode(RECS[i].key);
      if (onType) onType(RECS[i].key);
    };
    /* 그래프 탭 — 통장 잔액 · 매출 · 현금 유보 (Spec 2026-09-27 placement-chart-tabs).
       추천안을 적용하면 그 유형이 이긴 기준의 탭으로 한 번 옮긴다. 사장님이 탭을 고른 뒤에는 그대로 둔다. */
    const [chartTab, setChartTab] = React.useState('balance');
    const chartTabPicked = React.useRef(false);
    React.useEffect(() => {
      if (!live || recPick == null || chartTabPicked.current) return;
      setChartTab(REC_DEFS[recPick]?.[0] === 'MAX_REVENUE' ? 'revenue' : 'reserve');
    }, [recPick]);
    const pickChartTab = tab => { chartTabPicked.current = true; setChartTab(tab); };
    const liveRows = live?.monthly?.length === 12 ? live.monthly : null;
    const revenueReady = !!liveRows && liveRows.every(r => typeof r.plannedRevenue === 'number' && typeof r.baselineRevenue === 'number');
    const revenueTotal = revenueReady ? liveRows.reduce((s2, r) => s2 + r.plannedRevenue, 0) : 0;
    const revenueLift = revenueReady ? revenueTotal - liveRows.reduce((s2, r) => s2 + r.baselineRevenue, 0) : 0;
    const liveGoalsReady = !!liveRows && live.goals?.length === 12;
    const goalOf = row => liveGoalsReady ? live.goals.find(goal => goal.month === row.month) : null;
    const goalMetMonths = liveGoalsReady ? live.goals.filter(goal => goal.shortfall <= 0).length : 0;
    const manText = won => Math.round(won / 10000).toLocaleString('ko-KR');
    React.useEffect(() => {
      if (!recLoad) return;
      setLoadStep(0);
      const t1 = setTimeout(() => setLoadStep(1), 620);
      const t2 = setTimeout(() => setLoadStep(2), 1240);
      const t3 = setTimeout(() => { applyRec(recLoad.i); setRecLoad(null); }, 1980);
      return () => { clearTimeout(t1); clearTimeout(t2); clearTimeout(t3); };
    }, [recLoad]);

    /* 추천안 미리보기 — 12칸 미니 간트 */
    const MiniGantt = ({ sp, height = 7, gap = 3, dark }) => (
      <span style={{ display: 'flex', flexDirection: 'column', gap: gap }}>
        {CARDS.slice(0, 6).map(n => {
          const runs = prototypeWindow.simRuns(sp, plans, n);
          return (
            <span key={n} style={{ position: 'relative', display: 'grid', gridTemplateColumns: 'repeat(12, 1fr)', height: height, borderRadius: 2, background: dark ? 'rgba(255,255,255,.18)' : '#F4F5F7' }}>
              {runs.map(([a, b], ri) => (
                <span key={ri} style={{
                  position: 'absolute', top: 0, bottom: 0, borderRadius: 2,
                  left: (a / 12) * 100 + '%', width: ((b - a + 1) / 12) * 100 + '%',
                  background: dark
                    ? ['#FFFFFF', '#DDE1E7', '#C2C7CF', '#A4AAB4'][ri % 4]
                    : ['#171514', '#3E4450', '#6B717C', '#A4AAB4'][ri % 4]
                }} />
              ))}
            </span>
          );
        })}
      </span>
    );

    const RecStat = ({ r }) => (
      <span style={{ display: 'flex', flexDirection: 'column' }}>
        {[
          ['가장 적은 잔액', (r.low > 0 ? '+' : '') + Math.round(r.low).toLocaleString('ko-KR') + '만원 · ' + WHEN_MONTHS[r.lowM], r.low < r.floor],
          ['남기려던 만큼 남은 달', r.kept + ' / 12개월', r.kept < 12],
          ['1년 합계', r.sum.toLocaleString() + '만원', false]
        ].map(([k, v, bad], idx) => (
          <span key={k} style={{
            display: 'flex', alignItems: 'baseline', gap: 10, padding: '7px 0',
            borderTop: '1px solid ' + (idx ? 'var(--line-soft)' : 'var(--line)')
          }}>
            <span style={{ flex: 1, font: 'var(--fw-regular) var(--fs-xs)/1.3 var(--font-ui)', color: 'var(--text-muted)' }}>{k}</span>
            <span style={{
              font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-num)', fontVariantNumeric: 'tabular-nums',
              color: bad ? '#D92D20' : 'var(--text-title)'
            }}>{v}</span>
          </span>
        ))}
      </span>
    );

    const lanes = React.useMemo(() => {
      const rows = [];
      /* live 는 고른 카드 순서 그대로 — 옮겨도 줄이 바뀌지 않는다 (Spec 2026-09-25-live-ripple-relative-period-and-fixed-lanes §D) */
      CARDS.filter(n => Array.isArray(span[n]) && span[n].length === 2)
        .sort((x, y) => live ? 0 : (span[x][0] - span[y][0]) || (span[x][1] - span[y][1]))
        .forEach(n => {
          /* live 는 카드마다 한 줄 — 나비효과 띠가 항상 자기 카드 바로 아래에 붙게 한다 (Spec §B) */
          let row = !live && rows.find(r => r.every(m => span[n][1] < span[m][0] || span[n][0] > span[m][1]));
          if (!row) { row = []; rows.push(row); }
          row.push(n);
        });
      return rows;
    }, [span, CARDS.join()]);
    const laneShown = openLanes ? lanes : lanes.slice(0, LANE_CAP);
    const hiddenCards = lanes.slice(LANE_CAP).reduce((a, l) => a + l.length, 0);

    /* 나비효과 — 누른 카드 바로 위에 뜨는 흐름 박스 */
    return (
      <div style={{ flex: 1, minWidth: 0, minHeight: 0, display: 'flex', flexDirection: 'column', gap: 16 }}>
        {/* 추천 배치를 계산하는 동안 — 카드가 돌며 자리를 찾는 화면 */}
        {recLoad || live?.searching ? (
          <span role="dialog" aria-modal="true" aria-label="최적 배치 계산" style={{
            position: 'fixed', inset: 0, zIndex: 420, background: 'rgba(12,11,10,.72)',
            display: 'flex', alignItems: 'center', justifyContent: 'center', padding: 24,
            animation: 'lfFlip .2s ease both'
          }}>
            <span style={{
              width: 420, boxSizing: 'border-box', display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 26,
              padding: '38px 32px 30px', background: 'var(--white)', borderRadius: 24,
              boxShadow: '0 28px 70px rgba(0,0,0,.34)', animation: 'lfRise .26s cubic-bezier(.22,.8,.2,1) both'
            }}>
              {/* 3D 무대 — 원판이 돌고 그 위에서 카드가 떠 있습니다 */}
              <span style={{
                position: 'relative', width: 200, height: 150, flex: '0 0 auto',
                perspective: '620px', display: 'block'
              }}>
                <span aria-hidden="true" style={{
                  position: 'absolute', left: '50%', top: '52%', width: 190, height: 190, marginLeft: -95, marginTop: -95,
                  borderRadius: 999, background: 'radial-gradient(circle, rgba(250,225,0,.55) 0%, rgba(250,225,0,0) 66%)',
                  animation: 'lfGlowPulse 1.6s ease-in-out infinite'
                }} />
                <span aria-hidden="true" style={{
                  position: 'absolute', left: '50%', top: '58%', width: 168, height: 168, marginLeft: -84, marginTop: -84,
                  borderRadius: 999, border: '2px dashed rgba(23,21,20,.16)',
                  transformStyle: 'preserve-3d', animation: 'lfDisc 2.6s linear infinite'
                }} />
                <span aria-hidden="true" style={{
                  position: 'absolute', left: '50%', top: '58%', width: 118, height: 118, marginLeft: -59, marginTop: -59,
                  borderRadius: 999, border: '2px solid rgba(23,21,20,.1)', borderTopColor: '#FAE100', borderRightColor: '#FAE100',
                  transformStyle: 'preserve-3d', animation: 'lfOrbit 1.5s linear infinite'
                }} />
                {/* 떠 있는 카드 세 장 */}
                {[
                  [0, 0, 'var(--ink-900)', 'var(--white)'],
                  [-34, 20, '#3E4450', 'var(--white)'],
                  [34, 34, '#FAE100', '#4A3E00']
                ].map(([dx, dy, bg, fg], k) => (
                  <span key={k} style={{
                    position: 'absolute', left: '50%', top: '40%', width: 84, height: 26, marginLeft: -42,
                    transform: 'translate(' + dx + 'px,' + dy + 'px)',
                    transformStyle: 'preserve-3d'
                  }}>
                    <span style={{
                      display: 'flex', alignItems: 'center', justifyContent: 'center',
                      width: '100%', height: '100%', borderRadius: 8, boxSizing: 'border-box',
                      background: bg, color: fg, font: 'var(--fw-bold) 10px/1 var(--font-ui)',
                      boxShadow: '0 8px 16px rgba(23,21,20,.22)',
                      animation: 'lfFloatCard ' + (1.5 + k * 0.24) + 's ease-in-out ' + (k * 0.18) + 's infinite'
                    }}>카드</span>
                  </span>
                ))}
                {/* 아래에서 파도치는 잔액 막대 */}
                <span aria-hidden="true" style={{
                  position: 'absolute', left: 22, right: 22, bottom: 0, height: 26,
                  display: 'flex', alignItems: 'flex-end', gap: 4
                }}>
                  {Array.from({ length: 12 }).map((_, k) => (
                    <span key={k} style={{
                      flex: 1, height: '100%', borderRadius: 3, transformOrigin: 'bottom',
                      background: k % 4 === 0 ? '#FAE100' : '#DFE2E7',
                      animation: 'lfWave 1.1s ease-in-out ' + (k * 0.07) + 's infinite'
                    }} />
                  ))}
                </span>
              </span>

              <span style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 8, textAlign: 'center' }}>
                <span style={{ font: '700 19px/1.4 var(--font-ui)', color: 'var(--text-title)', letterSpacing: '-.01em' }}>
                  {live?.searching ? '최적 배치를 찾고 있어요' : recLoad.label + '에 맞춰 배치 중'}
                </span>
                <span key={loadStep} role="status" style={{
                  font: 'var(--fw-regular) 13px/1.6 var(--font-ui)', color: 'var(--text-muted)',
                  animation: 'lfStep .26s ease both'
                }}>
                  {live?.searching ? live.searching.message : ['카드 순서를 바꿔보는 중이에요', '달마다 남는 돈을 계산하는 중이에요', '가장 좋은 배치를 고르는 중이에요'][loadStep]}
                </span>
              </span>

              {live?.searching ? (
                live.searching.onCancel ? <Button variant="secondary" size="sm" onClick={() => void live.searching.onCancel()}>추천 계산 취소</Button> : null
              ) : /* 진행 단계 */ (
              <span style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
                {[0, 1, 2].map(k => (
                  <span key={k} style={{
                    width: k === loadStep ? 26 : 8, height: 8, borderRadius: 999,
                    background: k <= loadStep ? 'var(--ink-900)' : '#E4E6EA',
                    transition: 'width .3s cubic-bezier(.2,.8,.2,1), background .3s'
                  }} />
                ))}
              </span>
              )}
            </span>
          </span>
        ) : null}

        {confirm && previewReady && scheduleReady ? (
          <PrototypeDialog label="이 배치로 결과를 볼까요?" onClose={() => setConfirm(false)} style={{
            position: 'fixed', inset: 0, zIndex: 200, background: 'var(--scrim)',
            display: 'flex', alignItems: 'center', justifyContent: 'center', padding: 24
          }}>
            <span onClick={e => e.stopPropagation()} style={{
              width: 460, boxSizing: 'border-box', display: 'flex', flexDirection: 'column', gap: 20,
              padding: '28px 28px 24px', background: 'var(--white)', borderRadius: 20,
              boxShadow: '0 24px 60px rgba(23,21,20,.22)',
              animation: 'lfRise .24s cubic-bezier(.22,.8,.2,1) both', textAlign: 'left'
            }}>
              <span style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                <PrototypeDialogTitle style={{ margin: 0,  font: '700 21px/1.4 var(--font-ui)', color: 'var(--text-title)' }}>이 배치로 결과를 볼까요?</PrototypeDialogTitle>
                <span style={{ font: 'var(--fw-regular) var(--fs-sm)/1.65 var(--font-ui)', color: 'var(--text-muted)' }}>
                  지금 화면의 배치로 앞으로 1년을 계산해요. 결과를 본 뒤에도 다시 돌아와 바꿀 수 있어요.
                </span>
              </span>

              <span style={{ display: 'flex', flexDirection: 'column', gap: 12, padding: '18px 20px', background: '#F4F5F7', borderRadius: 14 }}>
                {[
                  ['가장 적은 잔액', (low > 0 ? '+' : '') + Math.round(low).toLocaleString('ko-KR') + '만원 · ' + monthText(WHEN_MONTHS[lowM], 0), breaks > 0],
                  [goalUnavailable ? '목표 평가' : keepMode ? GOAL_RULE + ' 남기기' : '마이너스만 막기', goalUnavailable ? '목표 자료 없음' : breaks > 0 ? (keepMode ? '목표 미달 ' + breaks + '개월' : breaks + '개월 부족') : '12개월 모두 지킴', !goalUnavailable && breaks > 0],
                  ['1년 뒤 잔액', (curve[11] > 0 ? '+' : '') + Math.round(curve[11]).toLocaleString('ko-KR') + '만원', false],
                  ['카드', CARDS.length + '장 · 고정 ' + lockCount + '장', false]
                ].map(([k, v, bad]) => (
                  <span key={k} style={{ display: 'flex', alignItems: 'baseline', gap: 12 }}>
                    <span style={{ flex: 1, font: 'var(--fw-regular) var(--fs-xs)/1.3 var(--font-ui)', color: 'var(--text-muted)' }}>{k}</span>
                    <span style={{
                      font: 'var(--fw-bold) var(--fs-sm)/1 var(--font-num)', fontVariantNumeric: 'tabular-nums',
                      color: bad ? '#D92D20' : 'var(--text-title)'
                    }}>{v}</span>
                  </span>
                ))}
              </span>

              <span style={{ display: 'flex', gap: 8 }}>
                <Button variant="secondary" size="lg" full onClick={() => setConfirm(false)}>더 손보기</Button>
                <Button variant="primary" size="lg" full disabled={executionBlocked || !previewReady || !scheduleReady || ripBlocked || !!live?.busy || !!live?.error} onClick={() => { setConfirm(false); if (live?.onConfirm) live.onConfirm({ span, locks }); else if (onNext) onNext(); }}>이 배치로 확정</Button>
              </span>
            </span>
          </PrototypeDialog>
        ) : null}

        {/* 머리 — 단계 · 제목 · 다음 */}
        <div className="simulation-heading" style={{ flex: '0 0 auto', display: 'flex', alignItems: 'flex-end', gap: 16 }}>
          <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 8 }}>
            <SimStepBar at={3} />
            <span style={{ font: '700 25px/1.3 var(--font-ui)', color: 'var(--text-title)', letterSpacing: '-.02em', paddingTop: 8 }}>
              카드를 옮기며 1년을 맞춰보세요
            </span>
          </span>
          <span style={{ display: 'flex', alignItems: 'center', gap: 10, flex: '0 0 auto' }}>
            {onManageDraft && <Button variant="secondary" size="sm" onClick={onManageDraft}>초안 관리</Button>}
            {/* live 는 판을 초안에 올린 뒤 나간다 — 판에서 건 잠금을 이전 단계에서도 지킨다 (FR-SCN-026, OQ-062) */}
            <Button variant="secondary" size="lg" icon="‹" disabled={!!live?.busy} onClick={live?.onBack ? () => live.onBack({ span, locks }) : onBack}>이전</Button>
            <Button variant="primary" size="lg" trailing="›" disabled={executionBlocked || !previewReady || !scheduleReady || ripBlocked || !!live?.busy || !!live?.error} onClick={() => setConfirm(true)}>결과 보기</Button>
          </span>
        </div>

        {/* 왜 막혔는지 말해 준다 — 비활성 버튼만 보이면 사장님이 무엇을 채워야 할지 알 수 없다 */}
        {ripBlocked ? (
          <span role="status" style={{
            display: 'flex', flexDirection: 'column', gap: 4, padding: '10px 14px', borderRadius: 12,
            background: '#FFF6F5', border: '1px solid #F3C9C5', font: '400 12px/1.6 var(--font-ui)', color: '#9E1C13'
          }}>
            {ripBlockers.map(b => (
              <span key={b.card + b.side}>
                <strong>{b.card}</strong> · {b.side === 'up' ? '매출' : '지출'} 효과 — {b.message}
              </span>
            ))}
          </span>
        ) : null}

        {executionStatus}
        {(!live || liveDirty) && <span style={{ font: '400 12px/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
          {draftName && <><strong>{draftName}</strong> · </>}{live ? '아직 초안에 올리지 않은 배치예요. 결과 보기·다시 찾기·이전을 누르면 이 배치가 초안에 올라가요.' : '화면 확인용 예시예요. 서버에 저장되지 않아요. 배치 메모는 배치 화면을 벗어나면 사라져요.'}
        </span>}
        {/* 달마다 통장에 남는 돈 — 화면 위쪽 메인 자리 */}
        <div style={{
          flex: '0 0 auto', display: 'flex', flexDirection: 'column', padding: '18px 22px 16px',
          background: 'var(--white)', borderRadius: 18,
          boxShadow: '0 1px 2px rgba(23,21,20,.06), 0 10px 28px rgba(23,21,20,.05)'
        }}>
              <span className="preview-balance-heading" style={{ display: 'flex', alignItems: 'baseline', gap: 10, paddingBottom: 6 }}>
                <span style={{ font: '700 17px/1.3 var(--font-ui)', color: 'var(--text-title)', letterSpacing: '-.01em' }}>
                  {!live || chartTab === 'balance' ? '달마다 통장에 남는 돈' : chartTab === 'revenue' ? '달마다 매출' : '달마다 남긴 돈'}
                </span>
                <span style={{ flex: 1, font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>
                  {!previewReady ? '계산을 마치면 예상 월말 잔액을 보여드려요.' : live?.previewPending ? '옮긴 배치로 다시 계산하는 중이에요.' : live?.previewFailed ? '옮긴 배치를 계산하지 못해 직전 그래프를 보여드려요.'
                    : live && chartTab === 'revenue' ? (revenueReady ? '1년 매출 ' + manText(revenueTotal) + '만원 · 기본 예상보다 ' + (revenueLift >= 0 ? '+' : '−') + manText(Math.abs(revenueLift)) + '만원' : '')
                    : live && chartTab === 'reserve' ? (liveGoalsReady ? '그 달 들어온 돈 − 나간 돈이에요 · 12달 중 ' + goalMetMonths + '달 목표 달성' : '그 달 들어온 돈 − 나간 돈이에요 · 유형을 고르면 목표선이 보여요')
                    : goalOnBalance ? '점선은 그 달에 남기려는 돈이에요.' : '마이너스가 되면 빨갛게 표시돼요.'}
                </span>
                {live && previewReady ? (
                  <span role="tablist" aria-label="그래프 종류" className="preview-chart-tabs" style={{ display: 'inline-flex', gap: 4, padding: 3, borderRadius: 999, background: '#F4F5F7' }}>
                    {[['balance', '통장 잔액'], ['revenue', '매출'], ['reserve', '현금 유보']].map(([key, name]) => (
                      <button key={key} type="button" role="tab" aria-selected={chartTab === key} onClick={() => pickChartTab(key)} style={{
                        all: 'unset', cursor: 'pointer', padding: '5px 11px', borderRadius: 999,
                        background: chartTab === key ? 'var(--white)' : 'transparent',
                        boxShadow: chartTab === key ? '0 1px 2px rgba(23,21,20,.12)' : 'none',
                        font: 'var(--fw-' + (chartTab === key ? 'bold' : 'regular') + ') 11px/1 var(--font-ui)',
                        color: chartTab === key ? 'var(--text-title)' : 'var(--text-muted)'
                      }}>{name}</button>
                    ))}
                  </span>
                ) : null}
                <span style={{ font: 'var(--fw-regular) 10px/1 var(--font-ui)', color: 'var(--text-muted)' }}>단위: 만원</span>
              </span>

              {previewReady && live && liveRows && chartTab === 'revenue' ? (
                revenueReady ? (
                  <PlacementTrendChart ariaLabel="월별 계획 매출 그래프" primaryLabel="이 배치의 매출" referenceLabel="기본 예상 매출"
                    points={liveRows.map((row, k) => ({ label: monthText(row.month, k), value: row.plannedRevenue, reference: row.baselineRevenue }))} />
                ) : (
                  <div role="status" style={{ minHeight: 232, display: 'flex', alignItems: 'center', justifyContent: 'center', textAlign: 'center', font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
                    매출 기준이 없어 보여 드릴 수 없어요.
                  </div>
                )
              ) : previewReady && live && liveRows && chartTab === 'reserve' ? (
                <PlacementTrendChart ariaLabel="월별 현금 유보 그래프" primaryLabel="그 달 남긴 돈" referenceLabel="남기려는 목표" zeroLine
                  points={liveRows.map((row, k) => {
                    const goal = goalOf(row);
                    return {
                      label: monthText(row.month, k), value: row.netCashFlow, reference: goal ? goal.targetBalance : null,
                      flag: goal && goal.shortfall > 0 ? '목표 −' + manText(goal.shortfall) + '만' : null
                    };
                  })} />
              ) : previewReady ? <div className="preview-balance-scroll" role="region" aria-label="월별 예상 잔액 그래프 스크롤" aria-busy={!!live?.previewPending} tabIndex={0} style={{ opacity: live?.previewPending || live?.previewFailed ? 0.55 : 1, transition: 'opacity .2s' }}><div className="preview-balance-plot">
              <span style={{ position: 'relative', display: 'block', height: H_CH, marginTop: 44 }}>
                {/* 0원 선 */}
                <span aria-hidden="true" style={{
                  position: 'absolute', left: 0, right: 0, top: zeroY, borderTop: '1px solid var(--line-strong)'
                }} />
                <span style={{
                  position: 'absolute', left: 0, top: zeroY + 2, zIndex: 2,
                  font: 'var(--fw-bold) 9px/1 var(--font-num)', color: 'var(--text-muted)'
                }}>0</span>
                <span style={{ position: 'absolute', inset: 0, display: 'grid', gridTemplateColumns: 'repeat(12, 1fr)' }}>
                  {curve.map((v, k) => {
                    const bad = (goalOnBalance && below(v, k)) || v < 0;
                    const neg = v < 0;
                    const h = Math.max(3, (Math.abs(v) / chSpan) * H_CH);
                    const tgtY = ((chTop - TGT[k]) / chSpan) * H_CH;
                    const shortfall = goalOnBalance ? Math.max(0, Math.round((TGT[k] - v) * 10000)) : 0;
                    const meaning = neg ? '마이너스 잔액' : shortfall > 0 ? '목표보다 ' + shortfall.toLocaleString('ko-KR') + '원 부족' : goalOnBalance ? '목표 달성' : '잔액 유지';
                    const barLabel = monthText(WHEN_MONTHS[k], k) + ' · 예상 잔액 ' + Math.round(v * 10000).toLocaleString('ko-KR') + '원 · ' + meaning;
                    return (
                      <span key={k} style={{ position: 'relative', height: '100%', padding: '0 4px', boxSizing: 'border-box' }}>
                        {goalOnBalance ? (
                          <span title={monthText(WHEN_MONTHS[k], k) + ' 목표 잔액 ' + Math.round(TGT[k] * 10000).toLocaleString('ko-KR') + '원'} style={{
                            position: 'absolute', left: 1, right: 1, top: tgtY, zIndex: 1,
                            borderTop: '1px dashed ' + (bad ? '#D92D20' : 'var(--line-strong)')
                          }} />
                        ) : null}
                        <span role="img" aria-label={barLabel} title={barLabel} style={{
                          position: 'absolute', left: 4, right: 4,
                          top: neg ? zeroY : zeroY - h, height: h,
                          borderRadius: neg ? '0 0 8px 8px' : '8px 8px 0 0',
                          background: bad ? '#D92D20' : k === lowM ? 'var(--ink-900)' : '#DFE2E7',
                          transition: 'height .32s cubic-bezier(.2,.8,.2,1), top .32s cubic-bezier(.2,.8,.2,1), background .2s'
                        }} />
                        <span style={{
                          position: 'absolute', left: 0, right: 0, textAlign: 'center', whiteSpace: 'nowrap',
                          top: neg ? zeroY + h + 4 : zeroY - h - 14,
                          font: 'var(--fw-bold) 10px/1 var(--font-num)', fontVariantNumeric: 'tabular-nums',
                          color: bad ? '#D92D20' : k === lowM ? 'var(--text-title)' : 'var(--text-muted)',
                          transition: 'top .32s cubic-bezier(.2,.8,.2,1)'
                        }}>{Math.round(v).toLocaleString('ko-KR')}</span>
                        {k === lowM || k === curve.indexOf(Math.max(...curve)) ? (
                          <span aria-hidden="true" style={{
                            position: 'absolute', left: '50%', top: -8, marginLeft: -1,
                            height: Math.max(0, (neg ? zeroY : zeroY - h - 20) + 8),
                            borderLeft: '2px dotted ' + (k === lowM ? '#D92D20' : 'var(--money-in)'),
                            transition: 'height .32s cubic-bezier(.2,.8,.2,1)'
                          }} />
                        ) : null}
                        {k === lowM || k === curve.indexOf(Math.max(...curve)) ? (
                          <span style={{
                            position: 'absolute', left: 0, right: 0, display: 'flex', justifyContent: 'center',
                            top: -34, zIndex: 3
                          }}>
                            <span style={{
                              position: 'relative', padding: '5px 10px', borderRadius: 10, whiteSpace: 'nowrap', boxSizing: 'border-box',
                              background: k === lowM ? '#D92D20' : 'var(--money-in)', color: 'var(--white)',
                              boxShadow: '0 4px 10px rgba(23,21,20,.14)',
                              font: 'var(--fw-bold) 10px/1.3 var(--font-ui)'
                            }}>
                              {k === lowM ? '가장 적은 달' : '가장 많은 달'}
                              <span aria-hidden="true" style={{
                                position: 'absolute', left: '50%', bottom: -4, marginLeft: -4,
                                width: 8, height: 8, borderRadius: 2, transform: 'rotate(45deg)',
                                background: k === lowM ? '#D92D20' : 'var(--money-in)'
                              }} />
                            </span>
                          </span>
                        ) : null}
                      </span>
                    );
                  })}
                </span>
              </span>

              {/* 달 이름 — 그래프 아래 눈금 */}
              <span style={{
                display: 'grid', gridTemplateColumns: 'repeat(12, 1fr)',
                marginTop: 8, paddingTop: 8, borderTop: '1px solid var(--line-soft)'
              }}>
                {curve.map((v, k) => (
                  <span key={k} style={{
                    textAlign: 'center', whiteSpace: 'nowrap',
                    font: 'var(--fw-' + (k === lowM ? 'bold' : 'regular') + ') 11px/1.2 var(--font-num)',
                    color: k === lowM ? 'var(--text-title)' : 'var(--text-muted)'
                  }}>{monthText(WHEN_MONTHS[k], k)}</span>
                ))}
              </span>
              </div></div> : <div role="status" style={{ minHeight: 232, display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', gap: 8, textAlign: 'center', color: 'var(--text-muted)' }}>
                <span style={{ display: 'inline-flex', color: 'var(--ink-300)' }}>{prototypeWindow.lineIcon('chart', 26)}</span>
                <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.5 var(--font-ui)', color: 'var(--text-title)' }}>아직 예상 잔액을 표시할 수 없어요</span>
                <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)' }}>계획은 유지돼요. 계산이 완료되면 12개월 예상 잔액을 여기에 보여드려요.</span>
              </div>}
        </div>

        <div className="placement-columns" style={{ flex: 1, minHeight: 0, display: 'grid', gridTemplateColumns: '300px minmax(0, 1fr)', gap: 16, alignItems: 'start' }}>

          {/* 왼쪽 기둥 — 스크롤해도 함께 따라오게 */}
          <div style={{
            display: 'flex', flexDirection: 'column', gap: 12, minWidth: 0,
            position: 'sticky', top: 16, alignSelf: 'start'
          }}>

          {/* 고른 카드 */}
          <div style={{
            display: 'flex', flexDirection: 'column', gap: 10, padding: '18px 16px 16px',
            background: 'var(--white)', borderRadius: 16, boxShadow: '0 1px 2px rgba(23,21,20,.06)'
          }}>
            <span style={{ display: 'flex', alignItems: 'baseline', gap: 8, padding: '0 4px' }}>
              <span style={{ flex: 1, font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>고른 카드</span>
              <span style={{ font: 'var(--fw-regular) 11px/1 var(--font-num)', color: 'var(--text-muted)' }}>{CARDS.length}장 · 고정 {lockCount}</span>
            </span>

            {snapNote ? <span role="status" style={{ padding: '8px 12px', borderRadius: 12, background: '#FFFBE0', font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: '#6B5B00' }}>{snapNote}</span> : null}

            <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
              {shown.map(n => {
                const on = sel === n;
                const lock = !!locks[n];
                const a = span[n]?.[0];
                const runs = runsOf(span, n), reps = runs.length, runLen = span[n] ? prototypeWindow.simRunLen(span, plans, n) : null;
                return (
                  <div className="placement-card" onClick={() => { setSel(n); if (live?.onEditEffects) editLiveEffects(n); else if (!live) setRipModal(n); }}  key={n}   style={{
                    all: 'unset', cursor: 'pointer', boxSizing: 'border-box',
                    display: 'flex', alignItems: 'center', gap: 10, padding: '12px 12px', borderRadius: 12,
                    background: on ? '#F4F5F7' : 'transparent',
                    boxShadow: on ? 'inset 0 0 0 1.5px var(--ink-900)' : 'inset 0 0 0 1px var(--line-soft)',
                    transition: 'background .14s, box-shadow .14s'
                  }}>
                    <button type="button" aria-label={live && !previewReady ? label(n) + ' 효과 편집' : undefined} disabled={!!live && (!live.onEditEffects || liveEffectsBlocked)} title={live && !live.onEditEffects ? LIVE_REASON : "눌러서 나비효과 고치기"} onClick={() => { setSel(n); if (live?.onEditEffects) editLiveEffects(n); else if (!live) setRipModal(n); }} style={{ all: 'unset', cursor: 'pointer',  flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 4 }}>
                      <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>{label(n)}</span>
                      {live?.amounts && <span style={{ font: 'var(--fw-bold) 11px/1.3 var(--font-num)', color: 'var(--text-body)' }}>
                        {live?.rateLabels?.[n] ?? (Number.isFinite(COST[n]) ? (COST[n] > 0 ? '+' : '') + COST[n].toLocaleString(undefined, { maximumFractionDigits: 4 }) + '만원' : '금액 확인 필요')}
                      </span>}
                      <span style={{ font: 'var(--fw-regular) 11px/1.3 var(--font-num)', color: 'var(--text-muted)' }}>
                        {!reps ? '실행 월을 정해주세요' : reps > 1 ? runLen + '달씩 ' + reps + '회 · ' + WHEN_MONTHS[a] + ' 시작'
                          : periodText(a, runs[0][1]) + ' · ' + runLen + '개월'}
                      </span>
                    </button>
                    <span aria-label={'나비효과 ' + (ripOnOf(n) ? '켜짐' : '꺼짐')} title={'나비효과 ' + (ripOnOf(n) ? '켜짐' : '꺼짐')} style={{
                      flex: '0 0 auto', width: 28, height: 28, borderRadius: 999, boxSizing: 'border-box',
                      display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
                      background: ripOnOf(n) ? '#FAE100' : '#F4F5F7',
                      color: ripOnOf(n) ? 'var(--text-title)' : 'var(--ink-300)'
                    }}>{prototypeWindow.lineIcon('butterfly', 15)}</span>
                    <button type="button"  onClick={e => { e.stopPropagation(); toggleLock(n); }}
                      disabled={!!live && !liveEditable} aria-pressed={lock} aria-label={label(n) + (lock ? ' 고정 해제' : ' 고정')} title={lock ? '고정 해제' : '이 카드 고정'} style={{ all: 'unset',
                        cursor: 'pointer', flex: '0 0 auto', width: 28, height: 28, borderRadius: 999,
                        display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
                        background: lock ? 'var(--brand)' : '#F4F5F7',
                        color: lock ? 'var(--white)' : 'var(--ink-300)'
                      }}>{prototypeWindow.lineIcon(lock ? 'lock' : 'unlock', 13)}</button>
                  </div>
                );
              })}
            </div>

            {pages > 1 ? (
              <span style={{ display: 'flex', alignItems: 'center', justifyContent: 'center', gap: 6, paddingTop: 2 }}>
                <button type="button" onClick={() => goPage(pg - 1)} disabled={pg === 0} aria-label="이전 카드" style={{
                  all: 'unset', cursor: pg === 0 ? 'default' : 'pointer', width: 28, height: 28, borderRadius: 999,
                  display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
                  background: '#F4F5F7', color: pg === 0 ? 'var(--ink-300)' : 'var(--text-body)',
                  font: 'var(--fw-bold) 12px/1 var(--font-ui)'
                }}>‹</button>
                <span style={{ display: 'inline-flex', gap: 5, alignItems: 'center' }}>
                  {Array.from({ length: pages }).map((_, p) => (
                    <button key={p} type="button" onClick={() => goPage(p)} aria-label={p + 1 + '번째 묶음'} style={{
                      all: 'unset', cursor: 'pointer', width: p === pg ? 18 : 7, height: 7, borderRadius: 999,
                      background: p === pg ? 'var(--ink-900)' : 'var(--line)', transition: 'width .18s'
                    }} />
                  ))}
                </span>
                <button type="button" onClick={() => goPage(pg + 1)} disabled={pg === pages - 1} aria-label="다음 카드" style={{
                  all: 'unset', cursor: pg === pages - 1 ? 'default' : 'pointer', width: 28, height: 28, borderRadius: 999,
                  display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
                  background: '#F4F5F7', color: pg === pages - 1 ? 'var(--ink-300)' : 'var(--text-body)',
                  font: 'var(--fw-bold) 12px/1 var(--font-ui)'
                }}>›</button>
              </span>
            ) : null}
          </div>

          </div>

          {/* 오른쪽 — 타임라인 · 잔액 · 나비효과 */}
          <div style={{ minWidth: 0, display: 'flex', flexDirection: 'column', gap: 16 }}>

          {/* 배치 도우미 — AI 추천 · 되돌리기 · 저장 */}
          <div style={{
            display: 'flex', flexDirection: 'column', gap: 12, padding: '16px 20px 18px',
            background: 'var(--white)', borderRadius: 16, boxShadow: '0 1px 2px rgba(23,21,20,.06)'
          }}>
            <span className="placement-recommendation-heading" style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
              <span style={{ flex: 1, minWidth: 0, display: 'flex', alignItems: 'baseline', gap: 8, flexWrap: 'wrap' }}>
                <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>AI 추천 배치</span>
                {recFresh && !live ? (
                  <span style={{
                    display: 'inline-flex', alignItems: 'center', gap: 5, whiteSpace: 'nowrap', boxSizing: 'border-box',
                    padding: '4px 9px', borderRadius: 999, background: '#FFFBE0',
                    font: 'var(--fw-bold) 10px/1.3 var(--font-ui)', color: '#6B5B00',
                    animation: 'lfFadeSoft 1.7s ease both'
                  }}>방금 다시 계산했어요</span>
                ) : (
                  <span style={{ font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>
                    {live ? '계산해 둔 유형별 1등을 바로 보여줘요' : '배치를 고치면 바로 다시 계산해요'}
                  </span>
                )}
              </span>

              <span style={{ display: 'inline-flex', alignItems: 'center', gap: 8, flex: '0 0 auto' }}>
                {/* live — 잠금이 바뀌었을 때만 켜지는 다시 찾기 · 색은 '가장 많은 달' 말풍선과 같다 (Spec 2026-09-25 F-8) */}
                {live ? (() => {
                  const off = !liveEditable || !!researchReason;
                  const rest = off ? 'none' : '0 4px 0 #095C3C, 0 8px 16px rgba(14,122,80,.24)';
                  return (
                    <button type="button" disabled={off} onClick={() => live.onResearch?.({ span, locks })}
                      onMouseDown={e => { if (off) return; e.currentTarget.style.transform = 'translateY(3px)'; e.currentTarget.style.boxShadow = '0 1px 0 #095C3C'; }}
                      onMouseUp={e => { e.currentTarget.style.transform = 'none'; e.currentTarget.style.boxShadow = rest; }}
                      onMouseLeave={e => { e.currentTarget.style.transform = 'none'; e.currentTarget.style.boxShadow = rest; }}
                      style={{
                        all: 'unset', cursor: off ? 'default' : 'pointer', boxSizing: 'border-box', whiteSpace: 'nowrap',
                        display: 'inline-flex', alignItems: 'center', padding: '11px 16px', borderRadius: 12,
                        background: off ? '#DFE2E7' : 'var(--money-in)', color: off ? 'var(--ink-300)' : 'var(--white)',
                        boxShadow: rest, font: 'var(--fw-bold) 12px/1 var(--font-ui)',
                        transition: 'transform .12s, box-shadow .12s'
                      }}>다시 최적 경우의수 찾기</button>
                  );
                })() : null}

                <button type="button" onClick={save} disabled={!!live && !liveEditable} title={live ? '지금 판을 버전으로 남겨요. 이 브라우저에만 보관돼요.' : '현재 화면에서만 쓸 배치 메모를 남겨요'}
                  onMouseDown={e => { e.currentTarget.style.transform = 'translateY(3px)'; e.currentTarget.style.boxShadow = '0 1px 0 var(--brand-deep)'; }}
                  onMouseUp={e => { e.currentTarget.style.transform = 'none'; e.currentTarget.style.boxShadow = '0 4px 0 var(--brand-deep), 0 8px 16px rgba(232,68,44,.24)'; }}
                  onMouseLeave={e => { e.currentTarget.style.transform = 'none'; e.currentTarget.style.boxShadow = '0 4px 0 var(--brand-deep), 0 8px 16px rgba(232,68,44,.24)'; }}
                  style={{
                    all: 'unset', cursor: 'pointer', boxSizing: 'border-box', whiteSpace: 'nowrap', marginLeft: 6,
                    display: 'inline-flex', alignItems: 'center', gap: 7, padding: '11px 16px', borderRadius: 12,
                    background: 'var(--brand)', color: 'var(--white)',
                    boxShadow: '0 4px 0 var(--brand-deep), 0 8px 16px rgba(232,68,44,.24)',
                    font: 'var(--fw-bold) 12px/1 var(--font-ui)',
                    transition: 'transform .12s, box-shadow .12s'
                  }}>
                  <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.9"
                    strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" style={{ flex: '0 0 auto' }}>
                    <path d="M5 4h11l3 3v13H5z" /><path d="M9 4v6h6V4" /><path d="M8 20v-5h8v5" />
                  </svg>
                  지금 배치 저장
                </button>
              </span>
            </span>

            <span style={{ display: 'flex', gap: 10 }}>
              {RECS.map((r, i) => {
                const on = recPick === i;
                return (
                  <button type="button" key={r.key} aria-pressed={live ? on : undefined} disabled={!!live && (!live.recs?.[r.key] || !liveEditable)} title={live ? live.recReasons?.[r.key] ?? undefined : undefined} onClick={() => live ? applyLiveRec(r.key) : setRecLoad({ i: i, label: r.label })}
                    onMouseDown={e => { e.currentTarget.style.transform = 'translateY(2px)'; }}
                    onMouseUp={e => { e.currentTarget.style.transform = 'none'; }}
                    onMouseLeave={e => { e.currentTarget.style.transform = 'none'; }}
                    style={{
                      all: 'unset', cursor: 'pointer', boxSizing: 'border-box', flex: 1, minWidth: 0,
                      display: 'flex', alignItems: 'center', gap: 12, padding: '13px 14px', borderRadius: 14,
                      background: on ? 'var(--ink-900)' : 'var(--white)',
                      color: on ? 'var(--white)' : 'var(--text-title)',
                      boxShadow: on ? '0 3px 0 #000, 0 8px 18px rgba(23,21,20,.18)' : 'inset 0 0 0 1px var(--line), 0 2px 0 #EDEAE4',
                      transition: 'transform .12s, box-shadow .16s, background .16s'
                    }}>
                    <span style={{ flex: '0 0 auto', font: 'var(--fw-bold) 13px/1.2 var(--font-ui)', whiteSpace: 'nowrap' }}>{r.label}</span>
                    <span style={{
                      flex: 1, minWidth: 0, font: 'var(--fw-regular) 11px/1.4 var(--font-ui)',
                      color: on ? 'rgba(255,255,255,.7)' : 'var(--text-muted)',
                      overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap'
                    }}>{r.why}</span>
                    {liveStale && live.recs?.[r.key] ? <span style={{
                      flex: '0 0 auto', padding: '4px 8px', borderRadius: 8, whiteSpace: 'nowrap',
                      background: on ? 'rgba(255,255,255,.16)' : '#FFFBE0', color: on ? 'var(--white)' : '#6B5B00',
                      font: 'var(--fw-bold) 10px/1 var(--font-ui)'
                    }}>이전 조건 추천</span> : null}
                    <span style={{
                      flex: '0 0 auto', padding: '6px 11px', borderRadius: 9, whiteSpace: 'nowrap', boxSizing: 'border-box',
                      background: on ? 'rgba(255,255,255,.16)' : '#F4F5F7',
                      color: on ? 'var(--white)' : 'var(--text-body)',
                      font: 'var(--fw-bold) 11px/1 var(--font-ui)'
                    }}>{on ? '적용 중' : '적용'}</span>
                  </button>
                );
              })}
            </span>

            {/* live — 다시 찾기가 막힌 이유는 글로 보인다 (Spec 2026-09-25 F-14) */}
            {live ? (
              <span role="status" style={{ font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>
                {[...new Set([...(researchReason && !CARDS.some(n => (live.candidates?.[n]?.length ?? 0) > 0) ? [] : [researchReason]), ...REC_DEFS.map(d => live.recReasons?.[d[0]])].filter(Boolean))].join(' ')}
              </span>
            ) : null}

            {saves.length ? (
              <span style={{
                display: 'flex', alignItems: 'center', gap: 8,
                paddingTop: 10, borderTop: '1px solid var(--line-soft)'
              }}>
                <span style={{ font: 'var(--fw-bold) 11px/1 var(--font-ui)', color: 'var(--text-muted)', whiteSpace: 'nowrap', flex: '0 0 auto' }}>{live ? '저장한 배치' : '배치 메모'}</span>
                <span style={{ flex: 1, minWidth: 0, display: 'flex', alignItems: 'center', gap: 8, overflowX: 'auto', paddingBottom: 2 }}>
                {saves.map(sv => {
                  const on = vAct === sv.id;
                  return (
                    <span key={sv.id} onMouseEnter={() => setHover(sv.id)} onMouseLeave={() => setHover(null)}
                      style={{ position: 'relative', display: 'inline-flex' }}>
                      <button type="button" onClick={() => restore(sv)}
                        title={'입력 기준 ' + sv.basis + ' · 현재 금액·효과로 배치를 다시 확인해요'} style={{
                          all: 'unset', cursor: 'pointer', boxSizing: 'border-box', whiteSpace: 'nowrap',
                          display: 'inline-flex', alignItems: 'center', padding: '7px 26px 7px 12px', borderRadius: 11,
                          background: on ? 'var(--ink-900)' : 'var(--white)',
                          color: on ? 'var(--white)' : 'var(--text-body)',
                          boxShadow: on ? '0 2px 0 #000' : 'inset 0 0 0 1px var(--line)',
                          font: 'var(--fw-bold) 12px/1 var(--font-ui)'
                        }}>{live ? '버전 ' : '메모 '}{sv.id}</button>
                      <button type="button" aria-label={(live ? '배치 버전 ' : '배치 메모 ') + sv.id + ' 삭제'}
                        onClick={() => { dispatchLayout({ type: 'remove', id: sv.id }); setHover(null); }}
                        style={{
                          all: 'unset', cursor: 'pointer', position: 'absolute', top: 6, right: 7,
                          width: 15, height: 15, borderRadius: 999,
                          display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
                          background: hover === sv.id ? (vAct === sv.id ? 'rgba(255,255,255,.22)' : '#EDEEF0') : 'transparent',
                          color: vAct === sv.id ? 'var(--white)' : 'var(--text-muted)',
                          font: 'var(--fw-regular) 12px/1 var(--font-ui)'
                        }}>×</button>
                    </span>
                  );
                })}
                </span>
              </span>
            ) : null}
            {live && (saves.length || live.versionsNote) ? (
              <span style={{ font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>
                {live.versionsNote ?? '저장한 배치는 이 브라우저에만 보관돼요.'}
              </span>
            ) : null}
            {layout.error && <span role="alert" style={{ fontSize: 12 }}>{layout.error}</span>}
          </div>

            <div style={{
              display: 'flex', flexDirection: 'column', padding: '18px 20px 20px',
              background: 'var(--white)', borderRadius: 16, boxShadow: '0 1px 2px rgba(23,21,20,.06)',
              opacity: busy ? 0.5 : 1, transition: 'opacity .3s'
            }}>
              <span style={{ display: 'flex', alignItems: 'baseline', gap: 10, paddingBottom: 14 }}>
                <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>1년 배치</span>
                {/* 조작 안내는 화면에서 빼고 스크린리더에만 남긴다 — 카드의 aria-describedby 가 이 글을 읽는다 */}
                <span id="placement-keyboard-help" style={live && !liveEditable ? { flex: 1, font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: 'var(--text-muted)' } : { position: 'absolute', width: 1, height: 1, overflow: 'hidden', clip: 'rect(0 0 0 0)', whiteSpace: 'nowrap' }}>
                  {live && !liveEditable ? LIVE_REASON : live ? '카드를 누르면 고정하거나 풀 수 있어요. 끌면 그 자리에 고정돼요. 첫 회차 카드에서 ← → 키로도 옮길 수 있어요.' : '카드를 끌거나, 첫 회차 카드에서 ← → 키로 시작 달을 옮겨보세요.'}
                </span>
              </span>

              <span className="placement-timeline-scroll" ref={timeline} role="region" aria-label="1년 배치 스크롤" tabIndex={0} style={{ display: 'block', overflowX: 'auto', overflowY: 'hidden', paddingBottom: 2 }}>
              <span className="placement-year-grid" style={{ display: 'block', minWidth: 720 }}>
              <span style={{ display: 'grid', gridTemplateColumns: 'repeat(12, 1fr)', paddingBottom: 6 }}>
                {WHEN_MONTHS.map((m, k) => (
                  <span key={m} style={{
                    textAlign: 'center',
                    font: 'var(--fw-' + (k === lowM ? 'bold' : 'regular') + ') 11px/1 var(--font-ui)',
                    color: k === lowM ? 'var(--text-title)' : 'var(--text-muted)', whiteSpace: 'nowrap'
                  }}>{monthText(m, k)}</span>
                ))}
              </span>

              <span style={{
                display: 'flex', flexDirection: 'column', gap: 6, padding: '8px 0 12px',
                maxHeight: openLanes ? 236 : 'none', overflowY: openLanes ? 'auto' : 'visible'
              }}>
                {laneShown.map((lane, li) => {
                  const ripList = lane.filter(n => ripOnOf(n));
                  /* live 띠는 첫 실행 기준 상대값이다 — 지금 보이는 카드 자리(끄는 중 포함)에 더해 그리고, 8월에서 자른다.
                     1년 밖에서 시작하는 효과는 띠 대신 안내 칩 하나로 알린다 (BR-047 · Spec §C) */
                  const liveBands = live ? lane.flatMap(n => {
                    const a = (runsOf(shownSpan, n)[0] || [])[0];
                    if (a == null) return [];
                    const all = (live.effectBands?.[n] ?? []).map(band => ({ ...band, card: n, a, from: a + band.startOffset, to: Math.min(11, a + band.endOffset), clipped: a + band.endOffset > 11 }));
                    const inside = all.filter(band => band.from <= 11);
                    return inside.length < all.length ? [...inside, { id: 'outside', card: n, a, outside: true }] : inside;
                  }) : [];
                  const laneH = Math.max(62, 36 + (live ? liveBands.length : ripList.length) * 24);
                  return (
                  <span key={li}
                    style={{ position: 'relative', display: 'grid', gridTemplateColumns: 'repeat(12, 1fr)', height: laneH, flex: '0 0 auto' }}>
                    {WHEN_MONTHS.map((m, k) => {
                      const target = dragPreview && lane.includes(dragPreview.card) && k >= shownSpan[dragPreview.card][0] && k <= shownSpan[dragPreview.card][1];
                      return (
                      <span key={m}
                        style={{
                          margin: '0 2px', height: 30, borderRadius: 8,
                          background: target ? '#E4E7EB' : '#F4F5F7',
                          outline: target ? '1px dashed var(--line-strong)' : 'none', outlineOffset: -1,
                          transition: 'background .16s'
                        }} />
                      );
                    })}
                    {lane.map(n => {
                      const on = sel === n;
                      const lock = !!locks[n];
                      const SHADES = ['#171514', '#3E4450', '#6B717C', '#A4AAB4'];
                      const dragging = dragPreview?.card === n;
                      return runsOf(shownSpan, n).map(([a, b], ri) => (
                        <button type="button" disabled={!!live && !liveEditable} title={live && !liveEditable ? LIVE_REASON : undefined} data-placement-card={ri === 0 ? n : undefined} aria-label={label(n) + ' 배치 ' + (ri + 1) + '회차 · ' + WHEN_MONTHS[a] + '–' + WHEN_MONTHS[b] + (lock ? ' · 고정' : '')} aria-describedby="placement-keyboard-help" onKeyDown={e => {
                          if (e.key === 'Escape' && pointerDrag.current) { cancelDrag(); return; }
                          if (ri !== 0 || (e.key !== 'ArrowLeft' && e.key !== 'ArrowRight')) return;
                          e.preventDefault();
                          keyboardTarget.current = null;
                          if (lock && !live) return;
                          const [from, to] = span[n];
                          const next = Math.max(0, Math.min(11 - (to - from), from + (e.key === 'ArrowRight' ? 1 : -1)));
                          if (next === from) return;
                          keyboardTarget.current = n;
                          setOpenLanes(true);
                          move(n, next);
                        }} key={n + '-' + ri}
                          onPointerDown={e => {
                            skipClick.current = false;
                            if (e.button !== 0 || ri !== 0 || (lock && !live) || (live && !liveEditable)) return;
                            const col = e.currentTarget.parentElement.getBoundingClientRect().width / 12;
                            if (!(col > 0)) return;
                            pointerDrag.current = { card: n, x: e.clientX, from: span[n][0], col, moved: false };
                            e.currentTarget.setPointerCapture?.(e.pointerId);
                          }}
                          onPointerMove={e => {
                            const d = pointerDrag.current;
                            if (!d || d.card !== n) return;
                            const dx = e.clientX - d.x;
                            /* 4px 미만은 클릭이다 — 클릭은 live 에서 고정·해제, 예시 화면에서 나비효과 모달이다 (FR-SCN-021) */
                            if (!d.moved && Math.abs(dx) < 4) return;
                            d.moved = true;
                            setDragPreview({ card: n, start: clampStart(n, d.from + Math.round(dx / d.col)) });
                          }}
                          onPointerUp={e => {
                            const d = pointerDrag.current;
                            cancelDrag();
                            if (!d || d.card !== n || !d.moved) return;
                            skipClick.current = true;
                            const to = clampStart(n, d.from + Math.round((e.clientX - d.x) / d.col));
                            if (to !== span[n][0]) move(n, to);
                          }}
                          onPointerCancel={cancelDrag}
                          onLostPointerCapture={() => { if (pointerDrag.current?.card === n) cancelDrag(); }}
                          onClick={() => {
                            if (skipClick.current) { skipClick.current = false; return; }
                            /* live 는 누르면 고정·해제한다 — 나비효과는 노란 띠에서 고친다 */
                            setSel(n); setRipOpen(0); if (live) toggleLock(n); else setRipModal(n);
                          }}
                          style={{ all: 'unset', touchAction: 'pan-y',
                            position: 'absolute', top: 0, height: 30, zIndex: on ? 4 : 1,
                            left: 'calc(' + (a / 12) * 100 + '% + 2px)',
                            width: 'calc(' + ((b - a + 1) / 12) * 100 + '% - 4px)',
                            display: 'flex', alignItems: 'center', gap: 6, padding: '0 11px', boxSizing: 'border-box',
                            cursor: lock && !live ? 'default' : ri === 0 ? 'grab' : 'pointer', borderRadius: 8,
                            background: lock ? 'var(--brand)' : SHADES[ri % SHADES.length],
                            boxShadow: on ? '0 0 0 2px var(--white), 0 0 0 4px var(--ink-900)' : '0 1px 3px rgba(23,21,20,.16)',
                            color: !lock && ri % 4 === 3 ? 'var(--ink-900)' : 'var(--white)',
                            opacity: dragging ? 0.6 : 1,
                            transition: dragging ? 'box-shadow .16s' : 'left .28s cubic-bezier(.2,.8,.2,1), width .28s cubic-bezier(.2,.8,.2,1), box-shadow .16s'
                          }}>
                          {lock && ri === 0 ? <span style={{ display: 'inline-flex', flex: '0 0 auto' }}>{prototypeWindow.lineIcon('lock', 11)}</span> : null}
                          <span style={{
                            flex: 1, minWidth: 0, font: 'var(--fw-bold) 11px/1.3 var(--font-ui)',
                            whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis'
                          }}>{label(n)}</span>
                        </button>
                      ));
                    })}
                    {/* live 나비효과 — 카드 첫 실행 달에서 ㄱ자 점선으로 띠까지 잇는다. 띠는 글자 폭 알약 + 기간 점선 화살표 (Spec §B) */}
                    {liveBands.map((band, index) => {
                      const a = band.a;
                      const top = 36 + index * 24;
                      const legX = ((a + 0.5) / 12) * 100;
                      const fade = band.card === sel ? 1 : 0.6;
                      const line = '1.5px dashed #C9B400';
                      if (band.outside) return (
                        <React.Fragment key={band.card + ':outside'}>
                          <span aria-hidden="true" style={{ position: 'absolute', top: 30, height: top - 30, left: 'calc(' + legX + '% - 1px)', borderLeft: '1.5px dashed var(--line-strong)', pointerEvents: 'none', opacity: fade }} />
                          <button type="button" disabled={liveEffectsBlocked} onClick={() => editLiveEffects(band.card)}
                            aria-label={label(band.card) + ' 나비효과가 1년 밖에서 시작돼 이번 계산에서 빠져요'}
                            style={{
                              all: 'unset', cursor: 'pointer', position: 'absolute', zIndex: 2, top, height: 20, boxSizing: 'border-box',
                              ...(a > 7 ? { right: 3 } : { left: 'calc(' + (a / 12) * 100 + '% + 3px)' }),
                              display: 'inline-flex', alignItems: 'center', gap: 5, padding: '0 8px',
                              background: '#F4F5F7', border: '1.5px dashed var(--line-strong)', borderRadius: 6, whiteSpace: 'nowrap',
                              font: 'var(--fw-bold) 11px/1 var(--font-ui)', color: 'var(--text-body)', opacity: fade
                            }}>
                            {prototypeWindow.lineIcon('butterfly', 12)}나비효과가 1년 밖에서 시작돼 이번 계산에서 빠져요
                          </button>
                        </React.Fragment>
                      );
                      return (
                        <React.Fragment key={band.card + ':' + band.id}>
                          <span aria-hidden="true" style={{ position: 'absolute', top: 30, height: (band.from > a ? top + 10 : top) - 30, left: 'calc(' + legX + '% - 1px)', borderLeft: line, pointerEvents: 'none', opacity: fade }} />
                          {band.from > a ? (
                            <span aria-hidden="true" style={{ position: 'absolute', top: top + 10, left: 'calc(' + legX + '% - 1px)', width: 'calc(' + ((band.from - a - 0.5) / 12) * 100 + '% + 4px)', borderTop: line, pointerEvents: 'none', opacity: fade }} />
                          ) : null}
                          <span aria-hidden="true" style={{ position: 'absolute', top: top + 6, height: 8, left: 'calc(' + (band.from / 12) * 100 + '% + 3px)', width: 'calc(' + ((band.to - band.from + 1) / 12) * 100 + '% - 6px)', display: 'flex', alignItems: 'center', pointerEvents: 'none', opacity: fade }}>
                            <span style={{ flex: 1, minWidth: 0, borderTop: line }} />
                            <span style={{ flex: '0 0 auto', width: 0, height: 0, borderTop: '4px solid transparent', borderBottom: '4px solid transparent', borderLeft: '6px solid #C9B400' }} />
                          </span>
                          <button type="button" disabled={liveEffectsBlocked} onClick={() => editLiveEffects(band.card)}
                            aria-label={label(band.card) + ' 나비효과, ' + band.label + ', ' + WHEN_MONTHS[band.from] + '부터 ' + WHEN_MONTHS[band.to] + '까지' + (band.clipped ? ', ' + WHEN_MONTHS[band.to] + ' 이후는 계산에서 빠져요' : '')}
                            style={{
                              all: 'unset', cursor: 'pointer', position: 'absolute', zIndex: 2, top, height: 20, boxSizing: 'border-box',
                              left: 'calc(' + (band.from / 12) * 100 + '% + 3px)', display: 'inline-flex', alignItems: 'center', gap: 5, padding: '0 8px',
                              background: '#FAE100', border: '1.5px solid #C9B400', borderRadius: 6, whiteSpace: 'nowrap',
                              font: 'var(--fw-bold) 11px/1 var(--font-num)', color: '#4A3E00', opacity: fade
                            }}>
                            {prototypeWindow.lineIcon('butterfly', 12)}{band.label}
                          </button>
                        </React.Fragment>
                      );
                    })}
                    {/* 나비효과 — 켜진 카드마다 아이콘과 비율만 담은 노란 띠 */}
                    {lane.map(n => {
                      if (live || !ripOnOf(n)) return null;
                      const cfg = prototypeWindow.ripCfgOf(n, rip);
                      const rs = ['up', 'down']
                        .filter(sd => cfg[sd].pct > 0)
                        .map(sd => prototypeWindow.ripRange(span, plans, n, rip, sd))
                        .filter(Boolean);
                      if (!rs.length) return null;
                      const from = Math.min.apply(null, rs.map(r => r[0]));
                      const to = Math.max.apply(null, rs.map(r => r[1]));
                      const start = runsOf(span, n)[0][0];
                      const legX = ((start + 0.5) / 12) * 100;
                      const row = Math.max(0, ripList.indexOf(n));
                      const boxTop = 36 + row * 24;
                      return (
                        <React.Fragment key={n + '-rip'}>
                          <span aria-hidden="true" style={{
                            position: 'absolute', top: 30, height: boxTop - 30, pointerEvents: 'none',
                            left: 'calc(' + legX + '% - 1px)', borderLeft: '1.5px dashed #C9B400'
                          }} />
                          <span style={{
                            position: 'absolute', top: boxTop, height: 20, boxSizing: 'border-box',
                            left: 'calc(' + (from / 12) * 100 + '% + 3px)',
                            width: 'calc(' + ((to - from + 1) / 12) * 100 + '% - 6px)',
                            display: 'flex', alignItems: 'center', opacity: n === sel ? 1 : 0.6,
                            transition: 'left .28s cubic-bezier(.2,.8,.2,1), width .28s cubic-bezier(.2,.8,.2,1), opacity .16s'
                          }}>
                          <button type="button"
                            onClick={e => { e.stopPropagation(); setSel(n); if (live?.onEditEffects) editLiveEffects(n); else if (!live) setRipModal(n); }}
                            /* 이름에 카드명·효과·기간을 모두 담는다 (S15P21A308-463).
                               띠 안의 글자는 `+12%` 뿐이라 접근 가능한 이름이 비율만 됐다 —
                               카드명은 title 에만 있었고, 내용이 있는 버튼에서 title 은 이름으로
                               쓰이지 않는다. 가로로 밀린 타임라인에서는 색·위치 단서도 없어
                               어느 카드의 효과인지 알 수 없었다.
                               aria-label 은 안쪽 글자를 덮으므로 **값을 이름에 포함**해야
                               보이는 정보가 사라지지 않는다. down 은 화면에 `−` 로 보이지만
                               계약상 지출 증가다 (EXPENSE_RATE_CHANGE · INCREASE). */
                            aria-label={ripBandLabel(n, cfg, from, to)}
                            title={ripBandLabel(n, cfg, from, to)} style={{ all: 'unset',
                            cursor: 'pointer', flex: '0 0 auto', height: 20, borderRadius: 6, boxSizing: 'border-box',
                            display: 'inline-flex', alignItems: 'center', gap: 6, padding: '0 8px',
                            background: '#FAE100', border: '1.5px solid #C9B400'
                          }}>
                            <svg width="12" height="12" viewBox="0 0 24 24" aria-hidden="true" style={{ flex: '0 0 auto' }}>
                              <g fill="none" stroke="#4A3E00" strokeWidth="1.7" strokeLinejoin="round" strokeLinecap="round">
                                <path d="M12 8v9" />
                                <path d="M12 9C9.6 4.6 4 3.6 3.2 7.4c-.8 3.8 3.4 5 4.4 5.6-2 .3-4 1.6-3.4 3.6.7 2.2 5.8 1.6 7.8-3.6" />
                                <path d="M12 9c2.4-4.4 8-5.4 8.8-1.6.8 3.8-3.4 5-4.4 5.6 2 .3 4 1.6 3.4 3.6-.7 2.2-5.8 1.6-7.8-3.6" />
                              </g>
                            </svg>
                            <span style={{ display: 'flex', gap: 7, flex: '0 0 auto' }}>
                              {cfg.up.pct > 0 ? (
                                <span style={{ font: 'var(--fw-bold) 11px/1 var(--font-num)', color: '#1A6B47' }}>+{cfg.up.pct}%</span>
                              ) : null}
                              {cfg.down.pct > 0 ? (
                                <span style={{ font: 'var(--fw-bold) 11px/1 var(--font-num)', color: '#9E1C13' }}>−{cfg.down.pct}%</span>
                              ) : null}
                            </span>
                          </button>
                          {/* 적용되는 남은 기간 — 점선 화살표 */}
                          <span aria-hidden="true" style={{ flex: 1, minWidth: 0, height: 0, borderTop: '1.5px dashed #C9B400' }} />
                          <span aria-hidden="true" style={{
                            flex: '0 0 auto', width: 0, height: 0,
                            borderTop: '4px solid transparent', borderBottom: '4px solid transparent',
                            borderLeft: '6px solid #C9B400'
                          }} />
                          </span>
                        </React.Fragment>
                      );
                    })}
                  </span>
                  );
                })}
              </span>

              <span style={{ display: 'flex', alignItems: 'center', gap: 8, padding: '2px 0 8px' }}>
                <span style={{ width: 16, height: 9, borderRadius: 4, background: '#FAE100', border: '1.5px solid #C9B400', boxSizing: 'border-box' }} />
                <span style={{ font: 'var(--fw-regular) 10px/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>
                  노란 박스는 나비효과가 켜진 카드예요. 점선 화살표는 그 효과가 이어지는 기간이에요. 박스를 누르면 바로 고칠 수 있어요.
                </span>
              </span>

              </span>
              </span>

              {lanes.length > LANE_CAP ? (
                <button type="button" onClick={() => setOpenLanes(v => !v)} style={{
                  all: 'unset', cursor: 'pointer', alignSelf: 'center', padding: '8px 16px', borderRadius: 999,
                  background: '#F4F5F7', font: 'var(--fw-bold) 11px/1 var(--font-ui)', color: 'var(--text-body)'
                }}>{openLanes ? '줄 접기' : '카드 ' + hiddenCards + '장 더 보기'}</button>
              ) : null}

            </div>

            {/* 나비효과 — 카드 하나에 박스 하나, 오르는 쪽과 나가는 쪽을 각각 정합니다 */}
            {/* 나비효과 — 배치표에서 카드를 누를면 바로 띄는 모달 */}
            {(() => {
              if (live || !ripModal || !CARDS.includes(ripModal)) return null;
              const name = ripModal;
              const agg = prototypeWindow.ripAgg(name);
              const cfg = prototypeWindow.ripCfgOf(name, rip);
              const upSum = prototypeWindow.ripSideSum(span, plans, name, rip, 'up');
              const downSum = prototypeWindow.ripSideSum(span, plans, name, rip, 'down');
              const rangeText = side => {
                const r = prototypeWindow.ripRange(span, plans, name, rip, side);
                if (!r) return '—';
                return WHEN_MONTHS[r[0]] + ' ~ ' + WHEN_MONTHS[r[1]];
              };
              const net = upSum == null || downSum == null ? null : upSum + downSum;
              /* 분모를 모르면 금액 대신 미제공을 보여준다 (BR-034 · twin.md TWIN-05). */
              const manWon = v => (v == null ? '—' : (v > 0 ? '+' : '') + v.toLocaleString() + '만원');
              const adviceNote = { font: 'var(--fw-regular) 12px/1.5 var(--font-ui)', color: 'var(--text-muted)' };
              const renderSide = ({ side, sign, col, bg, edge }) => {
                const c = cfg[side];
                const a = agg[side] || {};
                const sum = side === 'up' ? upSum : downSum;
                const set = patch => { if (cfg.on) editRip(name, side, patch); };
                const r0 = prototypeWindow.ripRange(span, plans, name, rip, side) || [runsOf(span, name)[0][0], 11];
                const cur = [r0[0], r0[1]];
                const renderMonthPick = ({ val, onPick, min, label }) => (
                  <select aria-label={label} value={val} disabled={!cfg.on} onChange={e => onPick(Number(e.target.value))} style={{
                    flex: 1, minWidth: 0, cursor: cfg.on ? 'pointer' : 'default', appearance: 'none', textAlign: 'center',
                    padding: '10px 8px', borderRadius: 10, border: '1px solid ' + edge, boxSizing: 'border-box',
                    background: 'var(--white)', color: 'var(--text-title)',
                    font: 'var(--fw-bold) 13px/1 var(--font-ui)'
                  }}>
                    {WHEN_MONTHS.map((m, k) => (
                      min != null && k < min ? null : <option key={m} value={k}>{m}</option>
                    ))}
                  </select>
                );
                const renderBump = ({ lab, fn, off }) => (
                  <button type="button" disabled={off || !cfg.on} aria-label={(sign > 0 ? '매출' : '지출') + ' 효과 비율 ' + (lab === '+' ? '늘리기' : '줄이기')} onClick={() => { if (!off && cfg.on) fn(); }} style={{ all: 'unset',
                    cursor: off || !cfg.on ? 'default' : 'pointer', flex: '0 0 auto', width: 32, height: 32, borderRadius: 999,
                    display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
                    background: off ? '#F4F5F7' : 'var(--white)',
                    border: '1px solid ' + (off ? 'transparent' : edge),
                    font: 'var(--fw-bold) 16px/1 var(--font-ui)', color: off ? 'var(--ink-300)' : 'var(--text-title)'
                  }}>{lab}</button>
                );
                return (
                  <span style={{
                    flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 16,
                    padding: 20, borderRadius: 18, boxSizing: 'border-box',
                    background: cfg.on ? bg : '#F7F8FA',
                    opacity: cfg.on ? 1 : 0.55, transition: 'opacity .16s, background .16s'
                  }}>
                    <span style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                      <span style={{ display: 'inline-flex', alignItems: 'center', gap: 6 }}>
                        <span aria-hidden="true" style={{ width: 7, height: 7, borderRadius: 999, background: col, flex: '0 0 auto' }} />
                        <span style={{ font: 'var(--fw-bold) 12px/1 var(--font-ui)', color: col }}>
                          {sign > 0 ? '매출이 늘어요' : '지출이 늘어요'}
                        </span>
                      </span>
                      <span style={{
                        font: '700 30px/1.05 var(--font-num)', fontVariantNumeric: 'tabular-nums', letterSpacing: '-.02em',
                        color: cfg.on ? col : 'var(--ink-300)'
                      }}>{manWon(sum)}</span>
                      <span style={{ font: 'var(--fw-regular) 11px/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>
                        1년 합계 · {WHEN_MONTHS[cur[0]]}~{WHEN_MONTHS[cur[1]]}
                      </span>
                    </span>

                    <span style={{ display: 'flex', flexDirection: 'column', gap: 12, paddingTop: 16, borderTop: '1px solid ' + edge }}>
                      <span style={{ display: 'flex', flexDirection: 'column', gap: 7 }}>
                        <span style={{ font: 'var(--fw-regular) 11px/1 var(--font-ui)', color: 'var(--text-muted)' }}>
                          {sign > 0 ? '기본 예상 매출의 몇 %만큼' : '기본 예상 대상 운영비의 몇 %만큼'}
                        </span>
                        <span style={{
                          display: 'flex', alignItems: 'center', gap: 8, padding: 4, borderRadius: 12,
                          background: 'var(--white)', border: '1px solid ' + edge, boxSizing: 'border-box'
                        }}>
                          {renderBump({ lab: "−", off: c.pct == null || c.pct <= 0, fn: () => set({ pct: Math.max(0, c.pct - 1) }) })}
                          {/* 비워 두면 미입력이다. 0 과 다르며, 켠 채로 두면 실행을 막는다 (FR-SCN-014). */}
                          <span style={{
                            flex: 1, minWidth: 0, display: 'flex', alignItems: 'center', justifyContent: 'center',
                            font: 'var(--fw-bold) 18px/1 var(--font-num)', fontVariantNumeric: 'tabular-nums',
                            color: cfg.on ? col : 'var(--ink-300)'
                          }}>
                            <span aria-hidden="true">{sign > 0 ? '+' : '−'}</span>
                            <input type="text" inputMode="numeric" disabled={!cfg.on} value={c.pct == null ? '' : String(c.pct)}
                              placeholder="—" aria-label={(sign > 0 ? '매출' : '지출') + ' 효과 비율 (%)'}
                              onChange={e => {
                                const t = e.target.value.trim();
                                if (t === '') { set({ pct: null }); return; }
                                if (!/^\d{1,2}$/.test(t)) return;
                                set({ pct: Math.min(60, Number(t)) });
                              }}
                              style={{
                                width: 44, minWidth: 0, textAlign: 'center', padding: 0, border: 'none', outline: 'none',
                                background: 'transparent', font: 'inherit', color: 'inherit'
                              }} />
                            <span aria-hidden="true">%</span>
                          </span>
                          {renderBump({ lab: "+", off: c.pct != null && c.pct >= 60, fn: () => set({ pct: c.pct == null ? 1 : Math.min(60, c.pct + 1) }) })}
                        </span>

                        {/* 합산 근거 — 무엇을 더해 그 숫자가 되는지 펼쳐 보여준다. 합계는 제안이고
                            누르는 순간이 확인이다. 확인 전에는 비어 있어 계산에 들어가지 않는다 (BR-042). */}
                        {a.parts && a.parts.length && (a.merged || a.parts.some(p => !p[2])) ? (
                          <span style={{ display: 'flex', flexDirection: 'column', gap: 6, paddingTop: 2 }}>
                            <span style={{ font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>
                              {a.parts.map(([t, p, base]) =>
                                t + ' ' + (sign > 0 ? '+' : '−') + p + '%' + (base ? '' : ' (기본 미적용)')
                              ).join(' · ')}
                            </span>
                            {a.merged ? (
                            <button type="button" disabled={!cfg.on} onClick={() => set({ pct: a.suggested })} style={{
                              all: 'unset', boxSizing: 'border-box', textAlign: 'center',
                              cursor: cfg.on ? 'pointer' : 'default', padding: '8px 10px', borderRadius: 10,
                              background: 'var(--white)', border: '1px solid ' + edge,
                              font: 'var(--fw-bold) 12px/1 var(--font-ui)', color: cfg.on ? col : 'var(--ink-300)'
                            }}>합계 {a.suggested}% 넣기</button>
                            ) : null}
                          </span>
                        ) : null}
                      </span>

                      <span style={{ display: 'flex', flexDirection: 'column', gap: 7 }}>
                        <span style={{ display: 'flex', alignItems: 'baseline', gap: 8 }}>
                          <span style={{ flex: 1, font: 'var(--fw-regular) 11px/1 var(--font-ui)', color: 'var(--text-muted)' }}>효과가 이어지는 기간</span>
                          <span style={{ font: 'var(--fw-bold) 11px/1 var(--font-ui)', color: 'var(--text-body)' }}>{cur[1] - cur[0] + 1}달</span>
                        </span>
                        <span style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
                          {renderMonthPick({ label: (sign > 0 ? '매출' : '지출') + ' 효과 시작 달', val: cur[0], onPick: m => set({ from: m, to: Math.max(m, cur[1]) }) })}
                          <span style={{ flex: '0 0 auto', font: 'var(--fw-regular) 12px/1 var(--font-ui)', color: 'var(--text-muted)' }}>~</span>
                          {renderMonthPick({ label: (sign > 0 ? '매출' : '지출') + ' 효과 종료 달', val: cur[1], onPick: m => set({ from: Math.min(m, cur[0]), to: m }), min: cur[0] })}
                        </span>
                      </span>
                    </span>
                  </span>
                );
              };

              const Wing = ({ size, color }) => (
                <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" style={{ flex: '0 0 auto' }}>
                  <g fill="none" stroke={color} strokeWidth="1.7" strokeLinejoin="round" strokeLinecap="round">
                    <path d="M12 8v9" />
                    <path d="M12 9C9.6 4.6 4 3.6 3.2 7.4c-.8 3.8 3.4 5 4.4 5.6-2 .3-4 1.6-3.4 3.6.7 2.2 5.8 1.6 7.8-3.6" />
                    <path d="M12 9c2.4-4.4 8-5.4 8.8-1.6.8 3.8-3.4 5-4.4 5.6 2 .3 4 1.6 3.4 3.6-.7 2.2-5.8 1.6-7.8-3.6" />
                  </g>
                </svg>
              );

              return (
                <PrototypeDialog label={name + "을 하면 따라오는 일"} onClose={() => setRipModal(null)} style={{
                  position: 'fixed', inset: 0, zIndex: 300, background: 'var(--scrim)',
                  display: 'flex', alignItems: 'center', justifyContent: 'center', padding: 24
                }}>
                <div onClick={e => e.stopPropagation()} style={{
                  width: 'min(720px, 100%)', maxHeight: '88vh', overflowY: 'auto', boxSizing: 'border-box',
                  display: 'flex', flexDirection: 'column', gap: 20, padding: '26px 26px 22px',
                  background: 'var(--white)', borderRadius: 22, boxShadow: '0 20px 56px rgba(23,21,20,.3)'
                }}>
                  {/* 머리 — 무엇을 정하는 화면인지 한 줄로 */}
                  <span className="ripple-heading" style={{ display: 'flex', alignItems: 'flex-start', gap: 12 }}>
                    <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 7 }}>
                      <span style={{ display: 'inline-flex', alignItems: 'center', gap: 6 }}>
                        <Wing size={15} color="#4A3E00" />
                        <span style={{ font: 'var(--fw-bold) 11px/1 var(--font-ui)', color: 'var(--text-muted)', letterSpacing: '.02em' }}>나비효과</span>
                        <span style={{
                          padding: '3px 8px', borderRadius: 999, boxSizing: 'border-box',
                          background: cfg.on ? '#FAE100' : '#F4F5F7',
                          border: '1px solid ' + (cfg.on ? '#C9B400' : 'var(--line)'),
                          font: 'var(--fw-bold) 10px/1.3 var(--font-ui)', color: cfg.on ? 'var(--text-title)' : 'var(--text-muted)'
                        }}>{cfg.on ? '적용 중' : '적용 안 함'}</span>
                      </span>
                      <PrototypeDialogTitle style={{ margin: 0,  font: '700 20px/1.35 var(--font-ui)', color: 'var(--text-title)', letterSpacing: '-.01em' }}>
                        {name}을 하면 따라오는 일
                      </PrototypeDialogTitle>
                      <span style={{ font: 'var(--fw-regular) 12px/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>
                        따라오는 매출과 지출을 직접 정해서 시뮬레이션에 적용해보세요.
                      </span>
                    </span>
                    {/* 이 카드 고정 — 다시 배치해도 그 자리에 남습니다 */}
                    <button type="button"  aria-label={locks[name] ? '고정 해제' : '이 카드 고정'}
                      title={locks[name] ? '고정 해제' : '이 카드 고정'}
                      onClick={() => toggleLock(name)} style={{ all: 'unset',
                      cursor: 'pointer', flex: '0 0 auto', boxSizing: 'border-box',
                      display: 'inline-flex', alignItems: 'center', gap: 7, height: 34, padding: '0 13px', borderRadius: 999,
                      background: locks[name] ? 'var(--brand)' : '#F4F5F7',
                      color: locks[name] ? 'var(--white)' : 'var(--text-muted)',
                      font: 'var(--fw-bold) 12px/1 var(--font-ui)'
                    }}>
                      <span style={{ display: 'inline-flex', flex: '0 0 auto' }}>{prototypeWindow.lineIcon('lock', 13)}</span>
                      {locks[name] ? '고정됨' : '카드 고정'}
                    </button>
                    <button type="button"  aria-label="닫기" onClick={() => setRipModal(null)} style={{ all: 'unset',
                      cursor: 'pointer', flex: '0 0 auto', width: 34, height: 34, borderRadius: 999,
                      display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
                      background: '#F4F5F7', font: 'var(--fw-bold) 16px/1 var(--font-ui)', color: 'var(--text-muted)'
                    }}>×</button>
                  </span>

                  {/* 따라올 수 있는 일 — CARD-10 추천이다. 추천은 가설이고 값·기간은 직접 넣는다 (FR-SCN-014) */}
                  <span style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
                    <span style={{ display: 'flex', alignItems: 'baseline', gap: 8 }}>
                      <span style={{ flex: 1, font: 'var(--fw-bold) 13px/1 var(--font-ui)', color: 'var(--text-title)' }}>
                        이 카드를 하면 따라올 수 있는 일
                      </span>
                      {/* 근거 시점을 함께 보여준다. 확인 못 했으면 요청 버전으로 대신 채우지 않는다 */}
                      {ripAdvice.state.basis ? (
                        <span style={{ font: 'var(--fw-regular) 11px/1 var(--font-ui)', color: 'var(--text-muted)' }}>
                          근거 버전 {ripAdvice.state.basis.twinVersion} · {ripAdvice.state.basis.dataAsOf}
                        </span>
                      ) : null}
                    </span>

                    {/* 카드를 풀지 못해 묻지 않았다. 매장 연결 문제가 아니므로 그 안내를 내지 않는다 */}
                    {!ripTarget ? (
                      <span role="status" style={adviceNote}>
                        이 카드는 추천을 준비하지 못했어요. 비율은 직접 입력할 수 있어요.
                      </span>
                    ) : null}
                    {/* 기준 미확인과 AI 실패는 사장님이 할 일이 다르다 — 같게 다루지 않는다 */}
                    {ripTarget && (ripAdvice.unavailable || ripAdvice.state.status === 'UNAVAILABLE_BASIS') ? (
                      <span role="status" style={adviceNote}>
                        매장 기준 정보를 확인할 수 없어요. 매장 연결을 확인해 주세요. 비율은 계속 직접 입력할 수 있어요.
                      </span>
                    ) : null}
                    {ripAdvice.state.status === 'UNAVAILABLE_AI' ? (
                      <span role="status" style={adviceNote}>
                        지금은 추천을 만들지 못했어요. 직접 입력해도 되고,{' '}
                        <button type="button" onClick={() => void askRipAdvice()} style={{
                          all: 'unset', cursor: 'pointer', textDecoration: 'underline', color: 'var(--text-body)'
                        }}>다시 시도</button>
                        해도 돼요.
                      </span>
                    ) : null}
                    {ripAdvice.state.status === 'REQUESTING' ? (
                      <span role="status" style={adviceNote}>추천을 확인하고 있어요.</span>
                    ) : null}
                    {ripAdvice.state.status === 'REQUESTING' ? <RecommendationPlaceholder /> : null}
                    {ripAdvice.state.status === 'STALE' ? (
                      <span role="status" style={adviceNote}>기준이 바뀌었어요. 아래는 이전 기준으로 받은 추천이에요.</span>
                    ) : null}

                    <span style={{
                      display: 'flex', flexWrap: 'wrap', gap: 6,
                      opacity: ripAdvice.state.status === 'STALE' ? .5 : 1
                    }}>
                      {ripAdvice.state.suggestions.map(s => {
                        const sd = suggestionTone(s);
                        const refs = s.sourceRefs.length ? s.sourceRefs : [{ type: 'GENERAL', label: null }];
                        return (
                          <span key={s.suggestionId} title={s.reason} style={{
                            display: 'inline-flex', alignItems: 'flex-start', gap: 6, boxSizing: 'border-box',
                            padding: '8px 12px', borderRadius: 10,
                            background: sd === 'up' ? '#EDF7F2' : '#FDF0EE',
                            font: 'var(--fw-regular) 12px/1.3 var(--font-ui)', color: 'var(--text-body)'
                          }}>
                            <span aria-hidden="true" style={{
                              flex: '0 0 auto', font: 'var(--fw-bold) 12px/1.3 var(--font-num)',
                              color: sd === 'up' ? 'var(--money-in)' : '#D92D20'
                            }}>{sd === 'up' ? '+' : '−'}</span>
                            <span style={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
                              <span>{s.title}</span>
                              {/* 출처를 버리면 매장 근거와 일반 가설이 같아 보인다 (BR-042) */}
                              <span style={{ font: 'var(--fw-regular) 11px/1.3 var(--font-ui)', color: 'var(--text-muted)' }}>
                                {refs.map(r => SOURCE_LABELS[r.type] + (r.label ? ' · ' + r.label : '')).join(' · ')}
                                {s.limitations.length ? ' · ' + s.limitations.join(' · ') : ''}
                              </span>
                            </span>
                          </span>
                        );
                      })}
                    </span>
                    {ripAdvice.state.limitations.map((t, i) => (
                      <span key={i} style={adviceNote}>{t}</span>
                    ))}
                  </span>

                  <span className="ripple-sides" style={{ display: 'flex', gap: 12 }}>
                    {renderSide({ side: "up", sign: 1, col: "var(--money-in)", bg: "#EDF7F2", edge: "rgba(26,107,71,.18)" })}
                    {renderSide({ side: "down", sign: -1, col: "#D92D20", bg: "#FDF0EE", edge: "rgba(217,45,32,.18)" })}
                  </span>

                  {/* 저장 전 종합 영향 — 확정 입력만 설명한다. AI 가 새 금액·날짜를 만들지 않는다 (BR-035) */}
                  <span className="ripple-summary" style={{
                    display: 'flex', flexDirection: 'column', gap: 8,
                    padding: '14px 16px', borderRadius: 14, background: '#F7F8FA'
                  }}>
                    <span className="ripple-summary-heading" style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                      <span style={{ flex: 1, font: 'var(--fw-bold) 13px/1 var(--font-ui)', color: 'var(--text-title)' }}>
                        저장 전 종합 영향
                      </span>
                      {ripSummary.reason === 'READY' ? (
                        <button type="button" disabled={ripSummary.state.status === 'REQUESTING'}
                          onClick={() => void askRipSummary()} style={{
                            all: 'unset', boxSizing: 'border-box', padding: '8px 12px', borderRadius: 10,
                            cursor: ripSummary.state.status === 'REQUESTING' ? 'default' : 'pointer',
                            background: 'var(--white)', border: '1px solid rgba(23,21,20,.12)',
                            font: 'var(--fw-bold) 12px/1 var(--font-ui)', color: 'var(--text-body)'
                          }}>{ripSummary.state.status === 'IDLE' ? '요약 보기' : '다시 요약'}</button>
                      ) : null}
                    </span>

                    {/* 부를 수 없는 이유가 둘이다 — 사장님이 할 일이 다르다 */}
                    {ripSummary.reason === 'NO_EFFECTS' ? (
                      <span role="status" style={adviceNote}>값을 확정하면 지금 입력으로 요약을 만들어 드려요.</span>
                    ) : null}
                    {ripSummary.reason === 'AUTO_SCHEDULE' ? (
                      <span role="status" style={adviceNote}>
                        실행 월을 자동으로 정하는 카드예요. 직접 월을 고르면 그 입력으로 요약을 만들어 드려요.
                      </span>
                    ) : null}
                    {ripSummary.reason === 'SCHEDULE_OUT_OF_RANGE' ? (
                      <span role="status" style={adviceNote}>
                        실행 회차가 1년을 벗어났어요. 기간 정하기에서 회차를 조정하거나 카드를 옮기면 요약을 만들어 드려요.
                      </span>
                    ) : null}
                    {ripSummary.reason === 'SCHEDULE_OVERLAP' ? (
                      <span role="status" style={adviceNote}>
                        같은 카드의 실행 기간이 겹쳐요. 기간 정하기에서 시작 월이나 기간을 조정해 주세요. 서로 다른 광고라면 별도 카드로 구분해 주세요.
                      </span>
                    ) : null}
                    {ripSummary.reason === 'NO_START_MONTHS' ? (
                      <span role="status" style={adviceNote}>
                        실행 시작 월을 선택하지 않았어요. 기간 정하기에서 시작 월을 고르면 요약을 만들어 드려요.
                      </span>
                    ) : null}
                    {ripSummary.reason === 'NO_MONTHS' ? (
                      <span role="status" style={adviceNote}>
                        실행 월을 확인하지 못했어요. 기본 예상을 불러오면 요약을 만들어 드려요.
                      </span>
                    ) : null}
                    {ripSummary.reason === 'NO_CONTEXT' ? (
                      <span role="status" style={adviceNote}>
                        매장 기준 정보를 확인할 수 없어요. 입력과 저장은 그대로 쓸 수 있어요.
                      </span>
                    ) : null}
                    {ripSummary.state.status === 'REQUESTING' ? (
                      <span role="status" style={adviceNote}>요약을 만들고 있어요.</span>
                    ) : null}
                    {ripSummary.state.status === 'UNAVAILABLE' ? (
                      <span role="status" style={adviceNote}>
                        지금은 요약을 만들지 못했어요. 입력과 저장은 그대로 쓸 수 있어요.
                      </span>
                    ) : null}
                    {/* 문장이 없는 STALE 에는 안내를 내지 않는다 — 아래에 가리킬 것이 없다 */}
                    {ripSummary.state.status === 'STALE' && ripSummary.state.summary ? (
                      <span role="status" style={adviceNote}>입력이 바뀌었어요. 아래는 이전 입력의 요약이에요.</span>
                    ) : null}
                    {ripSummary.state.summary ? (
                      <span style={{
                        font: 'var(--fw-regular) 13px/1.6 var(--font-ui)', color: 'var(--text-body)',
                        opacity: ripSummary.state.status === 'STALE' ? .5 : 1
                      }}>{ripSummary.state.summary}</span>
                    ) : null}
                    {ripSummary.state.limitations.map((t, i) => (
                      <span key={i} style={adviceNote}>{t}</span>
                    ))}
                  </span>

                  {/* 마무리 — 적용할지 말지 한 번에 고릅니다 */}
                  <span className="ripple-actions" style={{ display: 'flex', gap: 10, paddingTop: 4 }}>
                    <button type="button" onClick={() => { editRip(name, 'on', { on: false }); setRipModal(null); }} style={{
                      all: 'unset', cursor: 'pointer', boxSizing: 'border-box', flex: '0 0 auto',
                      padding: '15px 20px', borderRadius: 14, textAlign: 'center',
                      background: '#F4F5F7', color: 'var(--text-body)', font: 'var(--fw-bold) 14px/1 var(--font-ui)'
                    }}>적용 안 하기</button>
                    <button type="button" onClick={() => { editRip(name, 'on', { on: true }); setRipModal(null); }} style={{
                      all: 'unset', cursor: 'pointer', boxSizing: 'border-box', flex: 1,
                      display: 'inline-flex', alignItems: 'center', justifyContent: 'center', gap: 8,
                      padding: '15px 20px', borderRadius: 14,
                      background: 'var(--ink-900)', color: 'var(--white)', font: 'var(--fw-bold) 14px/1 var(--font-ui)'
                    }}>
                      <Wing size={16} color="#FAE100" />
                      시뮬레이션에 적용하기
                    </button>
                  </span>

                </div>
                </PrototypeDialog>
              );
            })()}

          </div>
        </div>
      </div>
    );
  };

  prototypeWindow.SimType = function SimType({ onNext, onBack, value, pct: pct0, onDraftChange, saving = false, liveMonths }) {
    /* 유형은 둘 — 남길 돈을 지키기 / 1년 매출을 가장 크게.
       V8_20260924 — 유보 비율은 두 유형 모두 확인받는다 (FR-SCN-027 · BR-046). 비율은
       공유 비율 입력은 v7처럼 왼쪽 카드에 하나만 둔다. 입력 조작은 선택 유형을 바꾸지 않는다.
       월별 목표 금액은 여기서 계산하지 않는다 — 기준 순현금흐름에는 잠금·직접 선택 카드가
       반영되고 자동 배치 카드는 빠져(FR-SCN-027) FE 가 그 값을 흉내 낼 수 없다. Engine이
       계산한 값은 카드 배치 화면(CARD-08 미리보기)에서 보여준다 (Spec 2026-09-25 §핵심 설계 2). */
    const [sel, setSel] = React.useState(value === 'MAX_REVENUE' ? 'MAX_REVENUE' : 'KEEP_RESERVE');
    const [pct, setPct] = React.useState(pct0 || 30);
    React.useEffect(() => { onDraftChange?.(sel, pct); }, [sel, pct]);
    const bump = d => setPct(v => Math.max(RESERVE_PERCENT_MIN, Math.min(RESERVE_PERCENT_MAX, v + d)));
    /* 유형 카드의 예시 그림 막대 높이 — 들쭉날쭉한 한 해의 모양일 뿐 실제 값이 아니다 */
    const TYPE_SHAPE = [0.62, 0.66, 0.74, 0.8, 0.56, 0.5, 0.58, 0.64, 0.7, 0.76, 0.74, 0.86];

    const TYPES = [
      {
        key: 'KEEP_RESERVE',
        rule: '남길 돈을 먼저 지키기',
        big: '남길 돈',
        body: '들어온 돈에서 나간 돈을 뺀 기준 순현금흐름의 ' + pct + '%를 남기는 배치를 찾아요. 두 유형 모두 같은 비율로 비교해요.',
        fit: '정산이 늦거나 매출이 들쭉날쭉하면 이 유형이 맞아요.',
        note: '다 남기지 못할 수도 있어요. 그때는 가장 가깝게 남기는 배치를 보여드려요.'
      },
      {
        key: 'MAX_REVENUE',
        rule: '1년 동안 매출을 가장 많이',
        big: '매출',
        body: '매출을 늘리는 카드를 먼저 실행해 1년 매출이 가장 많아지는 배치를 찾아요. 남길 돈에 얼마나 모자라는지도 함께 보여드려요.',
        fit: '여윳돈이 있거나 대출을 받을 수 있을 때 고르세요.',
        note: '통장이 마이너스가 되는 배치는 빼고 보여드려요.'
      }
    ];

    return (
      <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 22 }}>
        <div className="simulation-heading" style={{ display: 'flex', alignItems: 'flex-end', gap: 16 }}>
          <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 6 }}>
            <SimStepBar at={2} />
            <span style={{ font: '700 24px/1.35 var(--font-ui)', color: 'var(--text-title)', letterSpacing: '-.01em', paddingTop: 10 }}>
무엇을 먼저 챙길까요?
            </span>
            <span style={{ font: 'var(--fw-regular) var(--fs-sm)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
두 기준으로 모두 찾아보고, 고른 쪽을 먼저 추천해 드려요. 다음 화면에서 언제든 바꿀 수 있어요.
            </span>
          </span>
          <span style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
            <Button variant="secondary" size="lg" icon="‹" onClick={onBack}>이전</Button>
            <Button variant="primary" size="lg" trailing="›" disabled={saving} onClick={() => onNext && onNext(sel, pct)}>카드 배치하러 가기</Button>
          </span>
        </div>

        <div className="simulation-type-columns" style={{ display: 'grid', gridTemplateColumns: 'repeat(2, 1fr)', gap: 16, alignItems: 'stretch' }}>
          {TYPES.map(t => {
            const on = sel === t.key;
            return (
              <div className="simulation-type-card" onClick={() => setSel(t.key)} key={t.key}  style={{
                all: 'unset', cursor: 'pointer', boxSizing: 'border-box',
                display: 'flex', flexDirection: 'column', gap: 16, padding: '24px 24px 22px',
                border: (on ? 2 : 1) + 'px solid ' + (on ? 'var(--brand)' : 'var(--line)'),
                margin: on ? 0 : 1, transition: 'border-color .18s'
              }}>
                <button type="button" aria-label={profileLabel(t.key)} aria-pressed={on} onClick={() => setSel(t.key)} style={{ all: 'unset', cursor: 'pointer',  display: 'flex', alignItems: 'center', gap: 8 }}>
                  <span style={{
                    width: 16, height: 16, flex: '0 0 auto', borderRadius: 8, boxSizing: 'border-box',
                    border: (on ? 5 : 1) + 'px solid ' + (on ? 'var(--brand)' : 'var(--line-strong)')
                  }} />
                  <span style={{ flex: 1, font: '700 19px/1.3 var(--font-ui)', color: 'var(--text-title)' }}>{profileLabel(t.key)}</span>
                  <span style={{ font: 'var(--fw-bold) var(--fs-xs)/1.4 var(--font-ui)', color: 'var(--text-body)' }}>{t.rule}</span>
                </button>

                <span style={{ display: 'flex', flexDirection: 'column', gap: 12, padding: '18px 18px 16px', background: 'var(--ivory-100)' }}>
                  {t.key === 'KEEP_RESERVE' ? (
                    <span className="simulation-reserve-control" onClick={e => e.stopPropagation()} style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
                      <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>달마다 남겨둘 비율 · 두 유형 공통</span>
                      <span style={{ display: 'flex', alignItems: 'center', gap: 14 }}>
                        <button type="button" aria-label="남겨둘 비율 줄이기" disabled={pct <= RESERVE_PERCENT_MIN} onClick={() => bump(-5)} className="simulation-ratio-step">−</button>
                        <span style={{ display: 'flex', alignItems: 'baseline', gap: 3, minWidth: 88, justifyContent: 'center', color: 'var(--brand)' }}>
                          <span style={{ font: '700 34px/1 var(--font-num)', fontVariantNumeric: 'tabular-nums' }}>{pct}</span><span style={{ font: '700 17px/1 var(--font-ui)' }}>%</span>
                        </span>
                        <button type="button" aria-label="남겨둘 비율 늘리기" disabled={pct >= RESERVE_PERCENT_MAX} onClick={() => bump(5)} className="simulation-ratio-step">+</button>
                        <span style={{ marginLeft: 'auto', font: 'var(--fw-bold) var(--fs-xs)/1.5 var(--font-ui)', color: 'var(--text-title)', textAlign: 'right' }}>기준 순현금흐름의 {pct}%<br/><span style={{ fontWeight: 400, color: 'var(--text-muted)' }}>남길 돈</span></span>
                      </span>
                    </span>
                  ) : (
                    <span style={{ display: 'flex', alignItems: 'flex-end', gap: 14, minHeight: 62 }}>
                      <span style={{ flex: 1, display: 'flex', flexDirection: 'column', gap: 10 }}>
                        <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>이 유형이 먼저 보는 것</span>
                        <span style={{ font: '700 34px/1 var(--font-num)', color: on ? 'var(--brand)' : 'var(--text-title)' }}>매출</span>
                      </span>
                      <span style={{ textAlign: 'right', font: 'var(--fw-bold) var(--fs-xs)/1.5 var(--font-ui)', color: 'var(--text-title)' }}>1년 매출 가장 많이<br/><span style={{ fontWeight: 400, color: 'var(--text-muted)' }}>남겨둘 비율 {pct}% 함께 비교</span></span>
                    </span>
                  )}
                  {/* 모양만 보여주는 예시 그림 — 금액이 아니다. 실제 목표는 4단계 Engine 값이다 (Spec 2026-09-25 §핵심 설계 2) */}
                  <span aria-hidden="true" style={{ display: 'flex', flexDirection: 'column', gap: 7 }}>
                    <span style={{ display: 'grid', gridTemplateColumns: 'repeat(12, 1fr)', gap: 3, height: 58, alignItems: 'flex-end' }}>
                      {TYPE_SHAPE.map((h, k) => t.key === 'KEEP_RESERVE' ? (
                        <span key={k} style={{ position: 'relative', height: h * 58, background: 'var(--ink-200)' }}>
                          <span style={{
                            position: 'absolute', left: 0, right: 0, bottom: 0, height: h * 58 * pct / 100,
                            background: on ? 'var(--brand)' : 'var(--ink-300)', transition: 'height .2s, background .18s'
                          }} />
                        </span>
                      ) : (
                        <span key={k} style={{ display: 'flex', flexDirection: 'column', justifyContent: 'flex-end' }}>
                          <span style={{ height: 2 + (k / 11) * 12, background: on ? 'var(--brand)' : 'var(--ink-300)', transition: 'background .18s' }} />
                          <span style={{ height: h * 44, background: 'var(--ink-200)' }} />
                        </span>
                      ))}
                    </span>
                    <span className="simulation-type-months" style={{ display: 'grid', gridTemplateColumns: 'repeat(12, 1fr)', gap: 3 }}>
                      {(liveMonths || prototypeWindow.SIM_MONTHS).map(m => <span key={m} style={{ textAlign: 'center', font: '400 8px/1 var(--font-num)', color: 'var(--text-muted)' }}>{/^\d{4}-\d{2}$/.test(m) ? Number(m.slice(5)) : m.replace('월', '')}</span>)}
                    </span>
                    <span style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
                      {(t.key === 'KEEP_RESERVE' ? ['그 달 남는 돈', '남겨둘 몫'] : ['그 달 매출', '카드로 늘어나는 매출']).map((lab, li) => (
                        <span key={lab} style={{ display: 'inline-flex', alignItems: 'center', gap: 5 }}>
                          <span style={{ width: 9, height: 9, flex: '0 0 auto', background: li ? (on ? 'var(--brand)' : 'var(--ink-300)') : 'var(--ink-200)' }} />
                          <span style={{ font: 'var(--fw-regular) 10px/1 var(--font-ui)', color: 'var(--text-muted)' }}>{lab}</span>
                        </span>
                      ))}
                      <span style={{ marginLeft: 'auto', font: 'var(--fw-regular) 10px/1 var(--font-ui)', color: 'var(--text-muted)' }}>예시 그림</span>
                    </span>
                  </span>
                </span>

                <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.75 var(--font-ui)', color: 'var(--text-muted)', textWrap: 'pretty', minHeight: 44 }}>{t.body}</span>

                <span style={{ display: 'flex', alignItems: 'flex-start', gap: 7, paddingTop: 12, marginTop: 'auto', borderTop: '1px solid var(--line)' }}>
                  <span style={{
                    width: 5, height: 5, marginTop: 6, borderRadius: 3, flex: '0 0 auto',
                    background: on ? 'var(--brand)' : 'var(--ink-300)'
                  }} />
                  <span style={{ font: 'var(--fw-regular) 11px/1.6 var(--font-ui)', color: 'var(--text-muted)', textWrap: 'pretty' }}>
                    {t.fit} {t.note}
                  </span>
                </span>
              </div>
            );
          })}
        </div>
      </div>
    );
  };


  /* ── 8. AI가 만든 카드 확인 ────────────────────────────────── */
  prototypeWindow.AiCards = function AiCards({ onRun, onBack }) {
    const d = prototypeWindow.LF_DATA;
    const CONDS = ['머신은 올해 안에 구매', '직원 채용은 미루지 않기', '새 대출은 받지 않기', '머신 값은 나눠 내도 됨', '광고 시점은 옮겨도 됨'];
    const [keep, setKeep] = React.useState([CONDS[0], CONDS[1]]);
    const toggleCond = k => setKeep(v => (v.includes(k) ? v.filter(x => x !== k) : [...v, k]));
    return (
      <>
        <Panel style={{ flex: 1, minWidth: 0 }}>
          <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 22, padding: '48px 48px 0' }}>
            <h1 style={{ margin: 0, font: 'var(--fw-bold) var(--fs-display)/1.2 var(--font-ui)', color: 'var(--text-title)', whiteSpace: 'nowrap' }}>최종 선택 카드</h1>
            <div style={{ width: '100%', maxWidth: 560 }}>
              <prototypeWindow.SectionLabel count={Object.values(d.cards).length}>선택한 카드</prototypeWindow.SectionLabel>
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 8 }}>
                {Object.values(d.cards).map(c => (
                  <GameCard key={c.id} variant="chip" category={c.category} label={c.label} amount={c.amount} icon={prototypeWindow.pxIcon(c.icon)} />
                ))}
              </div>
            </div>
            <div style={{ display: 'flex', gap: 14, marginTop: 4 }}>
              <Button variant="secondary" size="lg" onClick={onBack} style={{ minWidth: 200 }}>카드 다시 선택하기</Button>
              <Button variant="primary" size="lg" onClick={onRun} style={{ minWidth: 200 }}>미래 실험하기</Button>
            </div>
            <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
              선택한 카드로 여러 미래를 실험해 가장 안전한 조합을 찾아드려요.
            </span>
          </div>
        </Panel>
        <Panel icon={<span>🧮</span>} title="실행 요약" style={{ width: 300, flex: '0 0 auto' }}>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            {[['만들 카드', '2장'], ['탐색할 조합', '18가지'], ['시뮬레이션 기간', '1년 (9월 ~ 다음 8월)'], ['기준 데이터', '내 가게 사본 · 오늘 14:03 · 14:03']].map(([k, v]) => (
              <div key={k} style={{ display: 'flex', flexDirection: 'column', gap: 2, paddingBottom: 10, borderBottom: '1px solid var(--line-soft)' }}>
                <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.3 var(--font-ui)', color: 'var(--text-muted)' }}>{k}</span>
                <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>{v}</span>
              </div>
            ))}
            <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
              <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.4 var(--font-ui)', color: 'var(--text-title)' }}>
                꼭 지킬 조건을 골라주세요
              </span>
              <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
                고른 조건은 그대로 두고, 나머지만 바꿔가며 여러 미래를 만들어요.
              </span>
              {CONDS.map(c => {
                const on = keep.includes(c);
                return (
                  <button type="button" key={c} onClick={() => toggleCond(c)} style={{
                    all: 'unset', cursor: 'pointer', display: 'flex', alignItems: 'center', gap: 8,
                    padding: '10px 11px', borderRadius: 'var(--radius-md)',
                    background: on ? 'var(--purple-50)' : 'var(--white)',
                    border: (on ? 2 : 1) + 'px solid ' + (on ? 'var(--purple-600)' : 'var(--line)')
                  }}>
                    <span style={{ fontSize: 13 }}>{on ? '🔒' : '🔍'}</span>
                    <span style={{ flex: 1, font: 'var(--fw-bold) var(--fs-sm)/1.4 var(--font-ui)', color: on ? 'var(--purple-800)' : 'var(--text-body)' }}>{c}</span>
                    <span style={{ font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-ui)', color: on ? 'var(--purple-600)' : 'var(--text-muted)' }}>
                      {on ? '꼭 지킴' : '바꿔도 됨'}
                    </span>
                  </button>
                );
              })}
            </div>
          </div>
        </Panel>
      </>
    );
  };

  function ConditionBox({ tone, icon, title, items, note }) {
    return (
      <div style={{
        background: `var(--${tone}-bg)`, border: `1px solid var(--${tone}-line)`,
        borderRadius: 'var(--radius-md)', padding: '12px 13px', display: 'flex', flexDirection: 'column', gap: 8
      }}>
        <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.2 var(--font-ui)', color: `var(--${tone}-text)` }}>{icon} {title}</span>
        <div style={{ display: 'flex', flexDirection: 'column', gap: 5 }}>
          {items.map(i => (
            <span key={i} style={{
              background: 'var(--white)', border: '1px solid var(--line-soft)', borderRadius: 'var(--radius-sm)',
              padding: '7px 9px', font: 'var(--fw-regular) var(--fs-xs)/1.5 var(--font-ui)', color: 'var(--text-body)'
            }}>{i}</span>
          ))}
        </div>
        <span style={{ font: 'var(--fw-regular) 10px/1.5 var(--font-ui)', color: `var(--${tone}-text)`, opacity: .8 }}>{note}</span>
      </div>
    );
  }

  /* ── 9. 여러 미래 비교 ─────────────────────────────────────── */
  prototypeWindow.CandidateCompare = function CandidateCompare({ onPick, onBack }) {
    const d = prototypeWindow.LF_DATA;
    const [sel, setSel] = React.useState('균형형');
    const cur = d.candidates.find(c => c.key === sel);
    const tone = { best: 'success', ok: 'info', fail: 'danger' };
    return (
      <>
        <Panel style={{ flex: 1, minWidth: 0 }} icon={<span>🔮</span>}
          title="18가지 미래를 살아봤어요" subtitle="사장님 조건을 지키면서, 세 가지 유형으로 정리해 추천해드려요."
          actions={<Button variant="ghost" size="sm" icon="←" onClick={onBack}>조건 수정</Button>}>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
            <div style={{
              padding: '13px 15px', borderRadius: 'var(--radius-md)', background: 'var(--decision-bg)',
              border: '1px solid var(--decision-line)'
            }}>
              <span style={{ font: 'var(--fw-bold) var(--fs-h3)/1.6 var(--font-ui)', color: 'var(--decision-text)' }}>
                직원을 10월에 채용하고 머신을 12월에 6개월 분할로 사면, 새 대출 없이 두 계획을 모두 할 수 있어요.
              </span>
              <div style={{ marginTop: 4, font: 'var(--fw-regular) var(--fs-sm)/1.6 var(--font-ui)', color: 'var(--text-body)' }}>
                이때 1년 중 가장 낮은 잔액은 +142만원이에요.
              </div>
            </div>

            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: 12 }}>
              {d.candidates.map(c => {
                const active = c.key === sel;
                return (
                  <div key={c.key} onClick={() => setSel(c.key)} style={{
                    cursor: 'pointer', padding: '13px 14px', borderRadius: 'var(--radius-md)',
                    background: active ? 'var(--blue-50)' : 'var(--white)',
                    border: `${active ? 2 : 1}px solid ${active ? 'var(--blue-500)' : 'var(--line)'}`,
                    boxShadow: 'var(--shadow-card)', display: 'flex', flexDirection: 'column', gap: 9
                  }}>
                    <div style={{ display: 'flex', alignItems: 'center', gap: 7 }}>
                      <span style={{
                        width: 26, height: 26, borderRadius: 'var(--radius-pill)', flex: '0 0 auto', display: 'flex', alignItems: 'center', justifyContent: 'center',
                        background: c.state === 'fail' ? 'var(--danger-bg)' : c.state === 'best' ? 'var(--decision-dot)' : 'var(--ivory-100)',
                        border: '1px solid ' + (c.state === 'fail' ? 'var(--danger-line)' : c.state === 'best' ? 'var(--decision-dot)' : 'var(--line)'),
                        fontSize: 13
                      }}>{c.mark}</span>
                      <span style={{ flex: 1, font: 'var(--fw-bold) var(--fs-h4)/1.2 var(--font-ui)', color: 'var(--text-title)' }}>{c.key}</span>
                      <Badge tone={tone[c.state]} size="sm">{c.state === 'best' ? '추천' : c.state === 'fail' ? '불가' : '가능'}</Badge>
                    </div>
                    <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>{c.label}</span>
                    <div style={{ display: 'flex', flexDirection: 'column', gap: 4, borderTop: '1px solid var(--line-soft)', paddingTop: 8 }}>
                      {[['부족한 돈', c.gap, c.state === 'fail'], ['가장 적은 잔액', c.low, c.state === 'fail'], ['일정 지연', c.delay, false], ['금융비용', c.cost, false]].map(([k, v, bad]) => (
                        <div key={k} style={{ display: 'flex', justifyContent: 'space-between', gap: 6 }}>
                          <span style={{ font: 'var(--fw-regular) 10px/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>{k}</span>
                          <span style={{ font: 'var(--fw-bold) var(--fs-xs)/1.3 var(--font-num)', whiteSpace: 'nowrap', color: bad ? 'var(--money-out)' : 'var(--text-title)' }}>{v}</span>
                        </div>
                      ))}
                    </div>
                  </div>
                );
              })}
            </div>

            <Panel title={sel + ' · ' + cur.label} subtitle={cur.note} style={{ boxShadow: 'none' }}>
              <LineChart height={190} unit="원" labels={d.months}
                series={[{ name: '지금 그대로', color: 'var(--blue-500)', values: d.baseline },
                         { name: sel, color: cur.state === 'fail' ? 'var(--sudden-text)' : 'var(--decision-dot)',
                           values: d.plan.map(v => (cur.state === 'fail' ? v - 1400000 : cur.key === '안정형' ? v + 380000 : v)) }]} />
            </Panel>
          </div>
        </Panel>
        <Panel icon={<span>⚖</span>} title={sel + ' · 무엇을 얻고 무엇을 포기했나'} subtitle="선택한 유형이 다른 유형보다 무엇을 얻고 잃는지 보여드려요."
          style={{ width: 344, flex: '0 0 auto' }}>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
            {(d.tradeoffs[sel] || []).map((i, k) => <InsightItem key={k} tone={i.tone} icon={i.icon}>{i.text}</InsightItem>)}
            <div style={{ borderTop: '1px solid var(--line-soft)', paddingTop: 10, display: 'flex', flexDirection: 'column', gap: 8 }}>
              <Button variant="primary" size="lg" trailing="›" full onClick={() => onPick(sel)}>{sel}으로 편집하기</Button>
              <Button variant="secondary" full>다른 조건으로 다시 탐색</Button>
            <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
              편집하기를 누르면 이 유형의 배치가 시나리오 편집기로 넘어가요. 거기서 카드를 옮기며 결과를 바로 확인할 수 있어요.
            </span>
            </div>
            <TipBox tone="info">겨울 매출 -15% 같은 스트레스를 더하면 결과가 달라져요. 결과 화면에서 넣어볼 수 있어요.</TipBox>
          </div>
        </Panel>
      </>
    );
  };
})();
