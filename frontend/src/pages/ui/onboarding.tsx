// @ts-nocheck -- mechanically preserved v7 screen behavior; typed at the app boundary.
/* eslint-disable */
import React from 'react'
import { SyncStatus } from '@/features/job-status'
import { BankAccounts, Waiting } from '@/features/bank-connection/BankAccounts'
import { heldCardApi, seedPartialNotice } from '@/features/held-cards/api'
import { useSelectedBusiness } from '@/features/business'
import { TwinAnalysis } from '@/features/twin/TwinAnalysis'
import { TwinReport as ConnectedTwinReport } from '@/features/twin/TwinReport'
import { PrototypeRecurringReview } from '@/features/recurring-review/PrototypeRecurringReview'
import { POS_STANDARD_IMPORT_CONFIG, useDeliveryImport, useImportFiles } from '@/features/importfile/useDeliveryImport'
import { importApi, provenanceLabel } from '@/features/importfile/api'
import { ApiError } from '@/shared/api'
import {
  authFailure, passwordRules, socialBlockedReason, startSocialLogin, takeResetTokenFromLocation,
  useConfirmPasswordReset, useEmailAvailability, useLogin, useRequestPasswordReset, useResetRequest, useSignup, useSession
} from '@/features/auth'
import {
  INDUSTRY_LABELS, formatReserveAmount, parseReserveAmount, roleLabel, storeOnboardingFailure,
  useBusinesses, useBusinessOnboarding, useRestoreSelectedBusiness
} from '@/features/business'
import {
  PROVIDER_LABELS, useIdentities, useIdentityVerification, useLinkIdentity,
  useSignupVerification, verificationFailureMessage
} from '@/features/identity'
import { A, DS, prototypeWindow } from '@/shared/lib/prototype-runtime'
import { PrototypeDialog, PrototypeDialogTitle } from '@/shared/ui/PrototypeDialog'
const LFASSET = A;
(function () {
  const { Panel, Button, Badge, TipBox, ProgressSteps, StatCard, GameCard, LineChart, InsightItem, Input } = prototypeWindow.DS;
  const A = n => LFASSET(n);

  /* FE-001-1 — 입력 아래 오류 한 줄. 원본 hint 와 같은 크기, 색만 danger */
  const FieldError = ({ text }) => text ? (
    <span role="alert" style={{ font: 'var(--fw-regular) var(--fs-xs)/1.4 var(--font-ui)', color: 'var(--danger-text)' }}>{text}</span>
  ) : null;

  /* FE-001-1 — 비밀번호 규칙 체크 표시. 원본 ResetPassword 'new' 단계의 마크업을 그대로 쓴다 */
  const RuleList = ({ rules }) => (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
      {rules.map(([t, ok]) => (
        <span key={t} style={{ display: 'flex', alignItems: 'center', gap: 7 }}>
          <span style={{
            width: 14, height: 14, flex: '0 0 auto', borderRadius: 2, display: 'flex', alignItems: 'center', justifyContent: 'center',
            background: ok ? 'var(--ink-900)' : 'var(--white)', border: '1px solid ' + (ok ? 'var(--ink-900)' : 'var(--line-strong)'),
            color: 'var(--white)', font: 'var(--fw-bold) 8px/1 var(--font-ui)'
          }}>{ok ? '✓' : ''}</span>
          <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.5 var(--font-ui)', color: ok ? 'var(--text-body)' : 'var(--text-muted)' }}>{t}</span>
        </span>
      ))}
    </div>
  );

  /*
   * 로그인·가입·비밀번호 재설정이 같은 면과 같은 버튼 위계를 쓴다. 화면마다 다르게 그리면
   * 같은 앱으로 읽히지 않는다. 가게 온보딩 카드와도 같은 값이다.
   */
  const AUTH_CARD = {
    boxSizing: 'border-box', width: 420, display: 'flex', flexDirection: 'column', gap: 12,
    padding: '28px 26px 24px', background: 'var(--white)',
    border: '1px solid var(--line)', borderRadius: 18
  };
  /** 화면의 주 동작. 한 화면에 하나뿐이다 */
  const authPrimary = disabled => ({
    all: 'unset', boxSizing: 'border-box', width: '100%', height: 54,
    display: 'flex', alignItems: 'center', justifyContent: 'center',
    borderRadius: 12, font: '700 16px/1 var(--font-ui)',
    cursor: disabled ? 'not-allowed' : 'pointer',
    background: disabled ? 'var(--ink-200)' : 'var(--brand)',
    color: disabled ? 'var(--ink-300)' : 'var(--white)',
    transition: 'background var(--dur) var(--ease)'
  });
  /** 곁다리 동작. 색면을 두 개 두지 않는다 */
  const authQuiet = disabled => ({
    all: 'unset', boxSizing: 'border-box', width: '100%', height: 48,
    display: 'flex', alignItems: 'center', justifyContent: 'center', gap: 8,
    borderRadius: 12, background: 'var(--white)',
    boxShadow: 'inset 0 0 0 1px var(--line-strong)',
    color: disabled ? 'var(--ink-300)' : 'var(--text-body)', font: '400 14px/1 var(--font-ui)',
    cursor: disabled ? 'not-allowed' : 'pointer',
    transition: 'opacity var(--dur) var(--ease)'
  });
  const AuthTitle = ({ children, note }) => (
    <span style={{ display: 'flex', flexDirection: 'column', gap: 5, paddingBottom: 4 }}>
      <span style={{ font: '700 21px/1.4 var(--font-ui)', color: 'var(--text-title)', letterSpacing: '-.01em' }}>{children}</span>
      {note ? <span style={{ font: '400 13px/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>{note}</span> : null}
    </span>
  );
  /** 카드 아래 한 줄짜리 되돌아가기 */
  const AuthBackLink = ({ onClick, children }) => (
    <button type="button" onClick={onClick} style={{
      all: 'unset', cursor: 'pointer', alignSelf: 'center', paddingTop: 4,
      font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)'
    }}>{children}</button>
  );

  prototypeWindow.OnboardSteps = function OnboardSteps({ step = 0 }) {
    const items = ['가게 연결', '거래 확인', '완료'];
    return (
      <div style={{ display: 'flex', alignItems: 'center', gap: 10, justifyContent: 'center' }}>
        {items.map((t, i) => (
          <React.Fragment key={t}>
            {i > 0 ? <span style={{ width: 46, height: 1, background: 'var(--line)' }} /> : null}
            <span style={{ display: 'inline-flex', alignItems: 'center', gap: 7 }}>
              <span style={{
                width: 20, height: 20, borderRadius: 'var(--radius-pill)', display: 'flex', alignItems: 'center', justifyContent: 'center',
                background: i <= step ? 'var(--blue-500)' : 'var(--ivory-100)', border: '1px solid ' + (i <= step ? 'var(--blue-500)' : 'var(--line)'),
                color: i <= step ? 'var(--white)' : 'var(--text-muted)', font: 'var(--fw-bold) 10px/1 var(--font-num)'
              }}>{i + 1}</span>
              <span style={{ font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-ui)', color: i <= step ? 'var(--text-title)' : 'var(--text-muted)' }}>{t}</span>
            </span>
          </React.Fragment>
        ))}
      </div>
    );
  };

  /*
   * 소셜 로그인 버튼 (로그인·회원가입 공용 · FE-001-2 · AUTH-04).
   *
   * 누르면 제공자 인증 페이지로 나간다. 인가 코드를 달고 돌아오는 것은 콜백 화면이 받는다.
   * **버튼만 눌러서 다음 화면으로 가지 않는다** — 그러면 로그인하지 않은 사람이 앱에
   * 들어온다 (FR-AUTH-001 인수조건).
   *
   * 설정이 없는 제공자는 자리를 남긴 채 비활성이다. 제공자를 코드로 특별 취급하지 않는다 —
   * `.env` 가 채워지면 이 컴포넌트는 그대로 두고 켜진다.
   */
  prototypeWindow.SocialAuth = function SocialAuth({ notice }) {
    const [failure, setFailure] = React.useState(notice || null);
    const [leaving, setLeaving] = React.useState(null);
    /*
      주 동작(로그인·가입)과 같은 무게로 그리지 않는다. 꽉 찬 색면이 둘이면 어디를 눌러야
      하는지 흐려진다. 테두리만 두른 조용한 줄로 두고, 제공자는 로고 색으로만 알린다.
    */
    const MARK = {
      KAKAO: { src: 'mark-kakao.png', label: '카카오로 시작하기' }
    };
    const PROVIDERS = ['KAKAO'];
    const go = provider => {
      setFailure(null);
      setLeaving(provider);
      /* 시작하지 못하면 사유가 돌아온다. 성공이면 이 페이지는 곧 사라진다 */
      const blocked = startSocialLogin(provider);
      if (blocked) { setLeaving(null); setFailure(blocked); }
    };
    return (
      <span style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
        {PROVIDERS.map(provider => {
          const mark = MARK[provider];
          const blocked = socialBlockedReason(provider);
          const busy = leaving === provider;
          return (
            <button key={provider} type="button" onClick={() => go(provider)}
              disabled={!!blocked || !!leaving} title={blocked || mark.label}
              aria-label={blocked ? `${mark.label} — ${blocked}` : mark.label}
              style={{
                all: 'unset', boxSizing: 'border-box', width: '100%', height: 48,
                display: 'flex', alignItems: 'center', justifyContent: 'center', gap: 8,
                borderRadius: 12, background: 'var(--white)',
                boxShadow: 'inset 0 0 0 1px var(--line-strong)',
                color: 'var(--text-body)', font: '400 14px/1 var(--font-ui)',
                cursor: blocked ? 'not-allowed' : 'pointer',
                opacity: blocked ? .45 : busy ? .6 : 1,
                transition: 'opacity var(--dur) var(--ease)'
              }}>
              {/* 전역 img 규칙이 pixelated 라 로고가 계단처럼 깨진다. 이 로고만 되돌린다 */}
              <img src={A(mark.src)} width={18} height={18} alt=""
                style={{ imageRendering: 'auto', display: 'block', borderRadius: 4 }} />
              {busy ? '이동하는 중…' : mark.label}
            </button>
          );
        })}
        {PROVIDERS.some(p => socialBlockedReason(p)) ? (
          <span style={{ textAlign: 'center', font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
            {PROVIDERS.map(p => socialBlockedReason(p)).filter(Boolean).join(' ')}
          </span>
        ) : null}
        <FieldError text={failure} />
      </span>
    );
  };

  /* 비밀번호 찾기 — 모달 안에도, 페이지로도 쓰는 본문 */
  prototypeWindow.ResetPassword = function ResetPassword({ stage = 'ask', onStage, onClose }) {
    /* FE-001-1 — 단계마다 다시 마운트되므로 요청한 이메일은 feature 스토어에 남긴다 */
    const requestedEmail = useResetRequest(s => s.email);
    /* 메일 발송 전까지의 임시 경로 — 서버가 테스트 모드면 요청 응답에 Token 이 실려 온다 */
    const issuedToken = useResetRequest(s => s.token);
    const [email, setEmail] = React.useState(requestedEmail);
    const [pw, setPw] = React.useState('');
    const [pw2, setPw2] = React.useState('');
    const [mismatch, setMismatch] = React.useState('');
    const request = useRequestPasswordReset();
    const confirm = useConfirmPasswordReset();
    const requestFailure = request.error ? authFailure(request.error) : null;
    const confirmFailure = confirm.error ? authFailure(confirm.error) : null;
    /* 토큰은 마운트 때 한 번 읽고 주소창에서 지운다 — state 에만 남는다 */
    const [linkToken] = React.useState(() => stage === 'new' ? takeResetTokenFromLocation() : null);
    /* 메일 링크가 먼저다. 발송이 붙으면 issuedToken 은 항상 null 이라 이 줄만 남는다 */
    const token = linkToken || issuedToken;
    const go = k => (onStage ? onStage(k) : null);
    const submitRequest = e => {
      e.preventDefault();
      if (request.isPending) return;
      /* Token 을 받았으면 메일을 기다릴 이유가 없다 — 곧바로 새 비밀번호 단계다 */
      request.mutate(email, { onSuccess: issued => go(issued ? 'new' : 'sent') });
    };
    const resend = e => { e.preventDefault(); if (!request.isPending) request.mutate(requestedEmail || email); };
    const submitNew = e => {
      e.preventDefault();
      if (confirm.isPending || !token) return;
      if (pw !== pw2) { setMismatch('두 번 입력한 비밀번호가 달라요.'); return; }
      setMismatch('');
      confirm.mutate({ token, newPassword: pw }, { onSuccess: () => onClose && onClose() });
    };

    const H = ({ title, body }) => <AuthTitle note={body}>{title}</AuthTitle>;
    const Back = ({ label = '로그인으로 돌아가기' }) => (
      <AuthBackLink onClick={onClose}>‹ {label}</AuthBackLink>
    );

    if (stage === 'sent') {
      return (
        <div style={AUTH_CARD}>
          <H title="메일을 보냈어요" body={'계정이 있으면 재설정 링크를 ' + (requestedEmail || email) + ' 로 보냈어요. 링크는 30분 동안 쓸 수 있어요.'} />
          <div style={{ display: 'flex', flexDirection: 'column', gap: 10, padding: '16px 18px', border: '1px solid var(--line)', borderRadius: 'var(--radius-md)' }}>
            {['메일함에서 앞서가게 메일을 열어주세요', '메일 안 [비밀번호 새로 만들기] 링크를 누르면 새 비밀번호 화면으로 돌아와요'].map((t, k) => (
              <span key={t} style={{ display: 'flex', alignItems: 'flex-start', gap: 8 }}>
                <span style={{
                  width: 16, height: 16, flex: '0 0 auto', marginTop: 1, borderRadius: 8,
                  border: '1px solid var(--line-strong)', display: 'flex', alignItems: 'center', justifyContent: 'center',
                  font: 'var(--fw-bold) 9px/1 var(--font-num)', color: 'var(--text-muted)'
                }}>{k + 1}</span>
                <span style={{ font: 'var(--fw-regular) 14px/1.5 var(--font-ui)', color: 'var(--text-body)' }}>{t}</span>
              </span>
            ))}
          </div>
          {/*
            여기엔 "메일 확인했어요" 같은 다음 단계 버튼을 두지 않는다. 새 비밀번호 화면은
            메일 안의 실제 링크(?token=...#reset-new)로만 들어갈 수 있고, 이 화면 자체에는
            유효한 Token 이 없다 — 버튼으로 그냥 넘겨버리면 비밀번호를 바꿀 수 없는 채로
            멈추는 화면이 된다 (S15P21A308-452).
          */}
          <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            <span style={{ textAlign: 'center', font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
              메일이 안 보이면 스팸함을 확인해주세요. <a href="#resend" onClick={resend}>{request.isPending ? '보내는 중…' : '다시 보내기'}</a>
            </span>
            <FieldError text={requestFailure?.message} />
            <Back />
          </div>
        </div>
      );
    }

    if (stage === 'new') {
      return (
        <form onSubmit={submitNew} noValidate style={AUTH_CARD}>
          <H title="새 비밀번호를 정해주세요" body="앞으로 이 비밀번호로 로그인해요." />
          <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
            <Input label="새 비밀번호" type="password" autoComplete="new-password" placeholder="8자 이상, 영문·숫자·특수문자 중 2종" value={pw} onChange={e => setPw(e.target.value)} />
            <FieldError text={confirmFailure?.fields.newPassword} />
            <Input label="새 비밀번호 확인" type="password" autoComplete="new-password" placeholder="한 번 더 입력해주세요" value={pw2} onChange={e => setPw2(e.target.value)} />
            <FieldError text={mismatch} />
            <RuleList rules={passwordRules(pw, pw2)} />
          </div>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            <button type="submit" disabled={confirm.isPending || !token} style={authPrimary(confirm.isPending || !token)}>
              {confirm.isPending ? '바꾸는 중…' : '비밀번호 바꾸고 로그인'}
            </button>
            {!token ? (
              <span style={{ textAlign: 'center', font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
                메일의 [비밀번호 새로 만들기] 링크로 들어오면 바꿀 수 있어요.
              </span>
            ) : null}
            <FieldError text={confirmFailure?.message || confirmFailure?.fields.token} />
            {confirmFailure ? <a href="#reset" onClick={e => { e.preventDefault(); go('ask'); }} style={{ alignSelf: 'center', font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)' }}>재설정 링크 다시 받기</a> : null}
            <Back />
          </div>
        </form>
      );
    }

    return (
      <form onSubmit={submitRequest} noValidate style={AUTH_CARD}>
        {/* 메일 발송 여부로 문구가 갈리지 않게 쓴다 — 링크를 보낼 때도, 바로 넘어갈 때도 맞는 말이다 */}
        <H title="비밀번호를 잊으셨나요?" body="가입할 때 쓴 이메일을 알려주세요." />
        <Input label="이메일" type="email" autoComplete="email" placeholder="example@apseogage.kr" value={email} onChange={e => setEmail(e.target.value)} />
        <FieldError text={requestFailure?.fields.email || requestFailure?.message} />
        <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
          <button type="submit" disabled={request.isPending} style={authPrimary(request.isPending)}>
            {request.isPending ? '확인 중…' : '비밀번호 재설정하기'}
          </button>
          <Back />
        </div>
      </form>
    );
  };

  /* 전체 구조 확인용 — 도화지에서 페이지로 펼쳐 봅니다 */
  prototypeWindow.ResetScreen = function ResetScreen({ stage, onStage, onClose }) {
    return (
      <prototypeWindow.Page align="center" justify="center" gap={0} header={<prototypeWindow.OnboardHeader />}>
        <prototypeWindow.ResetPassword stage={stage} onStage={onStage} onClose={onClose} />
      </prototypeWindow.Page>
    );
  };

  /* SCR-00 인트로 — 끝나면 로고가 헤더 자리로 줄어들며 로그인으로 넘어갑니다 */
  prototypeWindow.IntroScreen = function IntroScreen({ onNext, autoAdvance = true }) {
    const [run, setRun] = React.useState(0);
    const [phase, setPhase] = React.useState('play');
    const STRIPE = "repeating-linear-gradient(90deg, #E8442C 0 1.5%, #FFFFFF 1.5% 2%, #FFD23F 2% 3.3%, #FFFFFF 3.3% 3.8%, #EB467E 3.8% 5.2%, #FFFFFF 5.2% 5.8%, #12A26B 5.8% 7%, #FFFFFF 7% 7.6%, #2967D8 7.6% 9.2%, #FFFFFF 9.2% 9.8%)";
    const D = 4.2;

    React.useEffect(() => {
      setPhase('play');
      if (!autoAdvance) return;
      const a = setTimeout(() => setPhase('morph'), (D + 0.5) * 1000);
      const b = setTimeout(() => onNext && onNext(), (D + 0.5 + 0.95) * 1000);
      return () => { clearTimeout(a); clearTimeout(b); };
    }, [run, autoAdvance]);

    const morph = phase === 'morph';
    /* 인트로 로고 중심 (640, 387) → 헤더 로고 중심 (92, 75) */
    const groupStyle = {
      position: 'absolute', inset: 0, zIndex: 5,
      transformOrigin: '640px 387px',
      transform: morph ? 'translate(-548px, -312px) scale(.167)' : 'none',
      transition: 'transform .95s cubic-bezier(.6,0,.2,1)'
    };
    const wordBase = {
      position: 'absolute', inset: 0, display: 'flex', alignItems: 'center', justifyContent: 'center',
      paddingTop: '2%', boxSizing: 'border-box', fontFamily: "'Song Myung', serif",
      fontSize: 132, lineHeight: 1, whiteSpace: 'nowrap'
    };

    return (
      <div key={run} onClick={() => { if (!morph) onNext && onNext(); }} style={{
        width: '100%', minWidth: 1280, minHeight: 'var(--app-h, 100vh)', position: 'relative', background: 'var(--white)',
        boxSizing: 'border-box', overflow: 'hidden', cursor: morph ? 'default' : 'pointer'
      }}>
        {/* 다음 화면을 아래에 깔아 두고 밝아지게 합니다 */}
        {morph ? (
          <div style={{
            position: 'absolute', inset: 0, opacity: 0, pointerEvents: 'none',
            animation: 'lfFadeIn .55s ease-out .3s forwards'
          }}>
            <prototypeWindow.LoginScreen hideLogo onNext={() => {}} onSignup={() => {}} onReset={() => {}} />
          </div>
        ) : null}

        {/* 색동 띠 */}
        <div style={{
          position: 'absolute', inset: 0, backgroundImage: STRIPE, backgroundSize: '200% 100%',
          opacity: morph ? 0 : 1, transition: 'opacity .3s',
          animation: 'agBandA ' + D + 's cubic-bezier(.4,0,.2,1) both, agDrift2 ' + D + 's linear both'
        }} />

        <div style={groupStyle}>
          {/* 지붕 그래프 */}
          <svg viewBox="0 0 348 132" fill="none" style={{
            position: 'absolute', left: '55%', top: '33%', width: '19%',
            opacity: morph ? 0 : 1, transition: 'opacity .45s ease-out',
            animation: 'agGraphInR ' + D + 's cubic-bezier(.2,.7,.2,1) both'
          }}>
            <g transform="rotate(9 174 66)">
              <path d="M12 74 C 48 70, 84 48, 112 18 C 134 44, 156 62, 180 64 C 206 66, 228 48, 248 24 C 268 52, 296 82, 320 104"
                stroke="#171514" strokeWidth="11" strokeDasharray="24 15" strokeLinecap="round" fill="none" />
              <circle r="13" fill="#E8442C" style={{
                offsetPath: "path('M12 74 C 48 70, 84 48, 112 18 C 134 44, 156 62, 180 64 C 206 66, 228 48, 248 24')",
                animation: 'agDot3 ' + D + 's cubic-bezier(.45,0,.15,1) both'
              }} />
            </g>
          </svg>

          {/* 색동으로 채워진 글자 */}
          <div style={{
            ...wordBase, color: 'transparent', WebkitBackgroundClip: 'text', backgroundClip: 'text',
            backgroundImage: STRIPE, backgroundSize: '200% 100%',
            animation: 'agStripeIn ' + D + 's ease-out both, agDrift2 ' + D + 's linear both'
          }}>앞서가게</div>

          {/* 정착한 글자 */}
          <div style={{ ...wordBase, color: '#171514', animation: 'agColorIn ' + D + 's ease-out both' }}>
            <span style={{ color: '#E8442C' }}>앞서</span>가게
          </div>
        </div>

        {/* 카피 — 모핑이 시작되면 먼저 사라집니다 */}
        <div style={{
          position: 'absolute', left: 0, right: 0, bottom: 118,
          display: 'flex', justifyContent: 'center',
          opacity: morph ? 0 : undefined,
          animation: morph ? 'none' : 'agTail ' + D + 's cubic-bezier(.2,.8,.2,1) both',
          transition: 'opacity .3s ease-out'
        }}>
          <span style={{ font: '400 19px/1.7 var(--font-ui)', color: 'var(--text-muted)', textAlign: 'center' }}>
            카드 단말기와 통장을 이어, 앞으로 1년의 현금을 미리 봅니다.
          </span>
        </div>

        {!autoAdvance ? (
          <span style={{
            position: 'absolute', right: 24, bottom: 20,
            font: '400 12px/1 var(--font-ui)', color: 'var(--ink-300)'
          }}>화면을 누르면 다시 재생돼요</span>
        ) : null}
      </div>
    );
  };

  /* SCR-01 로그인 — 처음 들어왔을 때 */
  prototypeWindow.LoginScreen = function LoginScreen({ onNext, onSignup, onReset, hideLogo, socialNotice }) {
    const [email, setEmail] = React.useState('');
    const [pw, setPw] = React.useState('');
    const [keep, setKeep] = React.useState(true);
    /* FE-001-1 — AUTH-03. 판정은 서버, 화면은 결과만 보여준다 */
    const login = useLogin();
    const failure = login.error ? authFailure(login.error) : null;
    /* 제출 경로는 form onSubmit 하나다(버튼 클릭·Enter 모두). noValidate — 판정은 서버가 한다 */
    const submit = e => {
      e.preventDefault();
      if (login.isPending) return;
      login.mutate({ email, password: pw, keep }, { onSuccess: () => onNext && onNext() });
    };
    return (
      <prototypeWindow.Page align="center" justify="center" gap={0} header={<prototypeWindow.OnboardHeader hideLogo={hideLogo} />}>
        <form onSubmit={submit} noValidate style={AUTH_CARD}>
          <AuthTitle>로그인</AuthTitle>
          <Input label="이메일" type="email" autoComplete="email" placeholder="example@apseogage.kr" value={email} onChange={e => setEmail(e.target.value)} />
          <FieldError text={failure?.fields.email} />
          <Input label="비밀번호" type="password" autoComplete="current-password" placeholder="비밀번호를 입력해주세요" value={pw} onChange={e => setPw(e.target.value)} />
          <FieldError text={failure?.fields.password} />
          <span style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
            <button type="button" onClick={() => setKeep(v => !v)} style={{
              all: 'unset', cursor: 'pointer', display: 'flex', alignItems: 'center', gap: 8, flex: 1
            }}>
              <span style={{
                width: 16, height: 16, flex: '0 0 auto', borderRadius: 2, display: 'flex', alignItems: 'center', justifyContent: 'center',
                background: keep ? 'var(--ink-900)' : 'var(--white)', border: '1px solid ' + (keep ? 'var(--ink-900)' : 'var(--line-strong)'),
                color: 'var(--white)', font: 'var(--fw-bold) 9px/1 var(--font-ui)'
              }}>{keep ? '✓' : ''}</span>
              <span style={{ font: 'var(--fw-regular) var(--fs-sm)/1.5 var(--font-ui)', color: 'var(--text-body)' }}>로그인 상태 유지</span>
            </button>
            <a href="#reset" onClick={e => { e.preventDefault(); onReset && onReset(); }} style={{ font: 'var(--fw-regular) var(--fs-sm)/1.5 var(--font-ui)' }}>비밀번호 찾기</a>
          </span>
          <FieldError text={failure?.message} />
          <button type="submit" disabled={login.isPending} style={authPrimary(login.isPending)}>
            {login.isPending ? '로그인 중…' : '로그인'}
          </button>
          {/* 간편 로그인은 아래에, 주 동작보다 조용하게 */}
          <span style={{ display: 'flex', alignItems: 'center', gap: 10, padding: '6px 0 2px' }}>
            <span style={{ flex: 1, height: 1, background: 'var(--line)' }} />
            <span style={{ font: '400 12px/1 var(--font-ui)', color: 'var(--text-muted)' }}>간편 로그인</span>
            <span style={{ flex: 1, height: 1, background: 'var(--line)' }} />
          </span>
          <prototypeWindow.SocialAuth notice={socialNotice} />
          <span style={{ textAlign: 'center', paddingTop: 8, font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
            계정이 없으신가요? <a href="#signup" onClick={e => { e.preventDefault(); onSignup && onSignup(); }}>회원가입</a>
          </span>
        </form>
      </prototypeWindow.Page>
    );
  };

  /* SCR-01b 회원가입 */
  prototypeWindow.SignupScreen = function SignupScreen({ onNext, onLogin, onReset, socialNotice }) {
    const [email, setEmail] = React.useState('');
    const [pw, setPw] = React.useState('');
    /* 동의는 사용자가 눌러야 한다 — 프로토타입의 기본 켜짐은 데모 값이다 */
    const [agree, setAgree] = React.useState(false);
    /* FE-001-1 — AUTH-01 중복 확인은 blur 시 힌트, AUTH-02 가입은 서버 판정 */
    const availability = useEmailAvailability();
    const signup = useSignup();
    /* FE-023 — 가입 전 본인인증 (AUTH-15·16). 인증을 마쳐야 제출이 열린다 */
    const verify = useSignupVerification();
    const [verified, setVerified] = React.useState(null);
    const verifyFailure = verificationFailureMessage(verify.error);
    /* 이 CI 로 이미 가입한 계정이 있다 — 새로 만들지 않고 로그인·재설정으로 보낸다 */
    const existing = verified && verified.linkable ? verified.linkCandidate : null;
    const failure = signup.error ? authFailure(signup.error) : null;
    const alreadyRegistered = signup.error?.body?.code === 'CI_ALREADY_REGISTERED';
    const availabilityHint = availability.data && availability.variables === email
      ? (availability.data.available ? '사용할 수 있는 이메일이에요.'
        : availability.data.reason === 'INVALID_FORMAT' ? '이메일 형식을 확인해 주세요.' : '이미 가입된 이메일이에요. 로그인해 주세요.')
      : undefined;
    const checkEmail = () => { if (email && !availability.isPending) availability.mutate(email); };
    const submit = e => {
      e.preventDefault();
      /* 인증을 마치지 않았거나 이미 가입된 사람이면 보내지 않는다 */
      if (signup.isPending || !agree || !verified || existing) return;
      signup.mutate({
        email, password: pw, nickname: '사장님', termsAgreed: agree,
        identityVerificationId: verified.identityVerificationId,
      }, { onSuccess: () => onNext && onNext() });
    };
    return (
      <prototypeWindow.Page align="center" justify="center" gap={0} header={<prototypeWindow.OnboardHeader />}>
        <form onSubmit={submit} noValidate style={AUTH_CARD}>
          <AuthTitle>회원가입</AuthTitle>
          <Input label="이메일" type="email" autoComplete="email" placeholder="example@apseogage.kr" value={email} onChange={e => setEmail(e.target.value)} onBlur={checkEmail} hint={availabilityHint} />
          <FieldError text={failure?.fields.email} />
          {/*
            확인 칸을 두지 않는다. 눈 아이콘으로 입력한 값을 그대로 볼 수 있어 오타를 그 자리에서
            잡을 수 있고, 같은 값을 두 번 받는 칸이 가입 화면을 한 칸 더 길게 만든다.
            비밀번호를 잊었을 때의 안전망은 재설정 흐름이 맡는다 (AUTH-06).
          */}
          <Input label="비밀번호" type="password" autoComplete="new-password" placeholder="8자 이상, 영문·숫자·특수문자 중 2종" value={pw} onChange={e => setPw(e.target.value)} />
          <FieldError text={failure?.fields.password} />
          {pw ? <RuleList rules={passwordRules(pw)} /> : null}
          <button type="button" onClick={() => setAgree(v => !v)} style={{
            all: 'unset', cursor: 'pointer', display: 'flex', alignItems: 'center', gap: 8, padding: '2px 0'
          }}>
            <span style={{
              width: 16, height: 16, flex: '0 0 auto', borderRadius: 2, display: 'flex', alignItems: 'center', justifyContent: 'center',
              background: agree ? 'var(--ink-900)' : 'var(--white)', border: '1px solid ' + (agree ? 'var(--ink-900)' : 'var(--line-strong)'),
              color: 'var(--white)', font: 'var(--fw-bold) 9px/1 var(--font-ui)'
            }}>{agree ? '✓' : ''}</span>
            <span style={{ font: 'var(--fw-regular) var(--fs-sm)/1.5 var(--font-ui)', color: 'var(--text-body)' }}>
              서비스 이용약관과 개인정보 처리방침에 동의해요. <span style={{ color: 'var(--text-muted)' }}>(필수)</span>
            </span>
          </button>
          {/*
            본인 인증 — 가입의 선행 조건이다 (FR-AUTH-007). 계정이 만들어지기 *전*에 확인해야
            같은 사람이 방법을 바꿔 들어올 때 계정이 둘로 갈라지지 않는다.
            서버도 이 값이 있을 때만 CI 행을 만든다.
          */}
          {/* 버튼이 "휴대폰 본인인증" 이라고 말한다 — 그 위에 같은 말을 라벨로 또 쓰지 않는다 */}
          <span style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
            {verified && !existing ? (
              <span style={{
                display: 'flex', alignItems: 'center', gap: 7, padding: '11px 2px',
                borderBottom: '1px solid var(--line-strong)'
              }}>
                <span aria-hidden="true" style={{
                  width: 16, height: 16, flex: '0 0 auto', borderRadius: 8, background: 'var(--money-in)',
                  color: 'var(--white)', display: 'flex', alignItems: 'center', justifyContent: 'center',
                  font: 'var(--fw-bold) 9px/1 var(--font-ui)'
                }}>✓</span>
                <span role="status" style={{ font: 'var(--fw-regular) var(--fs-sm)/1.4 var(--font-ui)', color: 'var(--text-title)' }}>
                  본인인증을 마쳤어요
                </span>
              </span>
            ) : (
              <button type="button" disabled={verify.isPending} style={authQuiet(verify.isPending)}
                onClick={() => { verify.reset(); setVerified(null); verify.mutate(undefined, { onSuccess: setVerified }); }}>
                {verify.isPending ? '인증하는 중…' : '휴대폰 본인인증'}
              </button>
            )}
          </span>
          <FieldError text={verifyFailure} />

          {/* 이미 그 사람 계정이 있다 — 새로 만들지 않고 로그인·재설정으로 보낸다 (FR-AUTH-009) */}
          {existing ? (() => {
            // 계약상 providers 는 배열이지만 스키마 생성기가 단일 값으로 뽑을 때가 있다 — 방어적으로 배열화.
            const providers = ([] as string[]).concat(existing.providers ?? []);
            const hasLocal = !!existing.maskedEmail || providers.includes('LOCAL');
            const socialLabel = providers.filter(p => p !== 'LOCAL').map(p => PROVIDER_LABELS[p] || p).join(', ');
            return (
              <span style={{ display: 'flex', flexDirection: 'column', gap: 8, padding: '10px 0 2px' }}>
                <span role="alert" style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-body)' }}>
                  {hasLocal
                    ? <>이미 <b style={{ color: 'var(--text-title)' }}>{existing.maskedEmail}</b> 계정으로 가입하셨어요. 새로 만들지 않고 그 계정으로 들어가시면 돼요.</>
                    : <>이미 {socialLabel ? <b style={{ color: 'var(--text-title)' }}>{socialLabel}</b> : '다른 방법'}으로 가입한 계정이 있어요. 비밀번호가 없는 로그인 방식이라, 새로 만들지 않고 그 방법으로 로그인해주세요.</>}
                </span>
                <span style={{ display: 'flex', gap: 8 }}>
                  <Button type="button" variant="secondary" size="md" full onClick={() => onLogin && onLogin()}>로그인하기</Button>
                  {hasLocal ? (
                    <Button type="button" variant="primary" size="md" full onClick={() => onReset && onReset()}>비밀번호 재설정</Button>
                  ) : null}
                </span>
              </span>
            );
          })() : null}

          {/* AUTH-16 이 후보를 못 잡았는데 AUTH-02 가 409 CI_ALREADY_REGISTERED 면(사이에 가입됨) 안내를 숨기지 않는다 */}
          <FieldError text={alreadyRegistered
            ? (existing ? null : '이 휴대폰으로 이미 가입된 계정이 있어요. 로그인하거나 비밀번호를 재설정해 주세요.')
            : (failure?.message || failure?.fields.termsAgreed || failure?.fields.nickname)} />
          <button type="submit" disabled={!agree || !verified || !!existing || signup.isPending}
            style={authPrimary(!agree || !verified || !!existing || signup.isPending)}>
            {signup.isPending ? '가입하는 중…' : '가입하고 시작하기'}
          </button>
          {/* 간편 가입은 아래에, 주 동작보다 조용하게 */}
          <span style={{ display: 'flex', alignItems: 'center', gap: 10, padding: '6px 0 2px' }}>
            <span style={{ flex: 1, height: 1, background: 'var(--line)' }} />
            <span style={{ font: '400 12px/1 var(--font-ui)', color: 'var(--text-muted)' }}>간편 가입</span>
            <span style={{ flex: 1, height: 1, background: 'var(--line)' }} />
          </span>
          <prototypeWindow.SocialAuth notice={socialNotice} />
          <span style={{ textAlign: 'center', paddingTop: 8, font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
            이미 계정이 있으신가요? <a href="#login" onClick={e => { e.preventDefault(); onLogin && onLogin(); }}>로그인</a>
          </span>
        </form>
      </prototypeWindow.Page>
    );
  };

  /*
   * 업종 고르기 (BIZ-01). 계약의 ENUM 5종이 전부다 — 자유 입력을 받지 않는다.
   *
   * 브라우저 기본 `<select>` 의 펼친 목록은 OS 가 그린다. 파란 하이라이트와 각진 테두리가
   * 이 서비스의 어떤 면과도 맞지 않고 CSS 로 고칠 수도 없다. 그래서 목록만 직접 그린다.
   * 접근성은 listbox/option 역할과 Esc·바깥 클릭 닫기로 맞춘다.
   */
  function IndustryPicker({ value, disabled, onChange }) {
    const [open, setOpen] = React.useState(false);
    const box = React.useRef(null);
    const chosen = INDUSTRY_LABELS.find(o => o.value === value);

    React.useEffect(() => {
      if (!open) return undefined;
      const away = e => { if (!box.current?.contains(e.target)) setOpen(false); };
      const esc = e => { if (e.key === 'Escape') setOpen(false); };
      document.addEventListener('mousedown', away);
      document.addEventListener('keydown', esc);
      return () => { document.removeEventListener('mousedown', away); document.removeEventListener('keydown', esc); };
    }, [open]);

    React.useEffect(() => { if (disabled) setOpen(false); }, [disabled]);

    return (
      <span ref={box} style={{ display: 'flex', flexDirection: 'column', gap: 6, position: 'relative' }}>
        <label id="biz-industry-label" htmlFor="biz-industry"
          style={{ font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-body)' }}>업종</label>
        <button type="button" id="biz-industry" disabled={disabled}
          role="combobox" aria-haspopup="listbox" aria-expanded={open} aria-labelledby="biz-industry-label biz-industry"
          onClick={() => setOpen(v => !v)}
          style={{
            all: 'unset', boxSizing: 'border-box', width: '100%',
            display: 'flex', alignItems: 'center', gap: 7, padding: '9px 2px',
            borderBottom: '1px solid ' + (open ? 'var(--brand)' : 'var(--line-strong)'),
            cursor: disabled ? 'not-allowed' : 'pointer', opacity: disabled ? .5 : 1,
            transition: 'border-color var(--dur) var(--ease)'
          }}>
          <span style={{ flex: 1, minWidth: 0, font: 'var(--fw-regular) var(--fs-body)/1.4 var(--font-ui)', color: 'var(--text-title)' }}>
            {chosen?.label}
          </span>
          <span aria-hidden="true" style={{
            font: 'var(--fw-bold) 10px/1 var(--font-ui)', color: open ? 'var(--brand)' : 'var(--ink-300)',
            display: 'inline-block', transform: open ? 'rotate(180deg)' : 'none',
            transition: 'transform .2s var(--ease, ease)'
          }}>▾</span>
        </button>
        {/*
          목록을 띄우지 않고 흐름 안에 둔다. 모달은 overflow:auto 라, 띄우면 목록이 잘리고
          모달에 스크롤바가 생긴다. 5종뿐이라 아래가 밀려도 금방 끝난다.
        */}
        {open ? (
          <div role="listbox" aria-labelledby="biz-industry-label" style={{
            marginTop: 6, padding: 5, background: 'var(--surface-sunken)', borderRadius: 12,
            display: 'flex', flexDirection: 'column', gap: 2,
            animation: 'lf-rise var(--dur) var(--ease)'
          }}>
            {INDUSTRY_LABELS.map(o => {
              const picked = o.value === value;
              return (
                <button type="button" key={o.value} role="option" aria-selected={picked}
                  onClick={() => { onChange(o.value); setOpen(false); }}
                  style={{
                    all: 'unset', boxSizing: 'border-box', cursor: 'pointer',
                    display: 'flex', alignItems: 'center', gap: 8, padding: '9px 12px', borderRadius: 8,
                    font: (picked ? '700' : '400') + ' 15px/1.3 var(--font-ui)',
                    color: picked ? 'var(--brand)' : 'var(--text-title)',
                    background: picked ? 'var(--white)' : 'transparent'
                  }}>
                  <span style={{ flex: 1 }}>{o.label}</span>
                  {picked ? <span aria-hidden="true" style={{ font: '700 12px/1 var(--font-ui)' }}>✓</span> : null}
                </button>
              );
            })}
          </div>
        ) : null}
      </span>
    );
  }

  /*
   * FE-001-3 — 사업장 등록·선택 (BIZ-01·04).
   *
   * 원본 v7 에는 없던 화면이다. 로그인 뒤 곧바로 '연결 안내'로 갔는데, 연결할 가게가 없으면
   * 그 뒤가 성립하지 않는다. 새 마크업을 만들지 않고 SignupScreen 의 폼(너비 420 · Input ·
   * FieldError · Button lg full)과 ResetPassword 의 stage 구조를 그대로 가져다 쓴다.
   */
  prototypeWindow.BusinessOnboard = function BusinessOnboard({ onNext, embedded = false }) {
    const list = useBusinesses();
    const onboarding = useBusinessOnboarding();
    const { register, pick, attempt, existingBusiness } = onboarding;
    const items = list.data?.content ?? [];
    /*
      한 장의 카드다 — 등록한 가게 목록이 본문이고, 그 아래 '＋ 새 가게 등록하기' 줄을 누르면
      입력란이 모달로 뜬다. 카드 안에서 펼치면 목록이 아래로 밀려 화면이 길어진다.
      등록은 목록에 줄을 더할 뿐 화면을 넘기지 않는다.
      다음 단계로 가는 문은 맨 아래 '이 가게로 계속하기' 하나뿐이다.

      단 '이어하기'(사업장은 만들었고 매장 생성만 남은 상태)에서는 고르기를 잠근다. 그 상태에서
      다른 가게를 고르면 진행 중이던 등록이 사라진다.
    */
    const resuming = !!attempt || !!existingBusiness;
    const [selectedId, setSelectedId] = React.useState(null);
    /* 고를 것이 없거나 등록을 이어받았으면 닫아 둘 이유가 없다 */
    const [formOpen, setFormOpen] = React.useState(false);
    const [dismissed, setDismissed] = React.useState(false);
    const open = formOpen || (!dismissed && (resuming || (list.isSuccess && !items.length)));
    const closeForm = () => { setFormOpen(false); setDismissed(true); };

    const [name, setName] = React.useState(attempt?.storeInput.name ?? '');
    const [industry, setIndustry] = React.useState(attempt?.input.industry ?? 'CAFE');
    const [reserve, setReserve] = React.useState(attempt ? formatReserveAmount(String(attempt.input.minimumReserveAmount)) : '');
    const [reserveError, setReserveError] = React.useState('');
    const failure = register.error ? storeOnboardingFailure(register.error) : null;
    const selectionFailure = pick.error ? storeOnboardingFailure(pick.error) : null;
    const pending = register.isPending || pick.isPending;
    const locked = pending || !!attempt && !attempt.storeRejected;
    const inherited = !!existingBusiness || !!attempt?.businessId;

    React.useEffect(() => {
      const restored = onboarding.restoredAttempt;
      setName(restored?.storeInput.name ?? '');
      setIndustry(restored?.input.industry ?? 'CAFE');
      setReserve(restored ? formatReserveAmount(String(restored.input.minimumReserveAmount)) : '');
      setReserveError('');
    }, [onboarding.restoredAttempt, onboarding.userId]);

    /* 고른 가게로 다음 단계까지 간다. 매장이 아직 없으면 그 값을 왼쪽 폼에 채워 이어 등록한다. */
    const continueWith = businessId => {
      if (pending || !businessId) return;
      pick.mutate(businessId, { onSuccess: result => {
        if (result.ready) { onNext && onNext(); return; }
        const business = result.business;
        setName(business.name);
        setIndustry(business.industry);
        setReserve(formatReserveAmount(String(business.minimumReserveAmount)));
      } });
    };

    const H = ({ title, body }) => (
      <span style={{ display: 'flex', flexDirection: 'column', gap: 7, textAlign: 'center' }}>
        <span style={{ font: '700 24px/1.4 var(--font-ui)', color: 'var(--text-title)', letterSpacing: '-.01em' }}>{title}</span>
        {body ? <span style={{ font: '400 14px/1.7 var(--font-ui)', color: 'var(--text-muted)', textWrap: 'pretty' }}>{body}</span> : null}
      </span>
    );

    /*
      이 화면만 카드형이다 — 목록과 그 아래 펼쳐지는 입력란을 한 면에 담아야 읽힌다.
      전역 토큰(각진 모서리·그림자 없음)은 건드리지 않는다. 다른 화면이 같이 변한다.
    */
    const card = {
      boxSizing: 'border-box', width: 460, display: 'flex', flexDirection: 'column',
      padding: '32px 28px 28px', background: 'var(--white)',
      border: '1px solid var(--line)', borderRadius: 18
    };
    /* 카드 제목. 아래 여백을 넉넉히 둬 본문과 뚜렷이 떨어뜨린다 */
    const ColumnLabel = ({ children, note }) => (
      <span style={{ display: 'flex', flexDirection: 'column', gap: 6, paddingBottom: 24 }}>
        <span style={{ font: '700 21px/1.4 var(--font-ui)', color: 'var(--text-title)', letterSpacing: '-.01em' }}>{children}</span>
        {note ? <span style={{ font: '400 13px/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>{note}</span> : null}
      </span>
    );

    /*
      이 화면의 버튼 위계 — 다음 단계로 가는 문은 '이 가게로 계속하기' 하나뿐이다.
      '등록하기'는 목록에 줄을 더하는 일이라 같은 무게로 그리지 않는다.
    */
    const primaryAction = disabled => ({
      all: 'unset', boxSizing: 'border-box', width: '100%', height: 54,
      display: 'flex', alignItems: 'center', justifyContent: 'center', gap: 6,
      borderRadius: 12, cursor: disabled ? 'not-allowed' : 'pointer',
      font: '700 16px/1 var(--font-ui)',
      background: disabled ? 'var(--ink-200)' : 'var(--brand)',
      color: disabled ? 'var(--ink-300)' : 'var(--white)',
      transition: 'background var(--dur) var(--ease)'
    });

    const businessList = (
      <>
        {list.isPending || pick.isPending ? (
          <span style={{ paddingBottom: 12, textAlign: 'center', font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
            {list.isPending ? '가게 목록을 불러오는 중이에요.' : '등록된 매장을 확인하는 중이에요.'}
          </span>
        ) : null}
        <div role="radiogroup" aria-label="등록한 가게" style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
          {items.map(b => {
            const chosen = selectedId === b.businessId;
            return (
              <button type="button" key={b.businessId} disabled={pending || resuming}
                role="radio" aria-checked={chosen}
                onClick={() => setSelectedId(b.businessId)}
                style={{
                  all: 'unset', cursor: pending || resuming ? 'not-allowed' : 'pointer',
                  boxSizing: 'border-box', width: '100%', opacity: resuming ? .5 : 1,
                  display: 'flex', alignItems: 'center', gap: 12, padding: '17px 18px',
                  borderRadius: 12,
                  background: chosen ? 'var(--brand-bg)' : 'var(--surface-sunken)',
                  boxShadow: chosen ? 'inset 0 0 0 1.5px var(--brand)' : 'none',
                  transition: 'background var(--dur) var(--ease)'
                }}>
                <span style={{ display: 'flex', flexDirection: 'column', gap: 3, flex: 1, minWidth: 0 }}>
                  <span style={{ font: '700 16px/1.35 var(--font-ui)', color: 'var(--text-title)' }}>{b.name}</span>
                  <span style={{ font: '400 13px/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>{roleLabel(b.role)}</span>
                </span>
                <span aria-hidden="true" style={{
                  width: 20, height: 20, flex: '0 0 auto', borderRadius: '50%',
                  display: 'flex', alignItems: 'center', justifyContent: 'center',
                  font: '700 11px/1 var(--font-ui)',
                  background: chosen ? 'var(--brand)' : 'transparent',
                  boxShadow: chosen ? 'none' : 'inset 0 0 0 1.5px var(--line-strong)',
                  color: 'var(--white)'
                }}>{chosen ? '✓' : ''}</span>
              </button>
            );
          })}
        </div>
        {list.isSuccess && !items.length ? (
          <span style={{
            padding: '34px 16px', textAlign: 'center', borderRadius: 12,
            background: 'var(--surface-sunken)',
            font: '400 14px/1.7 var(--font-ui)', color: 'var(--text-muted)'
          }}>
            아직 등록한 가게가 없어요.<br />왼쪽에서 등록하면 여기에 보여요.
          </span>
        ) : null}
        {list.isError ? (
          <>
            <FieldError text="가게 목록을 불러오지 못했어요. 잠시 후 다시 시도해 주세요." />
            <Button onClick={() => list.refetch()} disabled={list.isFetching}>다시 불러오기</Button>
          </>
        ) : null}
        <FieldError text={selectionFailure?.message} />
      </>
    );

    const submit = e => {
      e.preventDefault();
      if (pending) return;
      const minimumReserveAmount = parseReserveAmount(reserve);
      if (minimumReserveAmount === null) {
        setReserveError('숫자로 적어주세요. 예: 3,000,000');
        return;
      }
      setReserveError('');
      const body = { name, industry, minimumReserveAmount };
      /*
        등록은 여기서 끝난다 — 화면을 넘기지 않고 오른쪽 목록에 더한다. 방금 만든 가게를 다시
        찾아 누르게 하지 않으려고 골라 둔 상태로 두고, 폼은 비워 같은 값으로 또 누르는 것을 막는다.
      */
      register.mutate(body, { onSuccess: store => {
        setSelectedId(store?.businessId ?? null);
        setName('');
        setIndustry('CAFE');
        setReserve('');
        closeForm();
      } });
    };

    /* 연결 안내(ConnectIntro) 오른쪽에 끼울 때는 Page 를 겹쳐 그리지 않는다 */
    const body = (
      <>
        <div style={card}>
          <ColumnLabel note="고른 가게로 다음 단계를 진행해요.">등록한 가게</ColumnLabel>
          {businessList}
          {/* 목록 아래 한 줄. 누르면 입력란이 모달로 뜬다 */}
          <button type="button" aria-expanded={open} aria-haspopup="dialog"
            onClick={() => { setDismissed(false); setFormOpen(true); }}
            style={{
              all: 'unset', boxSizing: 'border-box', width: '100%', marginTop: 8,
              display: 'flex', alignItems: 'center', justifyContent: 'center', gap: 7,
              padding: '16px 18px', borderRadius: 12, cursor: 'pointer',
              boxShadow: 'inset 0 0 0 1.5px var(--line-strong)',
              font: '700 15px/1 var(--font-ui)', color: 'var(--text-body)'
            }}>
            <span aria-hidden="true" style={{ font: '400 17px/1 var(--font-ui)' }}>＋</span>
            새 가게 등록하기
          </button>
          <span style={{ height: 22 }} />
          <button type="button" disabled={!selectedId || pending || resuming}
            onClick={() => continueWith(selectedId)}
            style={primaryAction(!selectedId || pending || resuming)}>
            {pick.isPending ? '확인하는 중…' : '이 가게로 계속하기'}
          </button>
        </div>
        {open ? (
          <DS.Modal width={440} title="새 가게 등록하기" onClose={closeForm}>
        <form onSubmit={submit} noValidate style={{ display: 'flex', flexDirection: 'column', gap: 14, padding: '4px 0 6px' }}>
          <Input label="가게 이름" placeholder="로컬카페 역삼점" value={name} disabled={locked} onChange={e => setName(e.target.value)} />
          <FieldError text={failure?.fields.name} />
          <IndustryPicker value={industry} disabled={locked || inherited} onChange={setIndustry} />
          <FieldError text={failure?.fields.industry} />
          <Input label="최소 유지 희망 잔액" inputMode="numeric" placeholder="3,000,000"
            trailing={<span style={{ font: 'var(--fw-regular) var(--fs-sm)/1 var(--font-ui)', color: 'var(--text-muted)' }}>원</span>}
            hint={inherited ? '업종과 최소 유지 희망 잔액은 사업장 설정을 따라요.' : '통장에 최소한 남아 있었으면 하는 금액이에요.'}
            value={reserve} disabled={locked || inherited}
            onChange={e => setReserve(e.target.value)}
            onBlur={e => setReserve(formatReserveAmount(e.target.value))} />
          <FieldError text={reserveError || failure?.fields.minimumReserveAmount} />
          <FieldError text={failure?.message} />
          <button type="submit" disabled={pending} style={primaryAction(pending)}>
            {register.isPending ? '등록하는 중…' : '등록하기'}
          </button>
        </form>
          </DS.Modal>
        ) : null}
      </>
    );

    if (embedded) return body;
    return (
      <prototypeWindow.Page align="center" justify="center" gap={26} header={<prototypeWindow.OnboardHeader />}>
        {body}
      </prototypeWindow.Page>
    );
  };

  /*
   * FE-023 — 가입·첫 로그인 직후 본인인증 (AUTH-08·09·10).
   *
   * 자리가 여기인 이유: 같은 사람이 이메일과 카카오로 각각 들어오면 계정이 둘 생기고, 서버는
   * 이메일이 같아도 합치지 않는다 (BR-025·026). 합치는 유일한 통로가 CI 확인이라, 계정이
   * 만들어진 **직후** — 사업장을 만들기 전 — 에 물어야 중복 계정 위에 데이터가 쌓이지 않는다.
   * 마이페이지의 같은 기능은 여기서 건너뛴 사람을 위한 fallback 이다.
   *
   * AUTH-08 이 Bearer 를 요구하므로 세션이 열린 뒤에만 부를 수 있다 — 그래서 가입 *전*이 아니라
   * 가입 *직후* 다. 마크업은 SignupScreen(폼 420 · Button lg full · 동의 체크)을 그대로 쓴다.
   */
  /*
   * @param returning 로그인으로 들어온 기존 계정이다. 이미 인증했으면 묻지 않고 통과시키고,
   *   아니면 "최초 1회" 안내를 띄운다. 가입 직후(false)는 항상 인증한다.
   */
  prototypeWindow.VerifyScreen = function VerifyScreen({ onNext, onLogin, onReset, returning = false }) {
    /* AUTH-11 — 이 계정의 인증 여부와 로그인 수단. 이미 인증한 계정은 통과, 수단은 충돌 판정에 쓴다 */
    const identities = useIdentities();
    const verify = useIdentityVerification();
    const link = useLinkIdentity();
    const [verified, setVerified] = React.useState(null);
    /* 동의는 사용자가 눌러야 한다 — 병합은 되돌릴 수 없다 (FR-AUTH-009) */
    const [consent, setConsent] = React.useState(false);
    const verifyFailure = verificationFailureMessage(verify.error);
    const linkFailure = link.error ? authFailure(link.error).message : null;
    const skip = () => onNext && onNext();
    const c = verified && verified.linkable ? verified.linkCandidate : null;

    const alreadyVerified = !!identities.data?.identityVerified;
    React.useEffect(() => {
      if (alreadyVerified) skip(); // 최초 1회만 묻는다
    }, [alreadyVerified]);

    /*
     * 후보 계정에 내 로그인 방식이 이미 있으면 합칠 수 없다 — 한 사람에게 같은 방식이 둘 붙지 못한다.
     * 서버도 409 ALREADY_LINKED 로 거절한다. 그때는 합치기 버튼 대신 "그 계정으로 로그인"을 안내한다.
     */
    const mine = (identities.data?.identities || []).map(i => i.provider);
    const clash = c ? (c.providers || []).find(p => mine.includes(p)) : null;
    const serverClash = link.error && link.error.body && link.error.body.code === 'ALREADY_LINKED';
    const clashProvider = clash || (serverClash ? mine[0] : null);

    const H = ({ title, body }) => (
      <span style={{ display: 'flex', flexDirection: 'column', gap: 7, textAlign: 'center', width: 480 }}>
        <span style={{ font: '700 24px/1.4 var(--font-ui)', color: 'var(--text-title)', letterSpacing: '-.01em' }}>{title}</span>
        <span style={{ font: '400 14px/1.7 var(--font-ui)', color: 'var(--text-muted)', textWrap: 'pretty' }}>{body}</span>
      </span>
    );
    const Later = ({ label, onClick = skip }) => (
      <button type="button" onClick={onClick} style={{
        all: 'unset', cursor: 'pointer', alignSelf: 'center',
        font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)'
      }}>{label}</button>
    );

    /* 모달 공통 — simulation 의 확인 다이얼로그와 같은 오버레이·카드 (scrim · 460 · radius 20 · lfRise) */
    const OVERLAY = {
      position: 'fixed', inset: 0, zIndex: 200, background: 'var(--scrim)',
      display: 'flex', alignItems: 'center', justifyContent: 'center', padding: 24
    };
    const CARD = {
      width: 460, boxSizing: 'border-box', display: 'flex', flexDirection: 'column', gap: 20,
      padding: '28px 28px 24px', background: 'var(--white)', borderRadius: 20,
      boxShadow: '0 24px 60px rgba(23,21,20,.22)',
      animation: 'lfRise .24s cubic-bezier(.22,.8,.2,1) both', textAlign: 'left'
    };
    const Title = ({ children }) => (
      <PrototypeDialogTitle style={{ margin: 0, font: '700 21px/1.4 var(--font-ui)', color: 'var(--text-title)' }}>{children}</PrototypeDialogTitle>
    );
    const Body = ({ children }) => (
      <span style={{ font: 'var(--fw-regular) var(--fs-sm)/1.65 var(--font-ui)', color: 'var(--text-muted)', textWrap: 'pretty' }}>{children}</span>
    );

    /*
     * 인증 중 장면 — simulation 의 3D 장면 문법(perspective · lfDisc · lfOrbit · lfFloatCard)을 그대로 쓴다.
     * 접힌 원판 위에서 고리가 돌고, 신분증·휴대폰·체크 세 장이 떠 있다. 장식이라 aria-hidden 이고,
     * 상태는 role="status" 문장이 전한다.
     */
    const VerifyingScene = () => {
      const TILES = [
        { dx: -46, dy: -8, delay: 0, bg: 'var(--ink-900)', fg: 'var(--white)', label: 'ID' },
        { dx: 34, dy: -26, delay: .45, bg: '#FAE100', fg: 'var(--ink-900)', label: '📱' },
        { dx: 8, dy: 22, delay: .9, bg: 'var(--white)', fg: 'var(--money-in)', label: '✓' }
      ];
      return (
        <span aria-hidden="true" style={{ position: 'relative', width: 240, height: 170, alignSelf: 'center', perspective: '620px', display: 'block' }}>
          <span style={{
            position: 'absolute', left: '50%', top: '58%', width: 200, height: 200, marginLeft: -100, marginTop: -100,
            borderRadius: 999, border: '2px dashed rgba(23,21,20,.16)', transformStyle: 'preserve-3d',
            animation: 'lfDisc 2.6s linear infinite'
          }} />
          <span style={{
            position: 'absolute', left: '50%', top: '58%', width: 140, height: 140, marginLeft: -70, marginTop: -70,
            borderRadius: 999, border: '2px solid rgba(23,21,20,.1)', borderTopColor: '#FAE100', borderRightColor: '#FAE100',
            transformStyle: 'preserve-3d', animation: 'lfOrbit 1.5s linear infinite'
          }} />
          <span style={{
            position: 'absolute', left: '50%', top: '58%', width: 84, height: 84, marginLeft: -42, marginTop: -42,
            borderRadius: 999, border: '2px solid rgba(23,21,20,.08)', borderBottomColor: 'var(--ink-900)',
            transformStyle: 'preserve-3d', animation: 'lfOrbit 2.2s linear infinite reverse'
          }} />
          {TILES.map(t => (
            <span key={t.label} style={{
              position: 'absolute', left: '50%', top: '40%', width: 84, height: 54, marginLeft: -42, marginTop: -27,
              transform: 'translate(' + t.dx + 'px,' + t.dy + 'px)', transformStyle: 'preserve-3d'
            }}>
              <span style={{
                position: 'absolute', inset: 0, borderRadius: 10, background: t.bg, color: t.fg,
                border: '1px solid rgba(23,21,20,.12)', boxShadow: '0 14px 28px rgba(23,21,20,.18)',
                display: 'flex', alignItems: 'center', justifyContent: 'center',
                font: 'var(--fw-bold) 18px/1 var(--font-ui)',
                animation: 'lfFloatCard 2.8s ease-in-out ' + t.delay + 's infinite'
              }}>{t.label}</span>
            </span>
          ))}
        </span>
      );
    };

    return (
      <prototypeWindow.Page align="center" justify="center" gap={26} header={<prototypeWindow.OnboardHeader />}>
        <H title={returning ? '본인인증이 필요해요' : '본인인증을 해주세요'}
          body={returning
            ? '이 계정은 아직 본인인증을 하지 않았어요. 최초 1회만 하면 돼요 — 다른 방법으로 만든 계정이 있으면 하나로 합쳐 드려요.'
            : '다른 방법으로 만든 계정이 있는지 확인해요. 같은 분이면 하나로 합쳐 드려요.'} />
        <div style={{ width: 420, display: 'flex', flexDirection: 'column', gap: 14 }}>
          <FieldError text={verifyFailure} />
          {/* 건너뛰기가 없다 — 본인인증은 최초 1회 필수다. 이미 한 계정은 위 effect 가 바로 통과시킨다 */}
          <Button variant="primary" size="lg" trailing="›" full disabled={verify.isPending || identities.isPending}
            onClick={() => { verify.reset(); verify.mutate(undefined, { onSuccess: setVerified }); }}>
            {verify.isPending ? '인증하는 중…' : '휴대폰 본인인증하기'}
          </Button>
        </div>

        {/* 인증 창이 열려 있는 동안. 닫을 수 없다 — PortOne 창을 끝내거나 취소해야 돌아온다 */}
        {verify.isPending ? (
          <PrototypeDialog label="본인인증을 진행하고 있어요" onClose={() => {}} style={OVERLAY}>
            <span style={{ ...CARD, alignItems: 'center', textAlign: 'center', gap: 16 }}>
              <VerifyingScene />
              <Title>본인인증을 진행하고 있어요</Title>
              <Body><span role="status">열린 인증 창에서 휴대폰 인증을 마쳐 주세요. 끝나면 이 화면이 바로 이어져요.</span></Body>
            </span>
          </PrototypeDialog>
        ) : null}

        {/* 인증은 됐고 합칠 계정이 없다 — 실패가 아니다 */}
        {verified && !verified.linkable ? (
          <PrototypeDialog label="본인인증을 마쳤어요" onClose={skip} style={OVERLAY}>
            <span style={CARD}>
              <span style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                <Title>본인인증을 마쳤어요</Title>
                <Body>합칠 다른 계정은 없었어요. 이제 가게를 등록해 볼까요?</Body>
              </span>
              <Button variant="primary" size="lg" trailing="›" full onClick={skip}>계속하기</Button>
            </span>
          </PrototypeDialog>
        ) : null}

        {/*
          같은 분의 계정이지만 내 로그인 방식이 그쪽에 이미 있다 — 합칠 수 없다.
          죽은 버튼을 두지 않고 "그 계정으로 로그인"을 안내한다. 지금 계정은 그대로 남는다.
        */}
        {c && clashProvider ? (
          <PrototypeDialog label="이미 같은 방식으로 만든 계정이 있어요" onClose={skip} style={OVERLAY}>
            <span style={CARD}>
              <span style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                <Title>이미 같은 방식으로 만든 계정이 있어요</Title>
                <Body>
                  <b style={{ color: 'var(--text-title)', fontWeight: 'var(--fw-bold)' }}>{c.maskedEmail || '이메일 미등록'}</b>
                  {' 계정에 ' + (PROVIDER_LABELS[clashProvider] || clashProvider) + ' 로그인이 이미 연결돼 있어요. 한 계정에 같은 방식은 하나만 둘 수 있어서 지금 계정과 합칠 수 없어요. 그 계정으로 로그인해 주세요.'}
                </Body>
              </span>
              <span style={{ display: 'flex', gap: 8 }}>
                <Button variant="secondary" size="lg" full onClick={skip}>이 계정을 따로 쓸게요</Button>
                <Button variant="primary" size="lg" full onClick={() => onLogin && onLogin()}>기존 계정으로 로그인하기</Button>
              </span>
              {/* 이메일 계정이 있는데 여기 왔다면 대개 비밀번호를 잊은 경우다 — 재설정(AUTH-13) 으로 바로 보낸다 */}
              <Later label="그 계정의 비밀번호를 잊으셨나요? 재설정하기" onClick={() => onReset && onReset()} />
            </span>
          </PrototypeDialog>
        ) : null}

        {/* CI 가 같은 계정을 찾았다 — 동의를 받은 뒤에만 합친다 (FR-AUTH-009) */}
        {c && !clashProvider ? (
          <PrototypeDialog label="같은 분이 만든 계정을 찾았어요" onClose={skip} style={OVERLAY}>
            <span style={CARD}>
              <span style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                <Title>같은 분이 만든 계정을 찾았어요</Title>
                <Body>
                  <b style={{ color: 'var(--text-title)', fontWeight: 'var(--fw-bold)' }}>{c.maskedEmail || '이메일 미등록'}</b>
                  {' · ' + (c.providers || []).map(p => PROVIDER_LABELS[p] || p).join('·') + ' 로 만든 계정이에요. 합치면 어느 방법으로 들어와도 같은 가게가 보여요. 되돌릴 수 없어요.'}
                </Body>
              </span>
              <button type="button" onClick={() => setConsent(v => !v)} style={{
                all: 'unset', cursor: 'pointer', display: 'flex', alignItems: 'center', gap: 8, padding: '4px 0'
              }}>
                <span style={{
                  width: 16, height: 16, flex: '0 0 auto', borderRadius: 2, display: 'flex', alignItems: 'center', justifyContent: 'center',
                  background: consent ? 'var(--ink-900)' : 'var(--white)', border: '1px solid ' + (consent ? 'var(--ink-900)' : 'var(--line-strong)'),
                  color: 'var(--white)', font: 'var(--fw-bold) 9px/1 var(--font-ui)'
                }}>{consent ? '✓' : ''}</span>
                <span style={{ font: 'var(--fw-regular) var(--fs-sm)/1.5 var(--font-ui)', color: 'var(--text-body)' }}>
                  두 계정을 하나로 합치는 데 동의해요. <span style={{ color: 'var(--text-muted)' }}>(필수)</span>
                </span>
              </button>
              <FieldError text={linkFailure} />
              <span style={{ display: 'flex', gap: 8 }}>
                <Button variant="secondary" size="lg" full onClick={skip}>합치지 않고 따로 쓸게요</Button>
                <Button variant="primary" size="lg" full disabled={!consent || link.isPending}
                  onClick={() => link.mutate(
                    { identityVerificationId: verified.identityVerificationId, targetUserId: c.userId },
                    { onSuccess: skip })}>
                  {link.isPending ? '합치는 중…' : '계정 합치고 계속하기'}
                </Button>
              </span>
            </span>
          </PrototypeDialog>
        ) : null}
      </prototypeWindow.Page>
    );
  };

  /* SCR-02b 연결 안내 — 카드가 돌아가며 절차를 설명 */
  /* 연결 안내 그림 — 사장님 캐릭터 사진 + 선으로 그린 소품 */
  const INK = '#171514', SNOW = '#FAF8F5', RED = '#E8442C';
  const Mascot = ({ w = 178, flip = false }) => (
    <img src={LFASSET('mascot.png')} alt="" width={w}
      style={{ display: 'block', transform: flip ? 'scaleX(-1)' : 'none' }} />
  );
  const Prop = ({ children }) => (
    <svg viewBox="0 0 120 150" style={{ width: 108, height: 135, display: 'block', flex: '0 0 auto' }}>
      <g fill="none" stroke={INK} strokeWidth="5" strokeLinecap="round" strokeLinejoin="round">{children}</g>
    </svg>
  );
  const Scene = ({ prop, flip }) => (
    <span style={{
      width: '100%', height: '100%', display: 'flex', alignItems: 'center',
      justifyContent: 'center', gap: 4
    }}>
      <Mascot flip={flip} />
      {prop}
    </span>
  );

  const GUIDE_ART = {
    pos: <img src={LFASSET('guide-pos.png')} alt="" style={{ width: '100%', height: '100%', objectFit: 'cover', display: 'block' }} />,
    bank: <img src={LFASSET('guide-bank.png')} alt="" style={{ width: '100%', height: '100%', objectFit: 'cover', display: 'block' }} />,
    chart: <img src={LFASSET('guide-chart.png')} alt="" style={{ width: '100%', height: '100%', objectFit: 'cover', display: 'block' }} />
  };

  const GUIDE_CARDS = [
    {
      art: 'pos',
      title: '매장 POS에 코드 한 번',
      body: '앞서가게가 드린 코드를 POS에 입력하면, 그 뒤로는 매출이 알아서 들어와요.'
    },
    {
      art: 'bank',
      title: '가게 돈이 오가는 계좌와 카드 연결',
      body: '인증 한 번으로 계좌 거래내역과 카드 사용내역까지 읽어옵니다. 돈을 옮기는 권한은 받지 않아요.'
    },
    {
      art: 'chart',
      title: '다음 열두 달이 보여요',
      body: '매달 반복되는 돈 흐름을 찾아, 언제 얼마가 비는지 미리 계산해드려요.'
    }
  ];

  /*
   * 연결 안내 + 가게 정하기. 왼쪽 배너가 무엇을 해주는 서비스인지 계속 돌려 보여주고,
   * 오른쪽에서 바로 가게를 고르거나 등록한다. 설명만 있는 단계를 따로 두지 않는다 —
   * 읽을 것과 할 것이 한 화면에 있어야 멈추지 않는다.
   */
  prototypeWindow.ConnectIntro = function ConnectIntro({ onNext }) {
    const [i, setI] = React.useState(0);
    const CARD = 300, GAP = 20, VIEW = 340;
    /*
      첫 진입 연출. 검은 화면은 **처음부터 떠 있다** — 들어온 뒤에 띄우면 화면이 한 번
      번쩍인다. 설명 세 장을 0.8초 간격으로 넘긴 뒤 왼쪽 자리로 줄어들며 걷힌다.
      전부 합쳐 2.95초, 누르면 그 자리에서 끝난다.
    */
    const reduceMotion = typeof window !== 'undefined' && window.matchMedia
      && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    const HERO_STEP_MS = 800, HERO_EXIT_MS = 550;
    const [hero, setHero] = React.useState(!reduceMotion);
    const [heroStep, setHeroStep] = React.useState(0);
    const [heroExit, setHeroExit] = React.useState(false);
    React.useEffect(() => {
      if (!hero || heroExit) return undefined;
      if (heroStep < GUIDE_CARDS.length - 1) {
        const t = setTimeout(() => setHeroStep(v => v + 1), HERO_STEP_MS);
        return () => clearTimeout(t);
      }
      const t = setTimeout(() => setHeroExit(true), HERO_STEP_MS);
      return () => clearTimeout(t);
    }, [hero, heroStep, heroExit]);
    React.useEffect(() => {
      if (!heroExit) return undefined;
      const t = setTimeout(() => setHero(false), HERO_EXIT_MS);
      return () => clearTimeout(t);
    }, [heroExit]);
    React.useEffect(() => {
      const t = setInterval(() => setI(v => (v + 1) % GUIDE_CARDS.length), 4200);
      return () => clearInterval(t);
    }, []);
    const shift = (VIEW - CARD) / 2 - i * (CARD + GAP);

    return (
      <prototypeWindow.Page align="center" justify="center" gap={0} header={<prototypeWindow.OnboardHeader />}>
        <div style={{ display: 'flex', gap: 44, alignItems: 'center', justifyContent: 'center' }}>
        <div style={{
          width: VIEW, display: 'flex', flexDirection: 'column', gap: 16, alignItems: 'center',
          transition: 'width .6s cubic-bezier(.22,.8,.2,1), gap .6s cubic-bezier(.22,.8,.2,1)'
        }}>

          {/* 설명할 카드가 가운데로 들어옵니다 */}
          <div style={{ width: VIEW, overflow: 'hidden', transition: 'width .6s cubic-bezier(.22,.8,.2,1)' }}>
            <div style={{
              display: 'flex', gap: GAP, alignItems: 'center',
              transform: 'translateX(' + shift + 'px)',
              transition: 'transform .58s cubic-bezier(.22,.8,.2,1), gap .6s cubic-bezier(.22,.8,.2,1)'
            }}>
              {GUIDE_CARDS.map((c, k) => {
                const on = k === i;
                return (
                  <button type="button" key={c.art} onClick={() => setI(k)} style={{
                    all: 'unset', cursor: 'pointer', width: CARD, flex: '0 0 auto', transition: 'width .6s cubic-bezier(.22,.8,.2,1), height .6s cubic-bezier(.22,.8,.2,1), opacity .58s, transform .58s, background .4s, border-color .4s',
                    height: 200, boxSizing: 'border-box', position: 'relative',
                    background: on ? 'var(--white)' : 'var(--ivory-100)',
                    border: '1px solid ' + (on ? 'var(--ink-900)' : 'var(--line)'),
                    borderRadius: 'var(--radius-md)', overflow: 'hidden',
                    opacity: on ? 1 : 0.32,
                    transform: on ? 'scale(1)' : 'scale(.9)',
                    transition: 'opacity .58s cubic-bezier(.22,.8,.2,1), transform .58s cubic-bezier(.22,.8,.2,1), background .4s, border-color .4s'
                  }}>
                    <span style={{ position: 'absolute', inset: 0, display: 'flex' }}>
                      {GUIDE_ART[c.art]}
                    </span>
                    <span style={{
                      position: 'absolute', top: 14, left: 16,
                      width: 24, height: 24, borderRadius: 12,
                      background: on ? 'var(--ink-900)' : 'var(--white)',
                      border: '1px solid ' + (on ? 'var(--ink-900)' : 'var(--line-strong)'),
                      color: on ? 'var(--white)' : 'var(--text-muted)',
                      display: 'flex', alignItems: 'center', justifyContent: 'center',
                      font: 'var(--fw-bold) 12px/1 var(--font-num)', transition: 'background .4s, color .4s'
                    }}>{k + 1}</span>
                  </button>
                );
              })}
            </div>
          </div>

          {/* 가운데 카드의 제목과 설명 */}
          <div key={i} style={{
            width: 320, minHeight: 120,
            display: 'flex', flexDirection: 'column', gap: 8, alignItems: 'center', textAlign: 'center',
            animation: 'lfRise .5s cubic-bezier(.22,.8,.2,1) both'
          }}>
            <span style={{
              font: '700 19px/1.4 var(--font-ui)',
              color: 'var(--text-title)', letterSpacing: '-.01em'
            }}>{GUIDE_CARDS[i].title}</span>
            <span style={{
              font: '400 14px/1.7 var(--font-ui)',
              color: 'var(--text-muted)', textWrap: 'pretty'
            }}>{GUIDE_CARDS[i].body}</span>
          </div>

          <div style={{ display: 'flex', alignItems: 'center', gap: 7 }}>
            {GUIDE_CARDS.map((g, k) => (
              <button type="button" key={g.art} onClick={() => setI(k)} aria-label={String(k + 1) + '번째 설명'} style={{
                all: 'unset', cursor: 'pointer', height: 4, width: k === i ? 30 : 10,
                background: k === i ? 'var(--ink-900)' : 'var(--line)',
                transition: 'width .5s cubic-bezier(.22,.8,.2,1), background .3s'
              }} />
            ))}
          </div>

        </div>
        {/* 설명 오른쪽에서 가게를 정한다. 다 정하면 자료 연결로 넘어간다 */}
        <prototypeWindow.BusinessOnboard embedded onNext={onNext} />
        </div>
        {/* 덮는 일은 인라인으로 박는다 — 클래스에 맡기면 스타일시트 적용 순서에 따라 흐름에 끼어든다 */}
        {hero ? (
          <div className="biz-intro-scrim" data-exit={heroExit ? 'true' : 'false'} onClick={() => setHero(false)}
            style={{
              position: 'fixed', inset: 0, zIndex: 200,
              display: 'flex', alignItems: 'center', justifyContent: 'center',
              background: 'rgba(23, 21, 20, .82)'
            }}>
            <div className="biz-intro-hero" data-exit={heroExit ? 'true' : 'false'}
              style={{ width: 560, display: 'flex', flexDirection: 'column', gap: 20, alignItems: 'center', textAlign: 'center' }}>
              <span key={heroStep} className="biz-intro-card"
                style={{ display: 'flex', flexDirection: 'column', gap: 20, alignItems: 'center' }}>
                <span style={{ width: 560, height: 330, overflow: 'hidden', borderRadius: 'var(--radius-md)', display: 'flex' }}>
                  {GUIDE_ART[GUIDE_CARDS[heroStep].art]}
                </span>
                <span style={{ font: '700 29px/1.4 var(--font-ui)', color: 'var(--white)', letterSpacing: '-.01em' }}>
                  {GUIDE_CARDS[heroStep].title}
                </span>
                <span style={{ font: '400 17px/1.7 var(--font-ui)', color: 'var(--ink-200)', textWrap: 'pretty' }}>
                  {GUIDE_CARDS[heroStep].body}
                </span>
              </span>
              <span aria-hidden="true" style={{ display: 'flex', gap: 7, paddingTop: 2 }}>
                {GUIDE_CARDS.map((g, k) => (
                  <span key={g.art} style={{
                    height: 4, width: k === heroStep ? 26 : 10,
                    background: k === heroStep ? 'var(--white)' : 'rgba(255,255,255,.34)',
                    transition: 'width .34s cubic-bezier(.22,.8,.2,1), background .3s'
                  }} />
                ))}
              </span>
            </div>
          </div>
        ) : null}
      </prototypeWindow.Page>
    );
  };

  /* SCR-02 연결 시연. 실제 설치·계좌 소유 확인·보유 카드 계약은
     docs/api-spec/connection-flow-review.md를 따른다. 목록이나 키만으로 소유를 인정하지 않는다. */

  /* DEMAND_DEPOSIT_04 응답 형태 — 은행명 · 계좌번호 · 상품구분코드(1 수시입출금 / 2 정기예금 / 3 정기적금 / 4 대출) · 계좌잔액 · 최종거래일 */
  const FIN_ACCOUNTS = [
    { bank: '국민은행', bankCode: '004', no: '****3456', product: '사업용 입출금통장', kindCode: '1', kind: '수시입출금', balance: '8,320,000', last: '2026.08.28', role: '사업용 입출금', on: true },
    { bank: '신한은행', bankCode: '088', no: '****0021', product: '정산 수령 통장', kindCode: '1', kind: '수시입출금', balance: '1,140,000', last: '2026.08.27', role: '카드·배달 정산 수령', on: true },
    { bank: '국민은행', bankCode: '004', no: '****8871', product: '소상공인 운영자금대출', kindCode: '4', kind: '대출', balance: '-24,000,000', last: '2026.08.25', role: '대출 상환', on: true },
    { bank: '카카오뱅크', bankCode: '090', no: '****7702', product: '개인 자유예금', kindCode: '2', kind: '정기예금', balance: '5,000,000', last: '2026.06.30', role: '개인 자금', on: false }
  ];

  /* CREDIT_CARD_07 응답 형태 — 카드사명 · 카드명 · 카드번호 · 출금계좌번호 · 출금날짜(요일) */
  const FIN_CARDS = [
    { issuer: '신한카드', name: '사업자 체크카드', no: '****3391', acct: '국민은행 ****3456', day: '수요일', on: true },
    { issuer: 'KB국민카드', name: '스타 비즈 신용카드', no: '****7742', acct: '국민은행 ****3456', day: '수요일', on: true },
    { issuer: '삼성카드', name: 'taptap O', no: '****1088', acct: '카카오뱅크 ****7702', day: '금요일', on: false }
  ];

  /*
    동의문 전문. 실제 마이데이터 사업자가 아니라 SSAFY 교육용 금융망에서 가져오므로,
    보내는 곳·항목·목적·기간을 우리가 실제로 하는 것으로만 적는다.
    다른 서비스의 동의문 문구를 옮겨 적지 않는다 — 하지 않는 일을 했다고 적는 것이 된다.
  */
  const CONSENT_SECTIONS = [
    ['정보를 보내는 곳', [
      'SSAFY 금융망 (교육용). 실제 금융기관이 아니며, 교육용으로 만들어진 계좌와 카드의 자료를 줍니다.',
    ]],
    ['정보를 받는 곳', ['앞서가게']],
    ['수집·이용 목적', [
      '가게에 들어오고 나가는 돈을 월별로 정리하고, 앞으로의 현금흐름과 사업 계획을 계산하는 데 씁니다.',
      '광고나 마케팅에는 쓰지 않습니다.',
    ]],
    ['수집하는 항목', [
      '계좌 — 계좌 목록, 예금주명, 잔액, 입출금 내역(일시·금액·적요·거래 상대)',
      '카드 — 보유 카드 목록, 카드 이용내역(일시·금액·가맹점), 결제 예정 금액과 출금일',
      '계좌번호와 카드번호는 가린 형태로만 화면과 기록에 남깁니다.',
    ]],
    ['보유·이용 기간', [
      '연결을 해제하거나 회원을 탈퇴하면 수집한 자료를 지웁니다.',
      '연결이 유지되는 동안에는 과거 분석을 다시 볼 수 있도록 보관합니다.',
    ]],
    ['이용 범위', [
      '조회만 합니다. 앞서가게는 송금·출금·결제 권한을 갖지 않으며, 그런 기능을 제공하지 않습니다.',
      'AI 설명을 만들 때도 계좌번호나 거래 원문을 외부로 보내지 않습니다.',
    ]],
    ['동의하지 않을 권리', [
      '동의하지 않을 수 있습니다. 다만 동의하지 않으면 계좌와 카드를 불러올 수 없어, 현금흐름 분석과 계획 계산을 이용할 수 없습니다.',
      '동의한 뒤에도 마이페이지에서 언제든 연결을 해제할 수 있습니다.',
    ]],
  ];

  const CONNECT_STEPS = [
    {
      key: 'code', group: 'POS', q: '토스 POS를 연결해 주세요',
      help: '매장 POS의 설정 → 기타설정 → 서비스 연동에서 [서비스 코드로 연결]을 누르고 아래 서비스 코드를 입력해 주세요. 입력이 끝나면 [POS 연결]을 눌러 매출을 가져와요.',
      codeBox: true,
      /* 파일 저장은 모달이 맡는다. 이 버튼은 다음 단계로 넘기는 일만 한다. */
      cta: '계좌 연결로 계속하기', done: 'POS 연결 방법 확인'
    },
    {
      key: 'finlink', group: '계좌', q: '계좌와 카드를 한 번에 불러올게요',
      finUser: true,
      help: '따로 고르지 않아도 돼요. 가게 이름으로 된 계좌와 카드를 함께 찾아옵니다.',
      cta: '한 번에 불러오기', done: '불러오기 안내 확인'
    },
    {
      key: 'consent', group: '계좌', q: '자료를 가져오기 전에 동의가 필요해요',
      consent: true,
      help: '아래 항목에 동의해야 계좌와 카드 내역을 불러올 수 있어요.',
      cta: '동의하고 계속하기', done: '개인정보 동의'
    },
    {
      key: 'acctpick', group: '계좌', q: '불러온 계좌 중에서 골라주세요',
      acctPick: true,
      help: '가게 돈이 오가는 계좌만 켜두세요. 대출 계좌를 켜면 상환도 계산에 넣어드려요.',
      cta: '이 계좌들 선택하기', done: '계좌 선택'
    },
    {
      key: 'cardpick', group: '카드', q: '가게에서 쓰는 카드도 골라주세요',
      cardPick: true,
      help: '카드 지출을 함께 살펴보기 위한 선택이에요. 가게에서 쓰는 카드를 모두 골라 주세요.',
      cta: '이 카드들 선택하기', done: '카드 선택'
    },
    {
      key: 'delivery', group: '배달', q: '배달 정산 파일을 올려주세요',
      upload: true,
      help: '쿠팡이츠에서 내려받은 XLSX 정산 명세를 확인한 뒤 저장해요. 날짜 입력 없이 저장할 수 있고, 현금흐름에는 아직 반영하지 않아요.',
      cta: '이 파일로 시작하기', done: '배달 정산 연결'
    }
  ];

  prototypeWindow.ConnectScreen = function ConnectScreen({ onNext, stage: initial = 'idle', hold, draft, live = false, manage }) {
    /*
      이 화면을 새로고침으로 바로 열면 메모리의 선택 사업장이 없다. 목록과 대조해 다시
      확정한다 — 진단 화면이 쓰는 것과 같은 훅이다. 목록이 오기 전에는 아무것도 확정하지
      않으므로(BR-033) 검증 안 된 businessId 로 조회가 나가지 않는다.
    */
    useRestoreSelectedBusiness(useBusinesses().data?.content);
    const businessId = useSelectedBusiness(s => s.businessId);
    const cardUserId = useSession(s => s.user?.userId ?? null);
    const cardAccessToken = useSession(s => s.accessToken);
    const STAGE_AT = { fin: 1, bank: 3, card: 4, delivery: 5 };
    const startAt = initial === 'done' ? CONNECT_STEPS.length : (STAGE_AT[initial] || 0);
    const [step, setStep] = React.useState(startAt);
    const baseStep = CONNECT_STEPS[step];
    const cur = live && baseStep?.acctPick ? { ...baseStep, help: '가게 계좌를 골라 주세요. 첫 계좌만 1원으로 확인하면 나머지 계좌는 이어서 연결해요. 거래내역은 마지막 분석하기에서 가져와요.' }
      : baseStep;
    const [fetching, setFetching] = React.useState(false);
    /* 연결 1회당 한 번 받는다. 서버에 남기지 않으므로 사업장·세션이 바뀌면 다시 받는다. */
    const [consented, setConsented] = React.useState(false);
    const [consentOpen, setConsentOpen] = React.useState(false);
    const [deliveryDrop, setDeliveryDrop] = React.useState(false);
    const [posDrop, setPosDrop] = React.useState(false);
    const [showPosFallback, setShowPosFallback] = React.useState(false);
    const delivery = useDeliveryImport();
    const pos = useImportFiles(POS_STANDARD_IMPORT_CONFIG);
    const files = delivery.files;
    const deliveryReading = files.some(f => ['validating', 'accepting', 'polling'].includes(f.status));
    const posReading = pos.files.some(f => ['validating', 'accepting', 'polling'].includes(f.status));
    /* POS 저장은 모달 안에서 끝난다. 페이지의 주 버튼은 그 진행 상태를 가져가지 않는다. */
    const reading = cur?.upload ? deliveryReading : false;
    const [copyNotice, setCopyNotice] = React.useState('');
    const deliveryFileRef = React.useRef(null);
    const posFileRef = React.useRef(null);
    const [accts, setAccts] = React.useState(live ? (draft?.businessId === businessId ? draft.accts : []) : (draft?.accts || FIN_ACCOUNTS));
    const [cards, setCards] = React.useState(live ? [] : (draft?.cards || FIN_CARDS));
    /* 시드 매장의 [POS 연결] 결과와 [카드·배달 정산 불러오기] 접수. 분석 화면을 다녀와도 draft 로 남는다. */
    const [posLink, setPosLink] = React.useState(live && draft?.businessId === businessId ? draft.posLink ?? null : null);
    const posLinkKey = React.useRef('');
    const [settlementRequested, setSettlementRequested] = React.useState(live && draft?.businessId === businessId && !!draft.settlementRequested);
    /* 시드 매장인지는 서버 설정만 본다(외부 금융망을 부르지 않는다). 모르면 버튼을 보이지 않는다. */
    const [seedStore, setSeedStore] = React.useState(false);
    const seedScopeBusiness = pos.scope?.businessId;
    const seedScopeStore = pos.scope?.storeId;
    React.useEffect(() => {
      setSeedStore(false);
      if (!live || !seedScopeBusiness || !seedScopeStore) return;
      const controller = new AbortController();
      importApi.demoSeedStatus(seedScopeBusiness, seedScopeStore, controller.signal)
        .then(status => { if (!controller.signal.aborted) setSeedStore(status.enabled); })
        .catch(() => {});
      return () => controller.abort();
    }, [live, seedScopeBusiness, seedScopeStore]);
    /* 서버 연동 버튼이 보이는 시드 가게에서는 버튼 한 번으로 불러오는 흐름에 맞춰 안내한다. */
    const SEED_COPY = {
      code: { help: 'POS에 서비스 코드를 입력했다면 [POS 연결] 한 번으로 매출을 자동으로 가져와요.' },
      delivery: { q: '카드·배달 정산을 불러올게요', help: '[카드·배달 정산 불러오기] 한 번이면 카드사·배달앱 정산 내역을 자동으로 가져와요. 파일로 올려도 돼요.' }
    };
    const shown = live && seedStore && cur && SEED_COPY[cur.key] ? { ...cur, ...SEED_COPY[cur.key] } : cur;
    const [cardError, setCardError] = React.useState('');
    const [cardBusy, setCardBusy] = React.useState(false);
    const [cardOrigin, setCardOrigin] = React.useState('');
    const [seedCards, setSeedCards] = React.useState(false);
    const [cardPartial, setCardPartial] = React.useState('');
    const [cardReload, setCardReload] = React.useState(0);
    const cardIntent = React.useRef({});
    const cardEpoch = React.useRef(0);
    const cardMounted = React.useRef(false);
    React.useEffect(() => {
      cardMounted.current = true;
      const invalidateCardScope = () => {
        cardEpoch.current += 1;
        cardIntent.current = {};
        setCards([]); setCardError(''); setCardBusy(false); setSeedCards(false); setCardPartial('');
        setCardReload(value => value + 1);
      };
      const unselect = useSelectedBusiness.subscribe((next, prev) => { if (next.businessId !== prev.businessId) invalidateCardScope(); });
      const unauth = useSession.subscribe((next, prev) => { if (next.user?.userId !== prev.user?.userId || next.accessToken !== prev.accessToken) invalidateCardScope(); });
      return () => { cardMounted.current = false; cardEpoch.current += 1; unselect(); unauth(); };
    }, []);
    const toggleAcct = k => setAccts(v => v.map((a, i2) => (i2 === k ? Object.assign({}, a, { on: !a.on }) : a)));
    /* 온보딩은 여러 장을 고른다. 마이페이지(manage)는 한 장을 연결하고 바로 닫히므로 한 장만. */
    const toggleCard = k => setCards(v => v.map((c, i2) => (i2 === k ? Object.assign({}, c, { on: !c.on }) : live && manage ? Object.assign({}, c, { on: false }) : c)));
    const takeFiles = (importer, list) => {
      const arr = Array.from(list || []).slice(0, 3);
      if (!arr.length) return;
      importer.add(arr, { kind: 'USER_FILE' });
    };
    const picked = accts.filter(a => a.on);
    const lead = picked[0] || accts[0];
    const pickedCards = cards.filter(c => c.on);
    React.useEffect(() => { setStep(startAt); }, [initial]);
    const previousScope = React.useRef({ businessId, cardUserId, cardAccessToken });
    React.useEffect(() => {
      if (live && (previousScope.current.businessId !== businessId || previousScope.current.cardUserId !== cardUserId || previousScope.current.cardAccessToken !== cardAccessToken)) {
        setAccts([]); setCards([]); setCardError(''); setCardBusy(false); setConsented(false);
        setPosLink(null); setSettlementRequested(false); posLinkKey.current = '';
        cardIntent.current = {};
        if (previousScope.current.businessId !== businessId) setStep(STAGE_AT.bank);
      }
      previousScope.current = { businessId, cardUserId, cardAccessToken };
    }, [businessId, cardUserId, cardAccessToken, live]);
    /* 목록을 불러오는 단계에서는 조회 중 상태를 먼저 보여줍니다 */
    React.useEffect(() => {
      const k = CONNECT_STEPS[step] && CONNECT_STEPS[step].key;
      if ((!live && k === 'acctpick') || (!live && k === 'cardpick')) {
        setFetching(true);
        const id = setTimeout(() => setFetching(false), 1100);
        return () => clearTimeout(id);
      }
      setFetching(false);
    }, [step, live]);
    React.useEffect(() => {
      // 온보딩에서는 계좌 단계에서 카드 후보도 함께 불러온다 — "한 번에 불러오기".
      // manage(마이페이지 카드 연결)는 예전대로 카드 단계에서만 부른다.
      const stepKey = CONNECT_STEPS[step]?.key;
      if (!live || !businessId || !(stepKey === 'cardpick' || (!manage && stepKey === 'acctpick'))) return;
      const controller = new AbortController();
      setFetching(true); setCards([]); setCardError(''); setCardOrigin(''); setSeedCards(false);
      heldCardApi.candidates(businessId, controller.signal).then(result => {
        if (!controller.signal.aborted) {
          setCardOrigin(result.provenance === 'TEST_FIXTURE' ? '' : '교육용 금융망 자료');
          setSeedCards(result.provenance === 'TEST_FIXTURE');
          setCards(result.cards.filter(c => !manage?.sourceId || c.connectedSourceId === manage.sourceId).map(c => ({ ...c, issuer: c.issuerName, no: c.numberMasked, on: false })));
        }
      }).catch(() => { if (!controller.signal.aborted) setCardError('보유 카드를 불러오지 못했어요. 다시 시도해 주세요.'); })
        .finally(() => { if (!controller.signal.aborted) setFetching(false); });
      return () => controller.abort();
    }, [live, businessId, cardUserId, cardAccessToken, step, cardReload]);
    /*
      카드 한 장의 연결만 완료한다. 거래 수집은 마지막 분석하기에서 실행한다.
      실패는 그대로 throw 한다 — 부른 쪽이 한 장짜리인지 여러 장짜리인지에 따라 다르게 다룬다.

      멱등키는 카드마다 따로다. 여러 장을 이어 연결할 때 한 벌을 돌려쓰면 두 번째 카드가
      첫 번째 카드의 키로 요청돼 같은 요청으로 취급된다.
    */
    const connectOneCard = async (chosen, isCurrent) => {
      const intent = (cardIntent.current[chosen.selectionToken] ??= {
        connectKey: crypto.randomUUID(), syncKey: crypto.randomUUID(), sourceId: '', retrySync: false,
      });
      const sourceId = intent.sourceId || (await heldCardApi.connect(businessId, chosen.selectionToken, intent.connectKey, chosen.connectionStatus === 'DISCONNECTED' ? chosen.connectedSourceId : undefined)).dataSourceId;
      if (!isCurrent()) return null;
      intent.sourceId = sourceId;
      if (manage) {
        if (manage.sourceId && sourceId !== manage.sourceId) throw new Error('선택한 카드와 연결 결과가 달라요. 다시 확인해 주세요.');
        manage.onClose('카드 연결을 확인했어요. 연결한 카드의 자세히 보기에서 지금 받기를 눌러 거래를 수집해 주세요.');
        return null;
      }
      // Onboarding only connects. Collection starts from the final analysis action.
      return 0;
    };
    /** 사업장·계정이 그대로인 동안만 결과를 반영한다. 늦게 온 응답이 새 화면을 덮지 않게. */
    const scopeGuard = () => {
      const epoch = cardEpoch.current;
      return () => cardMounted.current && cardEpoch.current === epoch &&
        useSelectedBusiness.getState().businessId === businessId &&
        (useSession.getState().user?.userId ?? null) === cardUserId && useSession.getState().accessToken === cardAccessToken;
    };
    /*
      고른 카드를 차례로 잇는다. 한 장이 실패하면 멈추고 알린다 — 일부만 된 것을 "완료"로 적지
      않는다 (FR-DATA-014). 다시 누르면 이미 이은 카드는 영수증(intent.sourceId)으로 건너뛴다.
    */
    const connectPickedCard = async () => {
      if (!businessId || !pickedCards.length || cardBusy) return;
      const isCurrent = scopeGuard();
      setCardBusy(true); setCardError('');
      try {
        let collected = 0;
        for (const chosen of pickedCards) {
          const rows = await connectOneCard(chosen, isCurrent);
          if (rows === null || !isCurrent()) return;
          collected += rows;
        }
        setCardCollected(collected);
        go();
      } catch (error) { if (isCurrent()) setCardError(error instanceof Error ? error.message : '카드 연결을 확인하지 못했어요.'); }
      finally { if (cardMounted.current) setCardBusy(false); }
    };
    /*
      시드 매장의 POS 매출을 서버가 가진 시드 파일로 가져온다. 버튼은 시드 매장에만 보인다 —
      그래도 서버가 404 면 이 매장은 지원하지 않는다.
      접수 키는 한 번의 시도 동안 유지해, 응답을 잃고 다시 눌러도 같은 접수가 된다.
    */
    const connectDemoPos = async () => {
      const s = pos.scope;
      if (!s || !pos.ready || posLink?.status === 'running') return;
      const isCurrent = () => cardMounted.current && useSelectedBusiness.getState().businessId === s.businessId;
      const signal = new AbortController().signal;
      posLinkKey.current ||= crypto.randomUUID();
      setPosLink({ status: 'running' });
      try {
        const accepted = await importApi.demoSeed(s.businessId, s.storeId, 'pos-import', posLinkKey.current, signal);
        for (;;) {
          const job = await importApi.job(s, accepted.jobId, signal);
          if (!isCurrent()) return;
          if (job.status === 'SUCCEEDED') { posLinkKey.current = ''; setPosLink({ status: 'done', count: job.processedCount ?? 0 }); return; }
          if (job.status === 'FAILED' || job.status === 'CANCELLED') {
            posLinkKey.current = '';
            setPosLink({ status: 'error', message: 'POS 매출을 가져오지 못했어요. 다시 시도해 주세요.' });
            return;
          }
          await new Promise(resolve => setTimeout(resolve, 1000));
        }
      } catch (error) {
        if (!isCurrent()) return;
        if (error instanceof ApiError && error.status === 404) { posLinkKey.current = ''; setPosLink({ status: 'unavailable' }); return; }
        setPosLink({ status: 'error', message: 'POS 매출을 가져오지 못했어요. 다시 시도해 주세요.' });
      }
    };
    const allDone = step >= CONNECT_STEPS.length;
    const go = () => manage ? manage.onClose() : setStep(step + 1);
    /* 닫은 경고는 같은 문구로 다시 세우지 않는다. 문구가 바뀌면 그것은 새 소식이다. */
    const [dismissedNotice, setDismissedNotice] = React.useState('');
    /* 카드 수집이 끝났을 때 실제로 몇 건을 받았는지. 마지막 확인 화면이 이것을 쓴다. */
    const [cardCollected, setCardCollected] = React.useState(null);

    /*
      마지막 확인 화면의 네 줄. 전부 앞 단계에서 실제로 한 일에서 나온다 —
      고른 계좌·카드, 저장한 파일, 수집한 건수. 고정 문구로 채우지 않는다.
      한 것이 없으면 "안 함" 으로 적고 연결한 것으로 세지 않는다.
    */
    const collectedRows = live ? picked.reduce((sum, a) => sum + (a.processedCount || 0), 0) : 0;
    const partialAcct = live && picked.some(a => a.partial);
    const summaryRows = [
      posLink?.status === 'done'
        ? ['POS 매출 연결', posLink.count.toLocaleString('ko-KR') + '건', 'POS 연결 완료 · ' + posLink.count.toLocaleString('ko-KR') + '건', true]
        : pos.files.length
        ? ['POS 매출 ' + pos.files.length + '개 파일', pos.files.map(f => f.name).join(' · '),
           pos.files.every(f => f.status === 'saved') ? '매출 행 저장 완료 · 현금흐름 분석 미반영' : '저장 결과 확인 필요', true]
        : ['POS 매출 연결 안 함', '건너뜀', '이번 연결 대상에 포함하지 않아요', false],
      picked.length
        ? ['계좌 ' + picked.length + '개', (lead?.bank || '') + ' ' + (lead?.no || '') + (picked.length > 1 ? ' 외 ' + (picked.length - 1) + '개' : ''),
           live ? '연결 완료 · 분석 시 거래 수집' : '잔액 · 거래내역', true]
        : ['계좌 연결 안 함', '건너뜀', '이번 연결 대상에 포함하지 않아요', false],
      pickedCards.length
        ? ['카드 ' + pickedCards.length + '장', pickedCards[0].issuer + ' ' + pickedCards[0].no + (pickedCards.length > 1 ? ' 외 ' + (pickedCards.length - 1) + '장' : ''),
           live ? '연결 완료 · 분석 시 거래 수집' : '결제 내역 · 주차별 청구서', true]
        : ['카드 연결 안 함', '건너뜀', '이번 연결 대상에 포함하지 않아요', false],
      files.length
        ? ['배달 정산 ' + files.length + '개 파일', files.map(f => f.app).join(' · '),
           (files.every(f => f.status === 'saved') ? '명세 저장 완료 · 현금흐름 미반영' : '저장 결과 확인 필요') + (settlementRequested ? ' · 카드·배달 정산은 분석하기에서 불러와요' : ''), true]
        : settlementRequested
        ? ['카드·배달 정산 불러오기', '접수됨', '분석하기에서 자동으로 불러와요', true]
        : ['배달 정산 없음', '건너뜀', '이번 연결 대상에 포함하지 않아요', false]
    ];
    const connectedCount = summaryRows.filter(row => row[3]).length;

    /* 시연용 예시. 실제 앱의 서비스 코드나 연결 확인 결과가 아니다. */
    const code = 'ASG-4821-K9';
    const copyCode = async () => {
      try {
        await navigator.clipboard.writeText(code);
        setCopyNotice('서비스 코드를 복사했어요.');
      } catch {
        setCopyNotice('복사하지 못했어요. 코드를 직접 선택해 복사해 주세요.');
      }
    };

    /* 상자 안에 들어가는 파일 줄. 저장 전에는 바꾸기·삭제로 고칠 수 있다. */
    const importFileRows = ({ importer, fileRef }) => !importer.files.length ? null : (
      <div style={{ display: 'flex', flexDirection: 'column', padding: '0 16px 14px' }}>
        {importer.files.map((f, k) => (
          <span key={f.id} style={{
            display: 'flex', alignItems: 'center', gap: 12, padding: '14px 2px',
            borderTop: '1px solid ' + (k ? 'var(--line-soft)' : 'var(--line)')
          }}>
            <span style={{
              flex: '0 0 auto', padding: '4px 8px', border: '1px solid var(--line)', whiteSpace: 'nowrap',
              font: 'var(--fw-bold) 10px/1.4 var(--font-ui)', color: 'var(--text-body)'
            }}>{f.app}</span>
            <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 3 }}>
              <span style={{
                font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-title)',
                overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap'
              }}>{f.name}</span>
              <span style={{ font: 'var(--fw-regular) 11px/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>{f.message}</span>
              {f.details?.map((detail, i) => <span role="alert" key={`${detail.field}-${i}`} style={{ font: 'var(--fw-regular) 11px/1.4 var(--font-ui)', color: 'var(--danger-text)' }}>
                {detail.field}: {detail.reason}
              </span>)}
              {f.validation ? <span style={{ font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>
                정상 {f.validation.validRows}행 · 오류 {f.validation.errorRows}행 · 검증 만료 {new Date(f.validation.expiresAt).toLocaleString('ko-KR')}
                <span style={{ display: 'block' }}>{provenanceLabel(f.validation.provenance)}</span>
                {f.validation.columnCheck.unknownColumns.length ? <span style={{ display: 'block' }}>
                  알 수 없는 열: {f.validation.columnCheck.unknownColumns.slice(0, 3).map(column => column.length > 40 ? column.slice(0, 39) + '…' : column).join(' · ')}{f.validation.columnCheck.unknownColumns.length > 3 ? ` 외 ${f.validation.columnCheck.unknownColumns.length - 3}개` : ''}
                </span> : null}
                {f.validation.duplicateCheck.duplicatedRows > 0 ? <span style={{ display: 'block' }}>
                  {f.validation.duplicateCheck.crossFileIdentityVerified
                    ? `정상 ${f.validation.validRows}행에는 확인된 중복 ${f.validation.duplicateCheck.duplicatedRows}행이 포함돼요. 저장할 때 제외해요.`
                    : `정상 ${f.validation.validRows}행에는 중복 후보 ${f.validation.duplicateCheck.duplicatedRows}행이 포함돼요. 저장할 때 제외될 수 있어요.`}
                </span> : null}
                {f.validation.errors.slice(0, 3).map((error, i) => <span key={i} style={{ display: 'block' }}>{error.rowNumber}행 · {error.column}: {error.reason}</span>)}
              </span> : null}
              {f.result ? <span style={{ font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>
                저장 {f.result.appliedRows}행 · 제외 {f.result.skippedRows}행 · 중복 {f.result.duplicatedRows}행
                <span style={{ display: 'block' }}>{provenanceLabel(f.result.provenance)}</span>
                {f.result.warnings.map(warning => <span key={warning.code} style={{ display: 'block' }}>{warning.message}</span>)}
              </span> : null}
              {f.status === 'polling' && typeof f.progress === 'number' ? <progress aria-label="파일 저장 진행" value={f.progress} max={100} /> : null}
              {f.status === 'choice' ? <span style={{ display: 'flex', gap: 8 }}>
                <button type="button" disabled={!importer.ready} onClick={() => importer.start(f.id, f.validation?.errorRows ? 'SKIP_ERROR_ROWS' : 'CONFIRM_REVIEW')}>
                  {f.validation?.errorRows ? '오류 행 제외하고 저장' : '안내 확인 후 저장'}
                </button>
                <button type="button" onClick={() => importer.start(f.id, 'ABORT_ALL')}>전체 저장 중단</button>
              </span> : null}
              {f.status === 'error' ? <button type="button" disabled={!importer.ready} onClick={() => importer.start(f.id)}>{f.retryKey ? '재접수 결과 확인' : f.retryable ? '같은 파일 저장 재시도' : '다시 확인'}</button> : null}
            </span>
            <span style={{ flex: '0 0 auto', display: 'flex', alignItems: 'center', gap: 10 }}>
              {/* 접수한 뒤에는 서버에 남은 것을 화면에서 바꿀 수 없다. 저장 전에만 연다. */}
              {f.jobId || f.key ? null : (
                <button type="button" aria-label={f.name + ' 파일 바꾸기'}
                  onClick={() => { importer.remove(f.id); if (fileRef.current) fileRef.current.click(); }} style={{
                    all: 'unset', cursor: 'pointer', font: 'var(--fw-regular) 11px/1 var(--font-ui)',
                    color: 'var(--text-muted)', textDecoration: 'underline'
                  }}>바꾸기</button>
              )}
              <button type="button" aria-label={f.name + ' 삭제'} onClick={() => importer.remove(f.id)} style={{
                all: 'unset', cursor: 'pointer', font: 'var(--fw-regular) 11px/1 var(--font-ui)',
                color: 'var(--text-muted)', textDecoration: 'underline'
              }}>삭제</button>
            </span>
          </span>
        ))}
      </div>
    );

    const importUpload = ({ importer, inputLabel, accept, hint, empty, fileRef, drop, setDrop, inModal }) => {
      const busy = importer.files.some(f => ['validating', 'accepting', 'polling'].includes(f.status));
      /*
        파일을 저장할 수 없는 상태는 회색 한 줄로 흘려보내면 못 보고 계속 올리려 한다.
        페이지 위에서는 모달로 세운다 — 닫으면 같은 문구로는 다시 뜨지 않는다.
        이미 모달 안이면 모달을 또 세우지 않는다. 둘이 겹쳐 뒤엣것이 보이지 않고
        닫기 버튼이 두 개가 된다. 그 자리에서는 같은 문구를 경고 줄로 세워 둔다.
      */
      const blocked = !importer.ready && !!importer.notice;
      const warn = blocked && !inModal && dismissedNotice !== importer.notice;
      const fileRows = importFileRows({ importer, fileRef });
      return (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
          <input ref={fileRef} type="file" multiple accept={accept} aria-label={inputLabel}
            onChange={e => { takeFiles(importer, e.target.files); e.target.value = ''; }}
            style={{ display: 'none' }} />
          {/*
            고른 파일은 상자 밖이 아니라 점선 안에 쌓는다 — 상자 하나가 "이 화면에서 올린 것"이다.
            바깥은 div 여야 한다. button 안에 button 을 넣으면 바꾸기·삭제가 눌리지 않는다.
          */}
          <div
            onDragOver={e => { e.preventDefault(); setDrop(true); }}
            onDragLeave={() => setDrop(false)}
            onDrop={e => { e.preventDefault(); setDrop(false); takeFiles(importer, e.dataTransfer.files); }}
            style={{
              boxSizing: 'border-box', width: '100%', display: 'flex', flexDirection: 'column',
              border: '1px dashed ' + (drop ? 'var(--ink-900)' : 'var(--line-strong)'),
              background: drop ? 'var(--ivory-100)' : 'transparent',
              transition: 'border-color .16s, background .16s'
            }}>
            <button type="button"
              onClick={() => fileRef.current && fileRef.current.click()}
              style={{
                all: 'unset', cursor: 'pointer', boxSizing: 'border-box', width: '100%',
                display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 7,
                padding: '30px 20px', textAlign: 'center'
              }}>
              {busy ? (
                <span style={{ display: 'flex', alignItems: 'center', gap: 8, font: 'var(--fw-bold) 15px/1.4 var(--font-ui)', color: 'var(--text-title)' }}>
                  <span style={{
                    width: 14, height: 14, borderRadius: 7, border: '1.5px solid var(--line-strong)',
                    borderTopColor: 'var(--ink-900)', animation: 'lfSpin .7s linear infinite'
                  }} />
                  파일을 읽는 중
                </span>
              ) : (
                <span style={{ font: 'var(--fw-bold) 15px/1.4 var(--font-ui)', color: 'var(--text-title)' }}>
                  파일을 끌어다 놓거나 눌러서 선택
                </span>
              )}
              {hint ? <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>{hint}</span> : null}
            </button>
            {fileRows}
          </div>
          <span role="status" style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
            {blocked ? null : importer.notice}
            {importer.files.some(f => f.jobId || f.key) ? <span style={{ display: 'block' }}>목록에서 삭제해도 이미 접수된 저장은 취소되지 않아요.</span> : null}
          </span>
          {blocked && inModal ? (
            <span style={{
              display: 'flex', flexDirection: 'column', alignItems: 'flex-start', gap: 8,
              padding: '14px 16px', borderRadius: 12,
              background: 'var(--warn-bg)', border: '1px solid var(--warn-line)'
            }}>
              <span role="alert" style={{ font: 'var(--fw-regular) 13px/1.6 var(--font-ui)', color: 'var(--warn-text)' }}>
                {importer.notice}
              </span>
              <button type="button" onClick={() => importer.recheck()} style={{
                all: 'unset', cursor: 'pointer', font: 'var(--fw-bold) 12px/1 var(--font-ui)',
                color: 'var(--warn-text)', textDecoration: 'underline'
              }}>매장 다시 확인</button>
            </span>
          ) : null}
          {warn ? (
            <DS.Modal width={420} title="아직 파일을 저장할 수 없어요" onClose={() => setDismissedNotice(importer.notice)}
              icon={<span aria-hidden="true" style={{
                width: 22, height: 22, flex: '0 0 auto', borderRadius: 11, background: 'var(--warn-text)',
                color: 'var(--white)', display: 'flex', alignItems: 'center', justifyContent: 'center',
                font: 'var(--fw-bold) 13px/1 var(--font-ui)'
              }}>!</span>}
              footer={<button type="button" style={authPrimary(false)}
                onClick={() => { setDismissedNotice(importer.notice); importer.recheck(); }}>매장 다시 확인</button>}>
              <span role="alert" style={{ display: 'block', font: 'var(--fw-regular) 14px/1.7 var(--font-ui)', color: 'var(--text-body)' }}>
                {importer.notice}
              </span>
            </DS.Modal>
          ) : null}
          {importer.files.length ? null
            : <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>{empty}</span>}
        </div>
      );
    };

    /* 조회 중 — 응답을 기다리는 동안의 자리 */
    const skeleton = (label, n) => (
      <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
        <span style={{ display: 'flex', alignItems: 'center', gap: 8, font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>
          <span style={{
            width: 13, height: 13, borderRadius: 7, border: '1.5px solid var(--line-strong)',
            borderTopColor: 'var(--ink-900)', animation: 'lfSpin .7s linear infinite'
          }} />
          {label}
        </span>
        <div style={{ display: 'flex', flexDirection: 'column' }}>
          {Array.from({ length: n }).map((_, k) => (
            <span key={k} style={{
              display: 'flex', alignItems: 'center', gap: 12, padding: '18px 2px',
              borderTop: '1px solid ' + (k ? 'var(--line-soft)' : 'var(--line)')
            }}>
              <span style={{ width: 18, height: 18, flex: '0 0 auto', background: 'var(--ivory-100)' }} />
              <span style={{ flex: 1, display: 'flex', flexDirection: 'column', gap: 6 }}>
                <span style={{ width: '46%', height: 10, background: 'var(--ivory-100)' }} />
                <span style={{ width: '68%', height: 8, background: 'var(--ivory-100)' }} />
              </span>
              <span style={{ width: 76, height: 12, background: 'var(--ivory-100)' }} />
            </span>
          ))}
          <span style={{ borderTop: '1px solid var(--line)' }} />
        </div>
      </div>
    );

    /*
      동의문 모달. 끝까지 읽기 전에는 동의 버튼을 주지 않는다 — 한 번에 내려주는 버튼이
      그 읽기를 대신한다. 내용이 짧아 스크롤이 없으면 처음부터 바닥이므로 바로 동의할 수 있다.
      닫기 버튼은 DS.Modal 이 이미 갖고 있다. 여기서 또 만들지 않는다.
    */
    const ConsentModal = ({ onAgree, onClose }) => {
      const bodyRef = React.useRef(null);
      const [atBottom, setAtBottom] = React.useState(false);
      const check = React.useCallback(() => {
        const el = bodyRef.current;
        if (el) setAtBottom(el.scrollTop + el.clientHeight >= el.scrollHeight - 2);
      }, []);
      React.useEffect(check, [check]);
      return (
        <DS.Modal width={520} title="개인정보 수집·이용 동의" onClose={onClose} footer={
          atBottom
            ? <button type="button" style={authPrimary(false)} onClick={onAgree}>필수 동의하기</button>
            : <button type="button" style={authPrimary(false)} onClick={() => {
                const el = bodyRef.current;
                if (el) el.scrollTo({ top: el.scrollTop + el.clientHeight, behavior: 'smooth' });
              }}>아래로 내리기</button>
        }>
          <div ref={bodyRef} onScroll={check} style={{
            maxHeight: 360, overflowY: 'auto', display: 'flex', flexDirection: 'column', gap: 18,
            font: 'var(--fw-regular) 13px/1.7 var(--font-ui)', color: 'var(--text-body)'
          }}>
            {CONSENT_SECTIONS.map(([title, rows]) => (
              <section key={title} style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                <h3 style={{ margin: 0, font: 'var(--fw-bold) 14px/1.4 var(--font-ui)', color: 'var(--text-title)' }}>{title}</h3>
                {rows.map(row => (
                  <p key={row} style={{ margin: 0, wordBreak: 'keep-all' }}>{row}</p>
                ))}
              </section>
            ))}
          </div>
        </DS.Modal>
      );
    };

    const checkBox = on => (
      <span style={{
        width: 18, height: 18, flex: '0 0 auto', borderRadius: 3,
        display: 'flex', alignItems: 'center', justifyContent: 'center',
        background: on ? 'var(--ink-900)' : 'var(--white)',
        border: '1px solid ' + (on ? 'var(--ink-900)' : 'var(--line-strong)'),
        color: 'var(--white)', font: 'var(--fw-bold) 10px/1 var(--font-ui)'
      }}>{on ? '✓' : ''}</span>
    );

    const kindTag = t => (
      <span style={{
        flex: '0 0 auto', padding: '3px 7px', whiteSpace: 'nowrap',
        border: '1px solid ' + (t === '대출' ? 'var(--warn-line)' : 'var(--line)'),
        background: t === '대출' ? 'var(--warn-bg)' : 'transparent',
        font: 'var(--fw-bold) 10px/1.4 var(--font-ui)',
        color: t === '대출' ? 'var(--warn-text)' : 'var(--text-body)'
      }}>{t}</span>
    );

    return (
      <prototypeWindow.Page align="center" justify="center" gap={0} header={<prototypeWindow.OnboardHeader />}
        bodyStyle={{ padding: 0 }}>
        {/* 진행 단계 — 어느 단계에서나 같은 자리에 */}
        <span style={{
          position: 'absolute', top: 'calc(var(--topbar-h) + 40px)', left: 0, right: 0, zIndex: 5,
          display: 'flex', justifyContent: 'center', pointerEvents: 'none'
        }}>
          <span style={{ width: 560, pointerEvents: 'auto' }}>
            <div style={{ display: 'flex', gap: 12 }}>
              {(manage ? [[initial === 'card' ? '카드 연결' : '계좌 연결', '금융망', step, step + 1]] : [['POS 연결', 'POS', 0, 1], ['카드·계좌 연결', '금융망', 1, 5], ['배달 정산', '배달', 5, 6]]).map(([name, g, from, to], gi) => {
                const total = to - from;
                const filled = Math.max(0, Math.min(total, step - from));
                const skipped = (g === '배달' && step >= to && !files.length && !settlementRequested)
                  || (live && g === 'POS' && step >= to && posLink?.status !== 'done');
                const state = skipped ? 'todo' : step >= to ? 'done' : step >= from ? 'active' : 'todo';
                return (
                  <div key={g} style={{ flex: 1, display: 'flex', flexDirection: 'column', gap: 9 }}>
                    <span style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                      <span style={{
                        width: 21, height: 21, flex: '0 0 auto', borderRadius: 11,
                        display: 'flex', alignItems: 'center', justifyContent: 'center',
                        background: state === 'done' ? 'var(--decision-dot)' : state === 'active' ? 'var(--ink-900)' : 'var(--white)',
                        border: '1px solid ' + (state === 'todo' ? 'var(--line-strong)' : 'transparent'),
                        color: state === 'todo' ? 'var(--text-muted)' : 'var(--white)',
                        font: 'var(--fw-bold) 11px/1 var(--font-num)',
                        transition: 'background .24s, color .24s'
                      }}>{skipped ? '−' : state === 'done' ? '✓' : gi + 1}</span>
                      <span style={{
                        flex: 1, minWidth: 0, font: 'var(--fw-bold) var(--fs-body)/1.3 var(--font-ui)',
                        color: state === 'todo' ? 'var(--text-muted)' : 'var(--text-title)'
                      }}>{name}</span>
                      <span style={{ font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-num)', color: 'var(--text-muted)' }}>
                        {skipped ? '건너뜀' : `${Math.min(filled, total)}/${total}`}
                      </span>
                    </span>
                    <span style={{ display: 'flex', gap: 3 }}>
                      {Array.from({ length: total }).map((_, k) => (
                        <span key={k} style={{
                          flex: 1, height: 4,
                          background: k < filled ? (state === 'done' ? 'var(--decision-dot)' : 'var(--ink-900)') : 'var(--line)',
                          transition: 'background .28s'
                        }} />
                      ))}
                    </span>
                  </div>
                );
              })}
            </div>
          </span>
        </span>
        <span style={{
          position: 'absolute', left: 0, right: 0, bottom: 0,
          top: 'calc(var(--topbar-h) + 72px)',
          // 위아래를 같게 둔다. 아래만 96px 이면 내용이 화면에 들어가도 그 차이만큼 넘쳐
          // 스크롤바가 생긴다 — 밑에 아무것도 없는데 스크롤이 도는 이유였다.
          display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '32px 48px', boxSizing: 'border-box',
          overflowY: 'auto'
        }}>
        <div style={{ position: 'relative', width: 560, flex: '0 0 auto', margin: 'auto 0', display: 'flex', flexDirection: 'column', gap: 22 }}>
        {hold ? (
          <span style={{
            position: 'absolute', inset: -20, zIndex: 30,
            display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', gap: 12,
            background: 'rgba(250,249,246,.9)', border: '1px dashed var(--line-strong)', boxSizing: 'border-box'
          }}>
            <span style={{
              width: 44, height: 44, display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
              border: '1.5px solid var(--ink-900)', color: 'var(--text-title)'
            }}>{prototypeWindow.lineIcon('lock', 22)}</span>
            <span style={{ font: '700 19px/1.4 var(--font-ui)', color: 'var(--text-title)' }}>보류 중인 화면이에요</span>
            <span style={{
              width: 400, textAlign: 'center', textWrap: 'pretty',
              font: 'var(--fw-regular) var(--fs-sm)/1.7 var(--font-ui)', color: 'var(--text-muted)'
            }}>결정이 끝나면 다시 만들 예정이에요.</span>
            <span style={{
              padding: '5px 10px', border: '1px solid var(--line-strong)',
              font: 'var(--fw-bold) 11px/1.5 var(--font-ui)', color: 'var(--text-muted)', letterSpacing: '.04em'
            }}>결정 대기</span>
          </span>
        ) : null}
          {/*
            지금 답할 한 가지. 단계 화면은 면을 두르지 않는다 — 한 번에 한 가지만 묻는 자리라
            테두리가 감쌀 "다른 것" 이 없고, 화면마다 빈 테를 하나 더 그리는 꼴이 된다.
          */}
          {!allDone ? (
            <div key={cur.key} style={{
              display: 'flex', flexDirection: 'column', gap: 16,
              animation: 'lfRise .34s cubic-bezier(.2,.8,.2,1) both'
            }}>
              <div style={{ display: 'flex', flexDirection: 'column', gap: 7, paddingBottom: 8 }}>
                <span style={{ margin: 0, font: '700 22px/1.4 var(--font-ui)', color: 'var(--text-title)', letterSpacing: '-.01em', textWrap: 'pretty' }}>{shown.q}</span>
                <span style={{ margin: 0, font: '400 14px/1.7 var(--font-ui)', color: 'var(--text-muted)', textWrap: 'pretty' }}>{shown.help}</span>
              </div>

              {cur.codeBox ? (
                <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                  <div style={{
                    display: 'flex', alignItems: 'center', gap: 14, padding: '20px 22px',
                    background: 'transparent', border: '1.5px solid #0064FF', borderRadius: 'var(--radius-md)'
                  }}>
                    <span style={{
                      width: 40, height: 40, flex: '0 0 auto', borderRadius: 10, background: 'transparent',
                      display: 'flex', alignItems: 'center', justifyContent: 'center'
                    }}>
                      <img src={A('mark-toss.png')} width="26" height="26" alt="" />
                    </span>
                    <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 3 }}>
                      <span style={{ font: 'var(--fw-regular) 12px/1 var(--font-ui)', color: 'var(--text-muted)', letterSpacing: '.08em' }}>서비스 코드</span>
                      <span style={{ font: '700 26px/1.2 var(--font-num)', color: 'var(--brand)', letterSpacing: '.06em', fontVariantNumeric: 'tabular-nums' }}>{code}</span>
                    </span>
                    <Button variant="secondary" size="sm" onClick={copyCode}>코드 복사</Button>
                  </div>
                  {copyNotice ? <span role="status">{copyNotice}</span> : null}
                  {/*
                    캡처 자리를 두지 않는다. 넣을 이미지가 없어 빈 상자 셋이 화면 높이의 3분의 1을
                    먹고, 그만큼 스크롤이 생겼다. 순서는 글자로도 충분히 전해진다.
                  */}
                  <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                    {[
                      '설정 → 기타설정 → 서비스 연동',
                      '[서비스 코드로 연결] 누르기',
                      '서비스 코드 입력 후 매장 확인'
                    ].map((t, k) => (
                      <span key={t} style={{ display: 'flex', alignItems: 'center', gap: 9 }}>
                        <span style={{
                          width: 19, height: 19, flex: '0 0 auto', borderRadius: 10, background: 'var(--ink-900)',
                          display: 'flex', alignItems: 'center', justifyContent: 'center',
                          font: 'var(--fw-bold) 11px/1 var(--font-num)', color: 'var(--white)'
                        }}>{k + 1}</span>
                        <span style={{ font: 'var(--fw-regular) 14px/1.5 var(--font-ui)', color: 'var(--text-body)' }}>{t}</span>
                      </span>
                    ))}
                  </div>
                  {live && seedStore && pos.ready && !['done', 'unavailable'].includes(posLink?.status) ? (
                    <button type="button" style={authQuiet(posLink?.status === 'running')} disabled={posLink?.status === 'running'} onClick={() => void connectDemoPos()}>
                      {posLink?.status === 'running' ? 'POS 매출을 가져오는 중…' : 'POS 연결'}
                    </button>
                  ) : null}
                  {posLink?.status === 'done' ? <span role="status">POS 연결 완료 · {posLink.count.toLocaleString('ko-KR')}건</span> : null}
                  {posLink?.status === 'error' ? <span role="alert">{posLink.message}</span> : null}
                  {posLink?.status === 'unavailable' ? <span role="status">이 가게는 POS를 바로 연결할 수 없어요. POS 표준 CSV 파일로 가져와 주세요.</span> : null}
                  <button type="button" style={authQuiet(false)} onClick={() => setShowPosFallback(true)}>POS 표준 CSV 파일로 가져오기</button>
                  {/*
                    모달로 띄운다. 이 화면 안에서 펼치면 코드 안내·캡처·업로드가 한 화면에 쌓여
                    스크롤이 길어지고, 지금 할 일이 무엇인지 흐려진다.
                  */}
                  {showPosFallback ? (
                    <DS.Modal width={520} title="POS 표준 CSV 파일로 가져오기" onClose={() => setShowPosFallback(false)}>
                      <span style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
                        {importUpload({ importer: pos, inputLabel: 'POS 표준 CSV 파일 선택', accept: '.csv', hint: 'POS 표준 CSV만 지원 · UTF-8 · 최대 20 MiB', empty: '파일을 올리지 않아도 기존 POS 연결 방법을 계속 확인할 수 있어요.', fileRef: posFileRef, drop: posDrop, setDrop: setPosDrop, inModal: true })}
                        {/*
                          저장은 여기서 끝낸다. 페이지의 주 버튼은 다음 단계로 넘기는 일만 하므로,
                          올린 파일을 실제로 보내는 동작에는 이 화면 안에 제 버튼이 있어야 한다.
                        */}
                        {pos.files.length ? (
                          <button type="button"
                            style={authPrimary(!pos.ready || posReading || pos.files.every(f => f.status === 'saved')
                              || pos.files.some(f => ['unsupported', 'choice', 'aborted'].includes(f.status)))}
                            disabled={!pos.ready || posReading || pos.files.every(f => f.status === 'saved')
                              || pos.files.some(f => ['unsupported', 'choice', 'aborted'].includes(f.status))}
                            onClick={() => pos.files.filter(f => ['selected', 'error'].includes(f.status)).forEach(f => pos.start(f.id))}>
                            {posReading ? '파일을 확인하고 저장하는 중…'
                              : pos.files.every(f => f.status === 'saved') ? '저장 완료'
                              : '올린 파일 저장하기'}
                          </button>
                        ) : null}
                        <span style={{
                          display: 'flex', flexDirection: 'column', gap: 6, padding: '14px 16px',
                          borderRadius: 12, background: 'var(--surface-sunken)',
                          font: '400 12px/1.6 var(--font-ui)', color: 'var(--text-muted)'
                        }}>
                          <span>필수 열: 영업일자·결제수단·총매출금액·주문건수</span>
                          <span>storeCode 열은 비워 주세요. 지금 고른 매장으로 저장돼요.</span>
                          <span>상품별 내역은 제공하지 않아요.</span>
                          <span>파일 저장은 외부 POS 연결과 현금흐름 분석 완료를 뜻하지 않아요.</span>
                        </span>
                      </span>
                    </DS.Modal>
                  ) : null}
                </div>
              ) : null}

              {/* MEMBER_01 — 이메일로 사용자 인증키 발급 */}
              {cur.finUser ? (
                <div style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
                  <span className="ag-gather" role="img" aria-label="흩어져 있던 계좌와 카드가 한 벌로 모이는 모습">
                    <span className="ag-gather-stage" aria-hidden="true">
                      {[
                        { x: '-136px', y: '-58px', z: '-180px', r: '-21deg', rest: '-15px', band: 'var(--ink-900)', delay: '0s' },
                        { x: '150px', y: '-24px', z: '-150px', r: '17deg', rest: '0px', band: 'var(--line-strong)', delay: '.18s' },
                        { x: '-34px', y: '104px', z: '-210px', r: '9deg', rest: '15px', band: 'var(--decision-dot)', delay: '.36s' },
                      ].map(c => (
                        <span key={c.x + c.y} className="ag-gather-card" style={{
                          '--ag-x': c.x, '--ag-y': c.y, '--ag-z': c.z, '--ag-r': c.r,
                          '--ag-rest': c.rest, '--ag-band': c.band, '--ag-delay': c.delay,
                        }} />
                      ))}
                    </span>
                  </span>
                  <span style={{
                    alignSelf: 'center', font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)'
                  }}>조회 전용 · 송금·출금 권한 없음</span>
                </div>
              ) : null}

              {/*
                개인정보 수집·이용 동의. 실제 마이데이터가 아니라 SSAFY 교육용 금융망에서
                가져오므로, 보내는 곳·항목·목적을 우리가 실제로 하는 것으로만 적는다.
                동의 기록은 서버에 남기지 않는다 — 화면 게이트다.
              */}
              {cur.consent ? (
                <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
                  <div style={{
                    display: 'flex', flexDirection: 'column', gap: 12, padding: '18px 20px',
                    border: '1.5px solid var(--ink-900)'
                  }}>
                    {[
                      ['정보를 보내는 곳', 'SSAFY 금융망 (교육용)'],
                      ['정보를 받는 곳', '앞서가게'],
                      ['가져오는 항목', '계좌 잔액·입출금 내역 · 보유 카드 목록·이용내역'],
                      ['쓰는 목적', '가게 현금흐름 정리와 앞으로의 계획 계산'],
                      ['보유 기간', '연결을 해제하면 지웁니다'],
                      ['이용 범위', '조회 전용 · 송금·출금 권한 없음'],
                    ].map(([k, v]) => (
                      <span key={k} style={{ display: 'flex', alignItems: 'baseline', gap: 10 }}>
                        <span style={{ width: 96, flex: '0 0 auto', font: 'var(--fw-regular) 12px/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>{k}</span>
                        <span style={{
                          flex: 1, minWidth: 0, font: 'var(--fw-bold) 14px/1.5 var(--font-num)',
                          color: 'var(--text-title)', wordBreak: 'keep-all'
                        }}>{v}</span>
                      </span>
                    ))}
                  </div>
                  <button type="button" onClick={() => consented ? setConsented(false) : setConsentOpen(true)} aria-pressed={consented} style={{
                    all: 'unset', cursor: 'pointer', boxSizing: 'border-box',
                    display: 'flex', alignItems: 'center', gap: 12, padding: '18px 2px',
                    borderTop: '1px solid var(--line)', borderBottom: '1px solid var(--line)',
                    opacity: consented ? 1 : 0.55, transition: 'opacity .16s'
                  }}>
                    {checkBox(consented)}
                    <span style={{ flex: 1, font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>
                      [필수] 개인정보 수집·이용 동의
                    </span>
                    <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.3 var(--font-ui)', color: 'var(--text-muted)' }}>
                      {consented ? '동의함' : '전문 보기 ›'}
                    </span>
                  </button>
                  {consented ? null : (
                    <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--warn-text)' }}>
                      동의해야 계좌와 카드를 불러올 수 있어요.
                    </span>
                  )}
                  {consentOpen ? (
                    <ConsentModal
                      onAgree={() => { setConsented(true); setConsentOpen(false); }}
                      onClose={() => setConsentOpen(false)}
                    />
                  ) : null}
                </div>
              ) : null}

              {/* DEMAND_DEPOSIT_04 — 불러온 계좌 목록에서 고르기 */}
              {/*
                카드를 잇는 동안도 BankAccounts 와 같은 덮개를 쓴다. 자동으로 잇든(계좌 단계)
                직접 고르든(카드 단계) 기다리는 일은 같다 — 한쪽은 덮개, 한쪽은 회색 버튼이면
                다른 일처럼 보인다. 덮개는 그대로 두고 문구만 바뀐다.
                마이페이지(manage)는 이미 모달 안이라 덮개를 겹치지 않는다.
              */}
              {live && cardBusy && !manage && cur.cardPick
                ? <Waiting label="카드 연결을 확인하고 있어요" tips={["카드 연결을 확인하고 있어요.", "거래 수집과 AI 분류는 마지막 분석하기에서 시작해요."]} /> : null}
              {cur.acctPick && live ? <BankAccounts deferCollection={!manage} reconnectSourceId={manage?.sourceId} collectingCards={!manage && cardBusy} onDone={connected => {
                setAccts(connected.map(a => ({ bank: a.bankName, no: a.accountNumberMasked, kind: '입출금', balance: String(a.balance), on: true, dataSourceId: a.dataSourceId, partial: a.partial, processedCount: a.processedCount })));
                /* 계좌 소유 확인이 끝난 뒤에야 카드를 잇는다 (FR-DATA-024). 어떤 카드를 이을지는 카드 단계에서 고른다. */
                setStep(step + 1);
              }} /> : null}
              {cur.acctPick && !live && fetching ? skeleton('사장님 명의 계좌를 불러오는 중', 4) : null}
              {cur.acctPick && !live && !fetching ? (
                <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
                  <span style={{
                    display: 'flex', alignItems: 'center', justifyContent: 'space-between',
                    font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)'
                  }}>
                    <span>조회된 계좌 {accts.length}개 · 선택 {picked.length}개</span>
                    <span style={{ font: 'var(--fw-regular) 11px/1 var(--font-ui)' }}>2026.08.28 14:04 조회</span>
                  </span>
                  <div style={{ display: 'flex', flexDirection: 'column' }}>
                    {accts.map((a2, k) => (
                      <button type="button" key={a2.bank + a2.no} onClick={() => toggleAcct(k)} style={{
                        all: 'unset', cursor: 'pointer', boxSizing: 'border-box',
                        display: 'flex', alignItems: 'center', gap: 12, padding: '20px 2px',
                        borderTop: '1px solid ' + (k ? 'var(--line-soft)' : 'var(--line)'),
                        opacity: a2.on ? 1 : 0.45, transition: 'opacity .16s'
                      }}>
                        {checkBox(a2.on)}
                        <span style={{ flex: 1, minWidth: 0, display: 'flex', alignItems: 'center', gap: 7 }}>
                          <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>
                            {a2.bank} {a2.no}
                          </span>
                          {kindTag(a2.kind)}
                        </span>
                        <span style={{
                          font: 'var(--fw-bold) 14px/1 var(--font-num)', whiteSpace: 'nowrap',
                          color: a2.balance.startsWith('-') ? 'var(--money-out)' : 'var(--text-body)',
                          fontVariantNumeric: 'tabular-nums'
                        }}>{a2.balance}원</span>
                      </button>
                    ))}
                    <span style={{ borderTop: '1px solid var(--line)' }} />
                  </div>
                  {picked.length ? null : (
                    <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--warn-text)' }}>
                      계좌를 하나 이상 켜주세요.
                    </span>
                  )}
                </div>
              ) : null}

              {/* 배달앱 정산 — 파일 업로드 */}
              {/* 시드 매장은 서버가 가진 정산 자료를 불러온다. 은행 수집 뒤라야 받으므로 여기서는 접수만 한다. */}
              {cur.upload && live && seedStore ? (
                <span style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                  <button type="button" style={authQuiet(settlementRequested || !delivery.ready)} disabled={settlementRequested || !delivery.ready} onClick={() => setSettlementRequested(true)}>
                    {settlementRequested ? '카드·배달 정산 불러오기 접수됨' : '카드·배달 정산 불러오기'}
                  </button>
                </span>
              ) : null}
              {cur.upload ? (
                importUpload({ importer: delivery, inputLabel: '배달 정산 파일 선택', accept: '.xlsx,.xls,.csv', hint: live && seedStore ? '' : '쿠팡이츠 XLSX 지원 · 배달의민족·요기요·CSV는 아직 지원하지 않아요', empty: '', fileRef: deliveryFileRef, drop: deliveryDrop, setDrop: setDeliveryDrop })
              ) : null}

              {/* CREDIT_CARD_07 — 내 카드 목록 */}
              {live && cur.acctPick && cardOrigin ? <p>{cardOrigin}</p> : null}
              {live && cardPartial ? <p role="status">{cardPartial}</p> : null}
              {cur.cardPick && fetching ? skeleton('보유 카드를 불러오는 중', 3) : null}
              {cur.cardPick && !fetching ? (
                <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
                  {live && cardOrigin ? <span>{cardOrigin}</span> : null}
                  <span style={{
                    display: 'flex', alignItems: 'center', justifyContent: 'space-between',
                    font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)'
                  }}>
                    <span>조회된 카드 {cards.length}장 · 선택 {pickedCards.length}장</span>
                    {live ? null : <span style={{ font: 'var(--fw-regular) 11px/1 var(--font-ui)' }}>2026.08.28 14:05 조회</span>}
                  </span>
                  <div style={{ display: 'flex', flexDirection: 'column' }}>
                    {/* 계좌 고르기와 같은 줄 모양이다 — 같은 일을 하는 자리가 다르게 생기면 다시 배워야 한다. */}
                    {cards.map((c2, k) => (
                      <label key={c2.issuer + c2.no} style={{
                        cursor: 'pointer', boxSizing: 'border-box',
                        display: 'flex', alignItems: 'center', gap: 12, padding: '20px 2px',
                        borderTop: '1px solid ' + (k ? 'var(--line-soft)' : 'var(--line)')
                      }}>
                        <input type="checkbox" aria-label={c2.issuer + ' ' + c2.no} checked={c2.on}
                          onChange={() => toggleCard(k)}
                          style={{ width: 18, height: 18, flexShrink: 0, accentColor: 'var(--brand)' }} />
                        <span style={{ flex: 1, minWidth: 0, font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>
                          {c2.issuer} {c2.no}
                        </span>
                      </label>
                    ))}
                    <span style={{ borderTop: '1px solid var(--line)' }} />
                  </div>
                  {live && !cards.length && !cardError ? <span role="status">{manage?.sourceId ? '재연결할 카드를 찾지 못했어요. 다시 조회하거나 마이페이지에서 대상을 확인해 주세요.' : '조회된 카드가 없어요. 카드 없이 계속할 수 있어요.'}{manage?.sourceId ? <button type="button" onClick={() => setCardReload(v => v + 1)}>카드 다시 조회</button> : null}</span> : null}
                  {live && cardError ? <span role="alert">{cardError} {!pickedCards.length ? <button type="button" onClick={() => setCardReload(v => v + 1)}>다시 시도</button> : null}</span> : null}
                </div>
              ) : null}

              {!(live && cur.acctPick) ? <button type="button"
                style={authPrimary(fetching || cardBusy || reading || (manage && cur.cardPick && !pickedCards.length) || (cur.acctPick && !picked.length) || (cur.consent && !consented)
                  || (cur.upload && files.length > 0 && (!delivery.ready || files.some(f => ['unsupported', 'choice', 'aborted'].includes(f.status)))))}
                disabled={fetching || cardBusy || reading || (manage && cur.cardPick && !pickedCards.length) || (cur.acctPick && !picked.length) || (cur.consent && !consented)
                  || (cur.upload && files.length > 0 && (!delivery.ready || files.some(f => ['unsupported', 'choice', 'aborted'].includes(f.status))))}
                onClick={() => {
                  if (fetching) return;
                  if ((cur.acctPick && !picked.length) || (cur.consent && !consented)) return;
                  if (live && cur.cardPick && pickedCards.length) { void connectPickedCard(); return; }
                  if (cur.upload && files.some(f => f.status !== 'saved')) {
                    files.filter(f => ['selected', 'error'].includes(f.status)).forEach(f => delivery.start(f.id));
                    return;
                  }
                  go();
                }}>{fetching ? '불러오는 중…'
                  : cardBusy ? (manage ? '카드 연결을 확인하는 중…' : '카드 연결을 확인하는 중…')
                  : cur.cardPick && Object.values(cardIntent.current).some(i => i.retrySync) ? '카드 연결 다시 시도'
                  : reading ? '파일을 확인하고 저장하는 중…'
                  : cur.cardPick && !pickedCards.length ? (manage ? '연결할 카드를 선택해 주세요' : '카드 없이 넘어가기')
                  : cur.upload && !files.length && settlementRequested ? '정산 불러오기로 계속하기'
                  : cur.upload && !files.length ? '배달 정산 없이 넘어가기'
                  : cur.upload && files.every(f => f.status === 'saved') ? '저장한 파일로 계속하기'
                  : cur.upload ? '파일 확인하고 저장하기'
                  : cur.cta}</button> : null}
              {/*
                지나온 단계를 한 줄로 늘어놓던 자리. 걸음마다 길어져 마지막에는 여섯 토막이
                됐는데, 상단 진행바가 이미 어디까지 왔는지 보여준다. 같은 말을 두 번 하지 않는다.
              */}
              {manage ? <button type="button" style={authQuiet(false)} onClick={manage.onClose}>마이페이지로 돌아가기</button> : null}
              {!manage && step > 0 ? (
                <AuthBackLink onClick={() => setStep(step - 1)}>‹ 이전 단계</AuthBackLink>
              ) : null}
            </div>
          ) : (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 18, animation: 'lfRise .34s cubic-bezier(.2,.8,.2,1) both' }}>
              <div style={{ display: 'flex', flexDirection: 'column', gap: 7, paddingBottom: 8 }}>
                <span style={{ font: '700 22px/1.4 var(--font-ui)', color: 'var(--text-title)', letterSpacing: '-.01em' }}>연결할 항목을 확인해 주세요</span>
                <span style={{ font: '400 14px/1.7 var(--font-ui)', color: 'var(--text-muted)' }}>
                  {live ? '연결한 자료를 확인해 주세요. 분석하기를 누르면 거래 수집부터 AI 분류·분석까지 한 번에 진행해요.' : '실제 연결 시 제공되는 과거 자료를 최대 3년까지 불러와요. 지금은 선택한 항목과 분석 과정을 미리 볼 수 있어요.'}
                </span>
                {/* 무엇을 했는지 한 줄로 먼저 말한다 — 네 줄을 다 읽어야 알 수 있으면 요약이 아니다. */}
                <span style={{ font: 'var(--fw-bold) 14px/1.6 var(--font-ui)', color: 'var(--text-title)' }}>
                  4개 중 {connectedCount}개 연결{connectedCount < 4 ? ' · 건너뜀 ' + (4 - connectedCount) + '개' : ''}
                </span>
              </div>
              <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
                {summaryRows.map(([t, v, note, included]) => (
                  <div key={t} style={{
                    display: 'flex', alignItems: 'center', gap: 12, padding: '15px 17px',
                    border: '1px solid var(--line)', borderRadius: 'var(--radius-md)'
                  }}>
                    <span style={{
                      width: 18, height: 18, flex: '0 0 auto', borderRadius: 9, background: included ? 'var(--decision-dot)' : 'var(--text-muted)',
                      color: 'var(--white)', display: 'flex', alignItems: 'center', justifyContent: 'center',
                      font: 'var(--fw-bold) 10px/1 var(--font-ui)'
                    }}>{included ? '✓' : '−'}</span>
                    <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 2 }}>
                      <span style={{ font: 'var(--fw-bold) 14px/1.4 var(--font-ui)', color: 'var(--text-title)' }}>{t}</span>
                      <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>{note}</span>
                    </span>
                    <span title={String(v)} style={{ minWidth: 0, maxWidth: 220, overflow: 'hidden', textOverflow: 'ellipsis', font: 'var(--fw-bold) 14px/1.4 var(--font-num)', color: 'var(--text-body)', whiteSpace: 'nowrap' }}>{v}</span>
                  </div>
                ))}
              </div>
              <button type="button" style={authPrimary(false)} onClick={() => onNext({ accts, cards, files, businessId, posLink: posLink?.status === 'done' ? posLink : null, settlementRequested, storeId: delivery.scope?.storeId })}>{live ? '분석하기' : '분석 화면 미리보기'}</button>
              <AuthBackLink onClick={() => setStep(0)}>연결 대상 수정</AuthBackLink>
            </div>
          )}

        </div>
        </span>
      </prototypeWindow.Page>
    );
  };

  prototypeWindow.SyncScreen = function SyncScreen(props) {
    return (
      <prototypeWindow.Page align="center" justify="center" gap={0} header={<prototypeWindow.OnboardHeader />}>
        {props.live ? <TwinAnalysis startFor={props.startFor} onDone={props.onDone} onConnections={props.onConnections} onReview={props.onReview} /> : <SyncStatus {...props} />}
      </prototypeWindow.Page>
    );
  };

  prototypeWindow.Pie = function Pie({ parts, size = 190 }) {
    let acc = 0;
    const stops = parts.map(p => {
      const from = acc; acc += p.pct;
      return p.color + ' ' + from + '% ' + acc + '%';
    }).join(', ');
    return <div style={{ width: size, height: size, borderRadius: '50%', background: 'conic-gradient(' + stops + ')' }} />;
  };

  prototypeWindow.Donut = function Donut({ parts, size = 150, thickness = 30, center, sub, centerColor }) {
    let acc = 0;
    const stops = parts.map(p => {
      const from = acc; acc += p.pct;
      return p.color + ' ' + from + '% ' + acc + '%';
    }).join(', ');
    return (
      <div style={{ width: size, height: size, borderRadius: '50%', background: 'conic-gradient(' + stops + ')', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
        <div style={{
          width: size - thickness * 2, height: size - thickness * 2, borderRadius: '50%', background: 'var(--white)',
          display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', gap: 2
        }}>
          <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.1 var(--font-num)', color: centerColor || 'var(--text-title)' }}>{center}</span>
          {sub ? <span style={{ font: 'var(--fw-regular) 10px/1 var(--font-ui)', color: centerColor || 'var(--text-muted)' }}>{sub}</span> : null}
        </div>
      </div>
    );
  };

  prototypeWindow.ClassifyModal = function ClassifyModal({ onClose, txn }) {
    const { Modal } = prototypeWindow.DS;
    const base = prototypeWindow.LF_DATA.classify;
    const c = { ...base, ...(txn && typeof txn === 'object' ? txn : null) };
    const isOut = !String(c.recent).trim().startsWith('+');
    const opts = isOut ? c.outOptions : c.inOptions;
    const [pick, setPick] = React.useState(opts[0][0]);
    const [custom, setCustom] = React.useState('');
    const own = pick === '직접 입력';
    return (
      <Modal width={620} onClose={onClose} title="거래 내역을 확인하고 분류해주세요"
        footer={<span style={{ display: 'flex', gap: 8, width: '100%' }}>
          <Button variant="secondary" size="lg" full onClick={onClose}>이번 거래만 변경</Button>
          <Button variant="primary" size="lg" full onClick={onClose}>모두 변경</Button>
        </span>}>
        <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          <span style={{ font: 'var(--fw-regular) var(--fs-sm)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
            정확한 분류는 더 정확한 분석과 미래 계획에 도움이 됩니다.
          </span>
          <></>
          <div style={{ width: '100%', display: 'flex', flexDirection: 'column', gap: 10 }}>
            <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>다음 거래처를 어떻게 분류할까요?</span>
            <div style={{
              display: 'flex', alignItems: 'center', gap: 10, padding: '12px 13px',
              border: '1px solid var(--line)', borderRadius: 'var(--radius-md)', background: 'var(--white)'
            }}>
              {prototypeWindow.pxIcon(isOut ? 'loan' : 'settlement')}
              <span style={{ flex: 1, minWidth: 0, font: 'var(--fw-bold) var(--fs-h4)/1.4 var(--font-ui)', color: 'var(--text-title)' }}>
                {c.merchant}<br /><span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>{c.sub}</span>
              </span>
              <span style={{ textAlign: 'right' }}>
                <span style={{ font: 'var(--fw-regular) 10px/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>가장 최근 거래<br /></span>
                <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.4 var(--font-num)', color: isOut ? 'var(--money-out)' : 'var(--money-in)' }}>{c.recent}</span>
                <span style={{ display: 'block', font: 'var(--fw-regular) 10px/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>{c.recentWhen}</span>
              </span>
            </div>
            <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>
              {isOut ? '나가는 돈 분류' : '들어오는 돈 분류'}
            </span>
            <div style={{ display: 'flex', gap: 8 }}>
              {opts.map(([label, icon]) => {
                const on = pick === label;
                return (
                  <button type="button" key={label} onClick={() => setPick(label)} style={{
                    all: 'unset', cursor: 'pointer', flex: 1, textAlign: 'center', padding: '10px 6px',
                    borderRadius: 'var(--radius-md)', background: on ? 'var(--blue-50)' : 'var(--white)',
                    border: (on ? 2 : 1) + 'px solid ' + (on ? 'var(--blue-500)' : 'var(--line)'),
                    display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 5,
                    font: 'var(--fw-bold) var(--fs-xs)/1.2 var(--font-ui)', color: on ? 'var(--blue-600)' : 'var(--text-body)'
                  }}>{prototypeWindow.pxIcon(icon, 14)}{label}</button>
                );
              })}
              <button type="button" onClick={() => setPick('직접 입력')} style={{
                all: 'unset', cursor: 'pointer', flex: 1, textAlign: 'center', padding: '10px 6px',
                borderRadius: 'var(--radius-md)', background: own ? 'var(--blue-50)' : 'var(--white)',
                border: (own ? 2 : 1) + 'px solid ' + (own ? 'var(--blue-500)' : 'var(--line)'),
                display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 5,
                font: 'var(--fw-bold) var(--fs-xs)/1.2 var(--font-ui)', color: own ? 'var(--blue-600)' : 'var(--text-body)'
              }}><span style={{ font: 'var(--fw-bold) 13px/1 var(--font-ui)' }}>+</span>직접 입력</button>
            </div>
            {own ? (
              <input type="text" value={custom} onChange={e => setCustom(e.target.value)}
                placeholder="예: 배달 수수료, 세무 기장료"
                style={{
                  all: 'unset', boxSizing: 'border-box', width: '100%', padding: '11px 2px',
                  borderBottom: '1.5px solid var(--ink-900)',
                  font: 'var(--fw-regular) var(--fs-body)/1.4 var(--font-ui)', color: 'var(--text-title)'
                }} />
            ) : null}
          </div>
        </div>
      </Modal>
    );
  };

  /* 13 분석 요약 · 14 거래 확인 — 두 화면으로 나눴습니다 */
  prototypeWindow.TwinReport = function TwinReport(props) {
    if (props.live && props.stage !== 'review') return <ConnectedTwinReport onReview={props.onReview} onSimulate={props.onSimulate} onDash={props.onDash} />;
    return <PreviewTwinReport {...props} />;
  };
  function PreviewTwinReport({ stage = 'summary', onDash, onReview, onBack, onClassify }) {
    const d = prototypeWindow.LF_DATA;
    const [open, setOpen] = React.useState(null);
    const unclassified = d.txnUnclassified.length;

    /* 처음 들어오면 숫자와 막대가 차오릅니다 */
    const [grow, setGrow] = React.useState(0);
    React.useEffect(() => {
      if (stage !== 'summary') return;
      let raf, t0;
      const dur = 1100;
      const tick = now => {
        if (!t0) t0 = now;
        const p = Math.min(1, (now - t0) / dur);
        setGrow(1 - Math.pow(1 - p, 3));
        if (p < 1) raf = requestAnimationFrame(tick);
      };
      raf = requestAnimationFrame(tick);
      return () => cancelAnimationFrame(raf);
    }, [stage]);
    const won = n => Math.round(n * grow).toLocaleString() + '원';

    const Head = ({ title, sub, right }) => (
      <div style={{ display: 'flex', alignItems: 'flex-end', gap: 12 }}>
        <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 5 }}>
          <span style={{ font: '700 24px/1.35 var(--font-ui)', color: 'var(--text-title)', letterSpacing: '-.01em' }}>{title}</span>
          {sub ? <span style={{ font: 'var(--fw-regular) var(--fs-sm)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>{sub}</span> : null}
        </span>
        {right}
      </div>
    );

    /* ── 13. 분석 요약 ── */
    if (stage === 'summary') {
      const max = Math.max(...d.txnCategories.map(x => x.pct));
      return (
        <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 30 }}>
          <Head title="가게 분석 결과 예시"
            sub="시연 데이터로 만든 최근 1년 요약이에요. 방금 선택한 계좌·카드·파일을 실제로 분석한 결과는 아니에요."
/>

          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: 0, borderTop: '1px solid var(--line)', borderBottom: '1px solid var(--line)' }}>
            {[
              ['월평균 들어오는 돈', won(15300000), 'in'],
              ['월평균 나가는 돈', won(8330000), 'out'],
              ['월평균 남는 돈', won(6970000), 'net']
            ].map(([k, v, tone], idx) => (
              <div key={k} style={{
                display: 'flex', flexDirection: 'column', gap: 6, padding: '20px 22px',
                borderLeft: idx ? '1px solid var(--line-soft)' : 'none'
              }}>
                <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>{k}</span>
                <span style={{
                  font: '700 26px/1.2 var(--font-num)', letterSpacing: '-.02em', fontVariantNumeric: 'tabular-nums',
                  color: tone === 'in' ? 'var(--money-in)' : tone === 'out' ? 'var(--money-out)' : 'var(--text-title)'
                }}>{v}</span>
              </div>
            ))}
          </div>

          <div style={{ display: 'grid', gridTemplateColumns: '1.4fr 1fr', gap: 40, alignItems: 'start' }}>
            <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
              <span style={{ display: 'flex', flexDirection: 'column', gap: 3 }}>
                <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>돈은 어디에 쓰이나요</span>
                <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>나가는 돈 8,330,000원을 카테고리로 나눈 월평균이에요.</span>
              </span>
              <div style={{ display: 'flex', alignItems: 'flex-end', gap: 14, height: 210, paddingTop: 4 }}>
                {d.txnCategories.map((c, k) => {
                  const g = Math.max(0, Math.min(1, grow * 1.15 - k * 0.03));
                  const h = Math.max(2, Math.round((c.pct / max) * 140 * g));
                  const lead = k === 0;
                  return (
                    <div key={c.label} style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 8 }}>
                      <span style={{ font: 'var(--fw-bold) 13px/1 var(--font-num)', color: lead ? 'var(--text-title)' : 'var(--text-muted)', fontVariantNumeric: 'tabular-nums' }}>{Math.round(c.pct * g)}%</span>
                      <span style={{ width: '100%', height: h, background: lead ? 'var(--ink-900)' : 'var(--ink-300)' }} />
                      <span style={{ font: 'var(--fw-bold) 12px/1.3 var(--font-ui)', color: 'var(--text-body)', whiteSpace: 'nowrap' }}>{c.label}</span>
                      <span style={{ font: 'var(--fw-regular) 11px/1.3 var(--font-num)', color: 'var(--text-muted)', whiteSpace: 'nowrap', fontVariantNumeric: 'tabular-nums' }}>
                        {(parseInt(c.amount.replace(/[^0-9]/g, ''), 10) / 10000).toLocaleString()}만
                      </span>
                    </div>
                  );
                })}
              </div>
            </div>

            <div style={{ display: 'flex', flexDirection: 'column', gap: 18 }}>
              <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                {[
                  ['가장 큰 지출', '식자재 3,200,000원', '매출의 20.9%'],
                  ['반복으로 잡힌 항목', '8개', '반복 거래 801건 중 798건'],
                  ['분석 기간', '최근 1년', '2024.09.01 ~ 2025.08.24']
                ].map(([k, v, note]) => (
                  <div key={k} style={{ display: 'flex', alignItems: 'baseline', gap: 10, padding: '10px 0', borderTop: '1px solid var(--line-soft)' }}>
                    <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 2 }}>
                      <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>{k}</span>
                      <span style={{ font: 'var(--fw-regular) 11px/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>{note}</span>
                    </span>
                    <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1 var(--font-num)', color: 'var(--text-title)', whiteSpace: 'nowrap' }}>{v}</span>
                  </div>
                ))}
              </div>

              <div style={{
                display: 'flex', flexDirection: 'column', gap: 12, padding: '18px 20px',
                border: '1px solid var(--line-strong)'
              }}>
                <span style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
                  <span style={{ display: 'flex', alignItems: 'center', gap: 7 }}>
                    <span style={{ width: 5, height: 5, borderRadius: 3, background: 'var(--brand)', flex: '0 0 auto' }} />
                    <span style={{ font: 'var(--fw-bold) var(--fs-body)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>확인할 거래 {unclassified}건</span>
                  </span>
                  <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
                    AI가 확신하지 못한 거래가 있어요. 지금 알려주면 예측이 더 정확해져요.
                  </span>
                </span>
                <Button variant="primary" size="lg" full trailing="›" onClick={onReview}>거래 확인하러 가기</Button>
              </div>
            </div>
          </div>
        </div>
      );
    }

    /* FE-006: 실제 문맥 없이는 예시 거래를 확정하지 않는다. */
    return <PrototypeRecurringReview onBack={onBack} onDash={onDash} />;
  };

})();

