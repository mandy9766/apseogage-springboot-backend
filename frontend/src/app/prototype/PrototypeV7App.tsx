// @ts-nocheck -- faithful controller migration; public component boundary is TypeScript.
/* eslint-disable */
import React from 'react'
import { LiveScenarioEditor } from '@/features/scenario-draft/LiveScenarioEditor'
import '@/entities/prototype-data'
import '@/pages'
import { DS, prototypeWindow } from '@/shared/lib/prototype-runtime'
import { SimulationExecution } from '@/features/job-status'
import { PrototypeHistory } from '@/features/simulation-history'
import { isSocialCallbackPath, SocialCallbackScreen, useSession } from '@/features/auth'
import { usePreviewDraft, createPreviewInput } from '@/features/scenario-draft/usePreviewDraft'
import { confirmProfile, reservePercent, selectProfile } from '@/features/scenario-draft'
import { PreviewDraftDialog } from '@/features/scenario-draft/PreviewDraftDialog'
import { useTwin } from '@/features/twin/useTwin'
import { TwinPlanGate, TwinPlanGateWithState, TwinPlanDashboard } from '@/features/twin/TwinPlanEntry'
import { TwinNotice } from '@/features/twin/TwinReport'
import { TwinMonthDetail } from '@/features/twin/TwinMonthDetail'
import { flowMonthHash, monthDetailHash, readMonthCursor } from '@/features/twin/monthSelection'
import { PrototypeTransactionReview } from '@/features/transaction-review/TransactionReview'
import { PrototypeSettlementReview } from '@/features/settlement-review/SettlementReview'
import { PrototypePlannedCashFlows } from '@/features/planned-cashflows/PlannedCashFlows'
import { ChatLauncher } from '@/features/ai-chat'

  const SCREENS = [
    ['intro', '인트로'],
    ['login', '로그인'],
    ['oauth', '소셜 로그인 · 돌아오는 중'],
    ['signup', '회원가입'],
    ['reset', '비밀번호 찾기'],
    ['reset-sent', '재설정 메일 발송'],
    ['reset-new', '새 비밀번호 설정'],
    ['verify', '본인인증 · 계정 합치기'],
    ['verify-login', '본인인증 · 로그인 후 확인'],
    ['business', '가게 등록 · 선택'],
    ['guide', '연결 안내'],
    ['connect', '가게 연결 · 시작'],
    ['connect-fin', '가게 연결 · 금융망 계정'],
    ['connect-bank', '가게 연결 · 계좌 고르기'],
    ['connect-card', '가게 연결 · 카드 고르기'],
    ['connect-delivery', '가게 연결 · 배달 정산'],
    ['connect-done', '가게 연결 · 완료'],
    ['sync', '데이터 분석'],
    ['twin', '분석 요약'],
    ['transaction-review', '거래 분류 확인'],
    ['settlement-review', '정산·입금 대사'],
    ['planned', '예정 수입·지출 관리'],
    ['first', '첫 대시보드'],
    ['first-flow', '내 가게 진단 · 돈 흐름'],
    ['first-anomaly', '내 가게 진단 · 평소와 다른 점'],
    ['month-detail', '이번 달 거래 내역'],
    ['sim-intro', '시뮬레이션 인트로'],
    ['sim-pick', '카드 고르기'],
    ['sim-when', '기간 정하기'],
    ['sim-type', '유형 정하기'],
    ['sim-place', '카드 배치하기'],
    ['sim-result', '시뮬레이션 결과 · 새 흐름'],
    ['sim-empty', '결과 분석 · 아직 없음'],
    ['saved', '시뮬레이션 히스토리'],
    ['dash-plan', '시뮬레이션 대시보드 · 계획 있음'],
    ['mypage', '마이페이지']
  ];

  /* One screen instance with its own local state — usable standalone or as a canvas frame */
  function ScreenView({ view, onGo, live = true, editorLive = live }) {
    const newPlanViews = ['sim-intro', 'sim-pick', 'sim-when', 'sim-type', 'sim-place'];
    const readiness = useTwin(live && [...newPlanViews, 'saved', 'dash-plan', 'sim-empty'].includes(view));
    const canCreate = !live || readiness.simulationReady;
    /* 나비효과 비율의 분모를 기본 예상에서 넣는다. 화면이 스스로 만들지 않는다 (BR-034).
       없으면 null 을 넣어 미제공으로 떨어뜨린다 — 이전 매장의 분모가 남으면 안 된다. */
    /* 유형 정하기 화면의 '그 달 예상 매출' 도 같은 기준에서 나온다. 12개월이 다 확인되지
       않으면 null 이고, 화면은 그때 금액 대신 미제공을 보여준다 (S15P21A308-459). */
    React.useEffect(() => {
      prototypeWindow.setRippleBasis(readiness.data?.baseline ?? null);
    }, [readiness.data]);
    /* CARD-10 요청 문맥. 분모와 **같은 Twin 버전**을 쓴다 — 추천 근거 시점이 화면의 기본 예상과
       어긋나면 "내 가게 데이터를 봤다" 는 표시가 다른 시점을 가리킨다 (BR-042).
       셋 중 하나라도 없으면 null 이다. 빈 ID 로 /businesses//stores// 를 부르지 않는다. */
    const recommendationContext = React.useMemo(() => {
      const scope = readiness.scope;
      const twinVersion = readiness.data?.twin?.twinVersion;
      if (!scope?.businessId || !scope?.storeId || typeof twinVersion !== 'number') return null;
      return { businessId: scope.businessId, storeId: scope.storeId, twinVersion };
    }, [readiness.scope, readiness.data]);
    const { draft, update, rename, reset } = usePreviewDraft(prototypeWindow.SIM_MONEY);
    const { picked, amounts, pickState, spans, autos, plans, policy, placement } = draft.input;
    /* 초안이 드는 것은 계약 코드뿐이다. 한글 라벨은 화면이 표시할 때만 만든다 (FE-013). */
    const keepPct = reservePercent(policy);
    const [draftDialog, setDraftDialog] = React.useState(null);
    const placementSource = Object.fromEntries((picked || ['직원 채용', '광고비 집행', '장비 구매']).map(n =>
      [n, JSON.stringify([spans?.[n] ?? null, plans?.[n] ?? null, autos?.[n] ?? false])]));
    const placementBasis = JSON.stringify(placementSource);
    const currentPlacement = placement;
    /* 배치 화면의 추천안 적용은 사장님이 그 유형으로 계산을 시작시키는 명시적 행동이다.
       화면이 그 유형의 목표선을 쓰기 시작하므로 계약 비율도 그때 확인된다 (BR-046). */
    const setProfile = value => update({ policy: confirmProfile(policy, value) });
    const startNew = () => {
      if (!canCreate) return;
      reset({ name: '내 계획', input: createPreviewInput(prototypeWindow.SIM_MONEY) });
      setDraftDialog(null);
      onGo('sim-pick');
    };
    const requestNew = () => {
      if (editorLive || !canCreate) { onGo('sim-intro'); return; }
      draft.revision ? setDraftDialog('new') : startNew();
    };
    /* FE-001-2 — 소셜 로그인이 실패해 되돌아온 사유. 로그인·회원가입 화면이 그대로 보여준다 */
    const [socialNotice, setSocialNotice] = React.useState(null);
    const [connectionDraft, setConnectionDraft] = React.useState(null);
    const [analysisRequest, setAnalysisRequest] = React.useState(null);
    React.useEffect(() => { if (view !== 'sync') setAnalysisRequest(null); }, [view]);
    const [classify, setClassify] = React.useState(null);
    const [applied, setApplied] = React.useState(null);
    const [strategy, setStrategy] = React.useState('균형형');
    const [locked, setLocked] = React.useState(['hire', 'machine']);
    const bubbles = [
      <>18가지 미래를<br />유형별로 정리했어요!</>,
      <>카드를 옮기면 아래 그래프가<br />바로 바뀌어요. 느낌을<br />먼저 봐요!</>,
      <>시뮬레이션이 완료됐어요!<br />결과를 확인하고, 더 나은<br />미래를 선택해봐요!</>
    ];
    const setView = onGo;
    const openMonth = cursor => onGo(live && cursor ? monthDetailHash(cursor).slice(1) : 'month-detail');
    /* 월 상세에서 돌아갈 때는 보던 달을 주소에 실어 보낸다. 이전에는 #first-flow 로만 가서 늘 마지막 달이 열렸다 (S15P21A308-492). */
    const backToFlow = () => onGo(flowMonthHash(readMonthCursor(prototypeWindow.location.hash)?.month).slice(1));
    const go = onGo;
    const NAV_OF = {
      first: 'diagnose', 'first-flow': 'diagnose', 'first-anomaly': 'diagnose',
      'month-detail': 'diagnose', 'settlement-review': 'diagnose', anomaly: 'diagnose', planned: 'diagnose',
      'sim-intro': 'sim', 'sim-pick': 'sim', 'sim-when': 'sim', 'sim-type': 'sim', 'sim-place': 'sim', 'sim-result': 'sim',
      saved: 'sim', 'dash-plan': 'sim', 'sim-empty': 'sim'
    };
    const SIM_SUB = {
      'dash-plan': 'run', 'sim-intro': 'run', 'sim-pick': 'run', 'sim-when': 'run', 'sim-type': 'run', 'sim-place': 'run', 'sim-result': 'result',
      saved: 'saved', 'sim-empty': 'result'
    };
    const ran = !!(picked && picked.length && spans);
    const resumeView = placement ? 'sim-place' : plans ? 'sim-type' : picked?.length ? 'sim-when' : 'sim-pick';
    /* 실제 화면의 결과 분석은 늘 결과 화면으로 간다. 무엇을 띄울지는 결과 화면이 정한다 —
       주소의 결과, 없으면 가장 최근에 저장한 계획의 결과 (Spec 2026-09-25-result-analysis-latest-saved F-4). */
    const SUB_HOME = { run: draft.revision ? resumeView : 'sim-intro', result: editorLive || ran ? 'sim-result' : 'sim-empty', saved: 'saved' };
    /* 해시 이동은 쿼리를 그대로 둔다. 메뉴로 들어오면 옛 결과 주소를 지워 최근 저장 결과로 간다. */
    const dropResultAddress = () => {
      const url = new URL(prototypeWindow.location.href);
      if (!url.searchParams.has('resultId')) return;
      url.searchParams.delete('resultId');
      prototypeWindow.history.replaceState(null, '', url.pathname + url.search + url.hash);
    };
    /* 저장한 계획이 없으면 빈 화면으로 바꾼다. 뒤로 가기가 다시 이곳으로 튕기지 않게 기록을 쌓지 않는다. */
    const showEmptyResult = () => {
      prototypeWindow.history.replaceState(null, '', '#sim-empty');
      prototypeWindow.dispatchEvent(new HashChangeEvent('hashchange'));
    };
    const isSim = NAV_OF[view] === 'sim';
    const nav = {
      onAlerts: () => setView('first-anomaly'),
      onMypage: () => setView('mypage'),
      nav: NAV_OF[view],
      onNav: k => setView(k === 'diagnose' ? 'first' : live ? 'dash-plan' : SUB_HOME.run),
      subnav: isSim ? [['시뮬레이션 돌려보기', 'run'], ['결과 분석', 'result'], ['시뮬레이션 히스토리', 'saved']] : null,
      subValue: isSim ? SIM_SUB[view] : null,
      onSub: k => {
        if (editorLive && k === 'result') dropResultAddress();
        setView(SUB_HOME[k]);
      }
    };

    /* full-bleed screens without the app chrome */
    /* 연결 이력이 없는 계정이면 연결 안내로, 있으면 대시보드로 */
    if (view === 'intro') return <prototypeWindow.IntroScreen onNext={() => setView('login')} />;
    /* 로그인한 계정이 본인인증을 안 했으면 최초 1회 하게 한다. 이미 했으면 VerifyScreen 이 바로 통과시킨다 */
    if (view === 'login') return <prototypeWindow.LoginScreen socialNotice={socialNotice} onNext={() => setView('verify-login')} onSignup={() => setView('signup')} onReset={() => setView('reset')} />;
    /*
     * FE-001-2 — 제공자가 인가 코드를 달고 돌려보내는 자리 (AUTH-04).
     * 첫 로그인이면 계정 합치기까지 안내하는 `#verify`, 다시 온 계정이면 `#verify-login` 이다.
     * 카카오는 CI 를 주지 않으므로 본인인증은 그 화면이 이어받는다 (BR-024).
     */
    if (view === 'oauth') return <SocialCallbackScreen
      onAuthenticated={isNewUser => { setSocialNotice(null); setView(isNewUser ? 'verify' : 'verify-login'); }}
      onFailed={message => { setSocialNotice(message); setView('login'); }} />;
    if (view === 'reset') return <prototypeWindow.ResetScreen stage="ask" onStage={k => setView('reset-' + k)} onClose={() => setView('login')} />;
    if (view === 'reset-sent') return <prototypeWindow.ResetScreen stage="sent" onStage={k => setView('reset-' + k)} onClose={() => setView('login')} />;
    if (view === 'reset-new') return <prototypeWindow.ResetScreen stage="new" onStage={k => setView('reset-' + k)} onClose={() => setView('login')} />;
    /* FE-023 — 이메일 가입은 폼 안에서 본인인증을 마친다 (AUTH-15·16). 소셜 첫 로그인은 #verify 다 —
       그 버튼 연결은 FE-001-2 다 */
    if (view === 'signup') return <prototypeWindow.SignupScreen socialNotice={socialNotice} onNext={() => setView('guide')} onLogin={() => setView('login')} onReset={() => setView('reset')} />;
    if (view === 'verify' || view === 'verify-login') return <prototypeWindow.VerifyScreen returning={view === 'verify-login'} onNext={() => setView('guide')} onLogin={() => setView('login')} onReset={() => setView('reset')} />;
    /* 무엇을 해주는 서비스인지 먼저 보여주고(guide), 그다음 가게를 정하고(business), 자료를 연결한다(connect) */
    if (view === 'business') return <prototypeWindow.BusinessOnboard onNext={() => setView('connect')} />;
    if (view === 'guide') return <prototypeWindow.ConnectIntro onNext={() => setView('connect')} />;
    if (view === 'connect' || view.startsWith('connect-')) return <prototypeWindow.ConnectScreen
      live={live} stage={view === 'connect' ? 'idle' : view.slice('connect-'.length)} draft={connectionDraft}
      onNext={draft => {
        setConnectionDraft(draft);
        const userId = useSession.getState().user?.userId;
        setAnalysisRequest(live && userId && draft.businessId ? { userId, businessId: draft.businessId, collectionRequestId: crypto.randomUUID(), settlementStoreId: draft.settlementRequested ? draft.storeId : undefined } : null);
        setView('sync');
      }} />;
    if (view === 'sync') return <prototypeWindow.SyncScreen live={live} previewConfirmed={!!connectionDraft}
      startFor={analysisRequest}
      onDone={() => setView('twin')} onReview={() => setView('transaction-review')}
      onPreview={!live ? () => setView('twin') : undefined} onConnections={() => setView(connectionDraft ? 'connect-done' : 'connect')} />;
    if (view === 'mypage') return <prototypeWindow.MyPage onBack={() => setView('first')} onAlerts={() => setView('first-anomaly')} onLogout={() => setView('login')} onAddBusiness={() => setView('business')} />;

    const BARE = {
      twin: {
        account: false,
        render: () => <prototypeWindow.TwinReport live={live} stage="summary" onSimulate={() => setView('sim-intro')} onDash={() => setView('first')} onReview={() => setView('transaction-review')} onClassify={setClassify} />
      },
      'transaction-review': {
        account: false,
        render: () => <PrototypeTransactionReview onBack={() => setView('twin')} onDashboard={() => setView('first')} />
      },
      planned: {
        nav: 'diagnose',
        render: () => <PrototypePlannedCashFlows startNew={/[?&]new/.test(prototypeWindow.location.hash)} onBack={() => setView('first-flow')} onRebuild={() => setView('sync')} />
      },
      'settlement-review': {
        nav: 'diagnose',
        render: () => <PrototypeSettlementReview enabled={live} onBack={() => setView('first-flow')} onRebuild={() => setView('sync')} onGoTab={t => setView(t === '돈 흐름' ? 'first-flow' : t === '평소와 다른 점' ? 'first-anomaly' : 'first')} />
      },
      'month-detail': {
        nav: 'diagnose',
        render: () => live ? <TwinMonthDetail cursor={readMonthCursor(prototypeWindow.location.hash)} onBack={backToFlow} onSettlement={() => setView('settlement-review')} onGoTab={t => t === '돈 흐름' ? backToFlow() : setView(t === '평소와 다른 점' ? 'first-anomaly' : 'first')} /> : <prototypeWindow.MonthDetail live={false} onBack={() => setView('first-flow')} onGoTab={t => setView(t === '돈 흐름' ? 'first-flow' : t === '평소와 다른 점' ? 'first-anomaly' : 'first')} onClassify={setClassify} />
      },
      first: {
        render: () => <prototypeWindow.FirstDashboard live={live} onDetail={openMonth} onPlanned={() => setView('planned?new')} />
      },
      'first-flow': {
        nav: 'diagnose',
        render: () => <prototypeWindow.FirstDashboard live={live} tab="돈 흐름" onDetail={openMonth} onPlanned={() => setView('planned?new')} />
      },
      'first-anomaly': {
        nav: 'diagnose',
        render: () => <prototypeWindow.FirstDashboard live={live} tab="평소와 다른 점" onDetail={openMonth} onPlanned={() => setView('planned?new')} />
      },
      'dash-plan': {
        render: () => live ? <TwinPlanDashboard onGuideStart={() => setView('sim-pick')} onCreate={requestNew} onHistory={() => setView('saved')} canCreate={true} /> : <prototypeWindow.Dashboard applied={prototypeWindow.ACTIVE_PLAN} onCreate={requestNew}
          onScenario={() => {
            // Actual ACTIVE editing requires SCN-06 copy and complete SCN-03 input.
            // This dashboard remains a preview; do not infer a server draft from its cards.
            setDraftDialog('unavailable');
          }} />
      },
      'sim-intro': {
        render: () => <prototypeWindow.SimIntro onNext={() => setView('sim-pick')} onSkip={() => setView('sim-pick')} />
      },
      'sim-pick': {
        render: () => <prototypeWindow.SimPick key={draft.sessionId} picked={picked} amounts={amounts} draftState={pickState}
          recommendationContext={recommendationContext}
          onDraftChange={(p, a, state) => update({ picked: p, amounts: a, pickState: state })}
          onNext={p => { update({ picked: p }); setView('sim-when'); }} onBack={() => setView('sim-intro')} />
      },
      'sim-when': {
        render: () => <prototypeWindow.SimWhen key={draft.sessionId} picked={picked} spans={spans} plans={plans} autos={autos}
          onDraftChange={(sp, au, pl) => update({ spans: sp, autos: au, plans: pl })}
          onNext={(sp, au, pl) => { update({ spans: sp, autos: au, plans: pl }); setView('sim-type'); }}
          onBack={() => setView('sim-pick')} />
      },
      'sim-type': {
        /* 유형은 코드로, 비율은 퍼센트로 오간다. 화면이 보고만 한 값은 확인이 아니다 —
           이 유형으로 다음 단계에 갈 때 비율이 확인된다 (BR-046). */
        render: () => <prototypeWindow.SimType value={policy.profileType} pct={keepPct}
          onDraftChange={(t, p) => update({ policy: selectProfile(policy, t, p) })}
          onNext={(t, p) => { update({ policy: confirmProfile(policy, t, p) }); setView('sim-place'); }}
          onBack={() => setView('sim-when')} />
      },
      'sim-place': {
        // Saved scenario/version + public SIM/JOB adapters are not yet available here.
        render: () => <SimulationExecution onPreview={() => setView('sim-result')}>
          {({ start, blocked, panel }) => <prototypeWindow.SimPlace key={draft.sessionId + placementBasis} picked={picked} spans={spans} plans={plans} autos={autos} amounts={amounts} type={policy.profileType} pct={keepPct} onType={setProfile}
            placement={currentPlacement} placementSource={placementSource} inputVersion={draft.revision}
            onPlacementChange={value => update({ placement: { ...value, basis: placementBasis, source: placementSource } })}
            draftName={draft.name} onManageDraft={() => setDraftDialog('manage')} recommendationContext={recommendationContext}
            confirmedDirectEffects={pickState?.confirmedDirectEffects}
            onNext={start} executionBlocked={blocked} executionStatus={panel} onBack={() => setView('sim-type')} />}
        </SimulationExecution>
      },
      'sim-empty': {
        render: () => (
          <div style={{
            flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column',
            alignItems: 'center', justifyContent: 'center', gap: 14, paddingBottom: 70
          }}>
            <span style={{
              width: 46, height: 46, display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
              border: '1.5px solid var(--line-strong)', color: 'var(--ink-300)'
            }}>{prototypeWindow.lineIcon('chart', 22)}</span>
            <span style={{ font: '700 22px/1.4 var(--font-ui)', color: 'var(--text-title)' }}>아직 분석할 결과가 없어요</span>
            <span style={{
              width: 460, textAlign: 'center', textWrap: 'pretty',
              font: 'var(--fw-regular) var(--fs-sm)/1.75 var(--font-ui)', color: 'var(--text-muted)'
            }}>
              하고 싶은 일을 카드로 골라 시뮬레이션을 한 번 돌리면, 앞으로 1년이 어떻게 흘러가는지 여기서 분석해드려요.
            </span>
            <span style={{ paddingTop: 6 }}>
              <DS.Button variant="primary" size="lg" trailing="›" onClick={() => setView('sim-intro')}>시뮬레이션 돌려보기</DS.Button>
            </span>
          </div>
        )
      },
      'sim-result': {
        render: () => (
          <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 26 }}>
            <prototypeWindow.SimStepBar at={4} />
            <prototypeWindow.SimReport ripples={currentPlacement?.rip} picked={picked} spans={currentPlacement?.span || spans} plans={plans}
              onEdit={() => setView('sim-place')} live={editorLive} onEmpty={showEmptyResult} />
          </div>
        )
      },
      saved: {
        render: () => <PrototypeHistory live={live} onNew={requestNew} />
      }
    };
    const liveEditor = editorLive && newPlanViews.includes(view) && readiness.scope &&
      <>
        {view === 'sim-intro' && !readiness.simulationReady && readiness.error && <TwinNotice state={readiness} />}
        <LiveScenarioEditor view={view} onGo={setView} scope={readiness.scope} simulationReady={readiness.simulationReady} twinVersion={readiness.data?.twin.twinVersion} months={readiness.data?.baseline.monthly.map(row => row.month) ?? []} baseline={readiness.data?.baseline} />
      </>;
    if (BARE[view]) {
      return (<>
        <prototypeWindow.Shell steps={false} kpis={BARE[view].kpis} account={BARE[view].account !== false} {...nav}>{editorLive && newPlanViews.includes(view) ? (readiness.scope ? (
          <div style={{ display: 'flex', flexDirection: 'column', flex: '1 1 0%', minWidth: 0 }}>
            {readiness.simulationReady && <TwinPlanGateWithState state={readiness}>{null}</TwinPlanGateWithState>}
            {liveEditor}
          </div>
        ) : <TwinPlanGate>{null}</TwinPlanGate>) : BARE[view].render()}</prototypeWindow.Shell>
        {classify ? <prototypeWindow.ClassifyModal txn={classify} onClose={() => setClassify(false)} /> : null}
        <PreviewDraftDialog mode={draftDialog} name={draft.name} onClose={() => setDraftDialog(null)}
          onRename={rename} onNew={() => setDraftDialog('new')} onConfirmNew={startNew}
          onResume={draft.revision ? () => { setDraftDialog(null); setView(resumeView); } : undefined} />
      </>);
    }

    /* 목록에 없는 주소로 들어오면 첫 대시보드로 */
    return <prototypeWindow.Shell steps={false} {...nav}><prototypeWindow.FirstDashboard live={live} onDetail={openMonth} onPlanned={() => setView('planned?new')} /></prototypeWindow.Shell>;
  }

  /* 떠다니는 챗봇이 뜨는 화면 — 로그인한 뒤의 앱 화면이다. 로그인·가입·본인인증·가게 등록·연결 안내·
     연결·분석과 그 직후의 요약·거래 확인에는 띄우지 않는다 (Spec 2026-09-27-chat-launcher-and-sim-autopilot 2). */
  const CHAT_VIEWS = ['first', 'first-flow', 'first-anomaly', 'month-detail', 'planned', 'settlement-review',
    'sim-intro', 'sim-pick', 'sim-when', 'sim-type', 'sim-place', 'sim-result', 'sim-empty', 'saved', 'dash-plan', 'mypage'];
  /* 예전 "AI에게 물어보기" 화면 주소. 이제 화면이 아니라 패널을 연다 — 기존 링크(/ai/chat 포함) 호환 */
  const CHAT_HASH = 'aichat';

  /* ── 실제 웹앱 — 한 화면씩 이동합니다 ─────────────────────── */
  export function PrototypeV7App({ editorLive = true } = {}) {
    /* 주소창 #해시로 화면을 기억해요 */
    const KEYS = SCREENS.map(([k]) => k);
    const fromHash = () => {
      /* FE-001-2 — 소셜 콜백은 경로로 온다. OAuth 리다이렉트 주소에는 #fragment 를 쓸 수 없다 */
      if (isSocialCallbackPath(prototypeWindow.location.pathname)) return 'oauth';
      const h = (prototypeWindow.location.hash || '').replace('#', '');
      if (h.split('?')[0] === 'twin-review') return h.replace('twin-review', 'transaction-review');
      if (h === 'ai' || h === 'ask') return 'sim-intro';
      if (h.split('?')[0] === CHAT_HASH) return 'first';
      return KEYS.includes(h.split('?')[0]) ? h : 'intro';
    };
    const [route, setView] = React.useState(fromHash);
    const routeRef = React.useRef(route);
    routeRef.current = route;
    const view = route.split('?')[0];
    /* 패널 열림은 연 사람에게 묶는다. 로그아웃 뒤 다시 로그인했을 때 저절로 열리지 않는다 */
    const chatUser = useSession(s => (s.accessToken && s.user?.userId) || null);
    const [chatOpenFor, setChatOpenFor] = React.useState(null);
    if (!chatUser && chatOpenFor !== null) setChatOpenFor(null);
    const chatOpen = !!chatUser && chatOpenFor === chatUser;
    const openChat = React.useCallback(() => setChatOpenFor(useSession.getState().user?.userId ?? null), []);
    const closeChat = React.useCallback(() => setChatOpenFor(null), []);
    const chatVisible = !!chatUser && CHAT_VIEWS.includes(view);
    const responsive = ['twin', 'planned', 'first', 'first-flow', 'first-anomaly', 'month-detail', 'transaction-review', 'settlement-review', 'sim-intro', 'sim-pick', 'sim-when', 'sim-type', 'sim-place', 'sim-result', 'sim-empty', 'saved', 'dash-plan'].includes(view);
    /* 좁은 창에서는 화면 전체를 비례 축소해 잘리지 않게 해요 */
    const [scale, setScale] = React.useState(1);
    React.useEffect(() => {
      const fit = () => {
        const w = document.documentElement.clientWidth;
        const sc = responsive || w >= 1280 ? 1 : Math.max(0.5, w / 1280);
        setScale(sc);
        /* zoom 좌표계에서도 창 전체 높이를 쓰도록 보정 */
        document.documentElement.style.setProperty('--app-h', Math.round(document.documentElement.clientHeight / sc) + 'px');
      };
      fit();
      prototypeWindow.addEventListener('resize', fit);
      return () => prototypeWindow.removeEventListener('resize', fit);
    }, [responsive]);



    React.useEffect(() => {
      const onHash = () => {
        /* #aichat 은 보던 화면(처음 들어온 것이면 첫 대시보드) 위에 패널을 연다 */
        if (prototypeWindow.location.hash.slice(1).split('?')[0] === CHAT_HASH) {
          prototypeWindow.history.replaceState(null, '', '#' + routeRef.current);
          openChat();
          return;
        }
        const next = fromHash();
        if (prototypeWindow.location.hash === '#ai' || prototypeWindow.location.hash === '#ask') {
          prototypeWindow.history.replaceState(null, '', '#sim-intro');
        }
        if (prototypeWindow.location.hash.slice(1).split('?')[0] === 'twin-review') {
          prototypeWindow.history.replaceState(null, '', '#' + next);
        }
        setView(next);
      };
      onHash();
      prototypeWindow.addEventListener('hashchange', onHash);
      return () => prototypeWindow.removeEventListener('hashchange', onHash);
    }, []);

    const go = k => {
      if (!KEYS.includes(k.split('?')[0])) return;
      setView(k);
      if (prototypeWindow.location.hash !== '#' + k) prototypeWindow.history.pushState(null, '', '#' + k);
      prototypeWindow.scrollTo({ top: 0 });
    };

    return (
      <div className={responsive ? 'prototype-responsive' : undefined} data-view={view} style={{
        minHeight: '100vh', background: 'var(--bg-app)', display: 'flex', flexDirection: 'column',
        /* 떠 있는 챗봇 버튼이 화면 맨 아래 버튼을 가리지 않게 바닥 여백을 늘린다 */
        ...(chatVisible ? { '--footer-h': '96px' } : null)
      }}>
        {/* 핵심 시뮬레이션 화면은 축소 없이 재배열합니다. */}
        <div style={{
          flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column',
          zoom: scale
        }}>
          <ScreenView view={view} onGo={go} live editorLive={editorLive} />
        </div>
        {/* 화면 밖(축소 영향 없음)에 둔다. 화면을 옮겨도 내리지 않아 대화가 남는다. 사용자가 바뀌면 새로 연다 */}
        {chatUser ? <ChatLauncher key={chatUser} visible={chatVisible} open={chatOpen} onOpen={openChat} onClose={closeChat} /> : null}
      </div>
    );
  }
