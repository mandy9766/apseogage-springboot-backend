// @ts-nocheck -- mechanically preserved v7 screen behavior; typed at the app boundary.
/* eslint-disable */
import React from 'react'
import { A, DS, prototypeWindow } from '@/shared/lib/prototype-runtime'
const LFASSET = A;
(function () {
  const { Panel, Button, Badge, TipBox, InsightItem, StatCard, DataTable, Tabs, Input } = prototypeWindow.DS;
  const A = n => LFASSET(n);

  const Line = ({ children }) => (
    <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>{children}</span>
  );

  /* ── GAP-A. 요구사항 대조 체크리스트 ─────────────────────── */
  const GAP_DATA = [
    ['정의서에 있는데 화면이 없음', 'danger', [
      ['SCR 01', '로그인 3종(토스·카카오·이메일) 진입 화면', '프로토타입은 이메일 회원가입만 있음', 'FR-AUTH-001'],
      ['SCR 01', 'PortOne 본인인증 + 계정 연결 동의 화면', 'CI 일치·사용자 동의 절차, 실패/취소 안내 없음', 'FR-AUTH-007~010 · E2E-11'],
      ['SCR 01', '사업장 생성(가게명·업종)과 최소 유지 희망 잔액 설정', '온보딩 어디에도 입력 단계가 없음', 'FR-AUTH-004 · 006'],
      ['SCR 09', '탐색 진행 화면 (후보 수·진행 단계·실패)', '미래 비교로 바로 넘어감', 'FR-JOB-003~005 · FR-OPT-002'],
      ['SCR 13', '저장된 미래 목록 (복제·삭제·활성 1개·보관)', '저장 모달만 있고 목록 화면이 없음', 'FR-RES-005~008 · 016'],
      ['SCR 16', '연결된 로그인 수단 조회·해제', '마이페이지에 로그인 수단 영역 없음', 'FR-AUTH-011'],
      ['SCR 02', '카드·배달 정산 엑셀 업로드와 행 단위 검증 결과', '가게 연결에 파일 업로드 경로가 없음', 'FR-DATA-008~010'],
      ['—', '백테스트 결과(9개월 학습·3개월 검증, MAE·WAPE)', '표시할 화면이 정해지지 않음', 'FR-BT-004~006 · E2E-10']
    ]],
    ['화면은 있는데 정의서 내용이 빠짐', 'warn', [
      ['SCR 11', 'WHEN / HOW MUCH / WHY / WHAT IF 4구분 표기', '결과가 구분 없이 섞여 있음', 'FR-RES-001'],
      ['SCR 11', '‘부족’이 Cash Gap인지 최소 유지 잔액 위반인지 구분', '양수 잔액을 부족으로 보이게 할 위험', 'FR-RES-014 · BR-005/006'],
      ['SCR 11', '안전마진 · 최대 부족액 · 회복 시점 지표', '지표 이름과 계산 기준이 화면에 없음', 'FR-SIM-008~010'],
      ['SCR 11', 'Preview와 최종 결과 구분 배지', '편집기 미리보기와 결과가 같은 톤', 'FR-SIM-016 · BR-016'],
      ['SCR 12', 'Twin 버전 · 엔진 버전 · 데이터 기준 시점', '근거 추적 정보가 없음', 'FR-SIM-018 · FR-AI-014'],
      ['SCR 05', '실제 / 예정 / 추정 / 사용자 가정 4출처 범례', '색만으로 구분, 텍스트·아이콘 병행 필요', 'FR-TWIN-011 · NFR-023'],
      ['SCR 05', '데이터 부족 시 신뢰 수준 · 부족 범위 표시', '3개월 미만 자료에서도 확정 표현', 'FR-TWIN-008'],
      ['SCR 04', '정산 예정 ↔ 실제 입금 대사, 미대사 상태', '중복 합산 방지 규칙이 화면에 안 보임', 'FR-REC-003~005 · BR-001~003'],
      ['SCR 06', '시나리오 초안 최대 6개 · 이름 변경 · 임시 저장', '편집기에 초안 개념 자체가 없음', 'FR-SCN-015/016'],
      ['SCR 06', '카드 잠금(잠금 해제 전 불변) 상태 안내', '‘고정’ 표현만 있고 규칙 설명 없음', 'FR-SCN-017 · BR-010'],
      ['SCR 10', '유효 후보 없음: 충돌 조건 + 최소 완화 조건', '‘불가’ 배지만 있고 이유·완화안 없음', 'FR-OPT-010 · E2E-05'],
      ['SCR 03', 'Job 실패 사유 · 재시도 · 새로고침 복원', '진행만 있고 실패 경로가 없음', 'FR-JOB-004/005 · E2E-09'],
      ['SCR 14', '중복 알림 억제 · 쿨다운 · 자동 재평가 동의 철회', '임계값 목록만 있음', 'FR-ALERT-005 · 007']
    ]],
    ['화면에는 있는데 정의서 근거가 약함', 'info', [
      ['05', '첫 대시보드가 별도 화면으로 존재', 'SCR-05의 온보딩 변형인지 정의 필요', '—'],
      ['04', '가게 등록 완료 리포트 + 분류 모달', 'SCR-04 자동 탐지 확인과 합칠지 결정 필요', '—'],
      ['전체', '마스코트 말풍선 코칭 카피', '제품 톤 요구사항이 정의서에 없음', '—'],
      ['13', '게임형 카드 타임라인(3행 배치)', 'SCR-06 표현 방식이 정의서에 없음', '—'],
      ['10', '‘18가지 미래’ 고정 문구', '후보 수는 탐색 상한 설정값에 따라 변함', 'FR-OPT-002'],
      ['10', '운영 유형 3종(안정형·균형형·성장형)', '정의서는 유형 명칭·개수를 정하지 않음', 'FR-SCN-018']
    ]]
  ];

  prototypeWindow.GapCheck = function GapCheck() {
    const [done, setDone] = React.useState({});
    const toggle = k => setDone(d => ({ ...d, [k]: !d[k] }));
    const all = GAP_DATA.reduce((n, g) => n + g[2].length, 0);
    const cnt = Object.values(done).filter(Boolean).length;
    return (
      <prototypeWindow.Page gap={16} bodyStyle={{ paddingTop: 24 }} header={<>
        <prototypeWindow.Wordmark size={26} />
        <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 2 }}>
            <p style={{ margin: 0, font: 'var(--fw-bold) var(--fs-h3)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>요구사항 정의서 대조 체크</p>
            <p style={{ margin: '6px 0 0', font: 'var(--fw-regular) var(--fs-xs)/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>
              요구사항 정의서 v1.1의 SCR-01~16과 현재 프로토타입 16개 화면을 1:1로 맞춰본 결과입니다. 항목을 눌러 확인 표시를 남겨주세요.
            </p>
          </span>
          <Badge tone="neutral">확인 {cnt} / {all}</Badge>
      </>}>

        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: 12, alignItems: 'start' }}>
          {GAP_DATA.map(([title, tone, rows]) => (
            <Panel key={title} title={title} subtitle={rows.length + '건'}
              actions={<Badge tone={tone} size="sm">{tone === 'danger' ? '화면 신설' : tone === 'warn' ? '내용 보강' : '정의 확인'}</Badge>}>
              <div style={{ display: 'flex', flexDirection: 'column', gap: 7 }}>
                {rows.map(([scr, name, note, ref]) => {
                  const key = title + name;
                  const on = !!done[key];
                  return (
                    <button type="button" key={key} onClick={() => toggle(key)} style={{
                      all: 'unset', cursor: 'pointer', display: 'flex', gap: 9, padding: '10px 11px',
                      borderRadius: 'var(--radius-md)', background: on ? 'var(--decision-bg)' : 'var(--white)',
                      border: '1px solid ' + (on ? 'var(--decision-line)' : 'var(--line)')
                    }}>
                      <span style={{
                        width: 17, height: 17, flex: '0 0 auto', marginTop: 1, borderRadius: 5,
                        display: 'flex', alignItems: 'center', justifyContent: 'center',
                        background: on ? 'var(--decision-dot)' : 'var(--white)',
                        border: '1px solid ' + (on ? 'var(--decision-dot)' : 'var(--line)'),
                        color: 'var(--white)', font: 'var(--fw-bold) 10px/1 var(--font-ui)'
                      }}>{on ? '✓' : ''}</span>
                      <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 3 }}>
                        <span style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
                          <Badge tone="neutral" size="sm">{scr}</Badge>
                          <span style={{ flex: 1, font: 'var(--fw-bold) var(--fs-sm)/1.4 var(--font-ui)', color: 'var(--text-title)', textDecoration: on ? 'line-through' : 'none' }}>{name}</span>
                        </span>
                        <Line>{note}</Line>
                        <span style={{ font: 'var(--fw-regular) 10px/1.4 var(--font-num)', color: 'var(--purple-600)' }}>{ref}</span>
                      </span>
                    </button>
                  );
                })}
              </div>
            </Panel>
          ))}
        </div>
        <TipBox tone="info">
          아래 세 화면은 ‘화면 신설’ 항목 중 골격이 필요한 것들을 먼저 만든 초안입니다. 나머지는 기존 화면을 한 페이지씩 다시 설정할 때 함께 채우겠습니다.
        </TipBox>
      </prototypeWindow.Page>
    );
  };

  /* ── GAP-B. SCR-01 보완: 로그인 · 본인인증 · 사업장 설정 ──── */
  prototypeWindow.GapAuth = function GapAuth() {
    const [tab, setTab] = React.useState('로그인');
    const [amount, setAmount] = React.useState('3,000,000');
    return (
      <prototypeWindow.Page gap={16} bodyStyle={{ paddingTop: 24 }} header={<>
        <prototypeWindow.Wordmark size={26} />
        <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 2 }}>
            <p style={{ margin: 0, font: 'var(--fw-bold) var(--fs-h3)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>SCR-01 로그인 · 계정 연결 · 가게 설정</p>
            <Line>정의서에는 있지만 프로토타입에 없던 세 단계를 한 화면 초안으로 모았습니다.</Line>
          </span>
          <Tabs tabs={['로그인', '본인인증·연결', '가게 설정']} value={tab} onChange={setTab} />
      </>}>

        <div style={{ display: 'flex', gap: 12, alignItems: 'flex-start' }}>
          <Panel style={{ width: 372, flex: '0 0 auto' }} title="1. 로그인 수단 선택" subtitle="세 방식 모두 같은 형식의 서비스 토큰을 발급받아요.">
            <div style={{ display: 'flex', flexDirection: 'column', gap: 9 }}>
              {[['토스로 계속하기', '토스 소셜 로그인', 'var(--blue-500)'], ['카카오로 계속하기', '카카오 소셜 로그인', '#FEE500'], ['이메일로 계속하기', '서비스 자체 회원가입·로그인', 'var(--white)']].map(([label, note, bg]) => (
                <div key={label} style={{
                  display: 'flex', alignItems: 'center', gap: 10, padding: '13px 14px', borderRadius: 'var(--radius-md)',
                  background: 'var(--white)', border: '1px solid var(--line)', boxShadow: 'var(--shadow-card)'
                }}>
                  <span style={{ width: 30, height: 30, borderRadius: 'var(--radius-pill)', background: bg, border: '1px solid var(--line)', flex: '0 0 auto' }} />
                  <span style={{ flex: 1, display: 'flex', flexDirection: 'column', gap: 2 }}>
                    <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.2 var(--font-ui)', color: 'var(--text-title)' }}>{label}</span>
                    <Line>{note}</Line>
                  </span>
                  <Badge tone="neutral" size="sm">Must</Badge>
                </div>
              ))}
              <TipBox tone="warn">제공자 한 곳이 실패해도 다른 로그인 수단은 그대로 쓸 수 있게 안내해야 해요. (오류 처리 표)</TipBox>
            </div>
          </Panel>

          <Panel style={{ flex: 1, minWidth: 0 }} title="2. 본인인증으로 기존 계정 연결" subtitle="PortOne 본인인증 결과가 서버에서 확인되고, CI가 같고, 사용자가 동의한 경우에만 연결해요.">
            <div style={{ display: 'flex', flexDirection: 'column', gap: 11 }}>
              <div style={{ display: 'grid', gridTemplateColumns: 'repeat(2, 1fr)', gap: 10 }}>
                <StatCard label="본인인증 상태" value="VERIFIED" caption="서버 조회 결과 확인" badge={<Badge tone="success" size="sm">성공</Badge>} />
                <StatCard label="CI 일치" value="일치" caption="보호된 비교값만 저장" />
                <StatCard label="연결 동의" value="필요" caption="사용자 동의 전 병합 없음" badge={<Badge tone="warn" size="sm">대기</Badge>} />
              </div>
              <DataTable
                columns={[{ key: 'p', label: '로그인 수단' }, { key: 'id', label: '식별자' }, { key: 's', label: '상태', align: 'right', strong: true }]}
                rows={[
                  { p: '이메일(LOCAL)', id: 'chulsoo.kim@example.com', s: '연결됨' },
                  { p: '카카오', id: 'kakao_8842****', s: '연결 대기' },
                  { p: '토스', id: '—', s: '미연결' }
                ]} />
              <div style={{ display: 'flex', gap: 8 }}>
                <Button variant="primary" size="lg" trailing="›">동의하고 계정 연결</Button>
                <Button variant="secondary" size="lg">따로 쓰기</Button>
              </div>
              <InsightItem tone="danger" icon="!">이메일·이름·전화번호가 같아도 자동으로 합치지 않아요. CI 불일치·취소·만료면 연결하지 않고 기존 로그인을 유지해요.</InsightItem>
            </div>
          </Panel>

          <Panel style={{ width: 300, flex: '0 0 auto' }} title="3. 가게 설정" subtitle="대표 가게 1곳과 지키고 싶은 최소 잔액을 정해요.">
            <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <Input label="가게 이름" placeholder="예: 로컬플로우 카페" value="철수네 카페" onChange={() => {}} />
              <Input label="업종" placeholder="카페 / 음식점" value="카페" onChange={() => {}} />
              <Input label="최소 유지 희망 잔액" value={amount} onChange={e => setAmount(e.target.value)} />
              <Line>이 값보다 잔액이 내려가면 ‘최소 유지 잔액 위반’으로 따로 알려드려요. Cash Gap(잔액 0원 미만)과는 다른 상태예요.</Line>
              <Button variant="primary" size="lg" full trailing="›">가게 만들고 데이터 연결하기</Button>
              <TipBox tone="info">MVP는 사용자당 대표 가게 1곳만 분석해요.</TipBox>
            </div>
          </Panel>
        </div>
      </prototypeWindow.Page>
    );
  };

  /* ── GAP-C. SCR-09 탐색 진행 ───────────────────────────── */
  prototypeWindow.GapSearch = function GapSearch() {
    const steps = [
      ['조건 정리', '고정 조건 3개 · 탐색 변수 2개 확정', 'done'],
      ['후보 만들기', '설정한 상한 안에서 후보 216개 생성', 'done'],
      ['현금흐름 계산', '후보별 30일 일 단위 + 12개월 월 단위 계산', 'active'],
      ['조건 검사', '잠근 조건 위반 후보 제거', 'todo'],
      ['대표 대안 고르기', '서로 다른 Trade-off 최대 3개 선택', 'todo']
    ];
    return (
      <prototypeWindow.Page gap={16} bodyStyle={{ paddingTop: 24 }} header={<>
        <prototypeWindow.Wordmark size={26} />
        <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 2 }}>
            <p style={{ margin: 0, font: 'var(--fw-bold) var(--fs-h3)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>SCR-09 미래를 찾고 있어요</p>
            <Line>계산은 시간이 걸려요. 이 화면을 닫거나 새로 고쳐도 진행 상태가 그대로 복원돼요.</Line>
          </span>
          <Badge tone="neutral">RUNNING</Badge>
          <Button variant="secondary" size="sm">탐색 취소</Button>
      </>}>

        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(4, 1fr)', gap: 12 }}>
          <StatCard label="만든 후보" value="216개" caption="탐색 상한 500개 안에서" />
          <StatCard label="계산 끝난 후보" value="138개" caption="전체의 64%" />
          <StatCard label="조건 통과" value="41개" caption="잠근 조건 위반 97개 제외" />
          <StatCard label="예상 남은 시간" value="약 6초" caption="1,000개 이하 목표 10초" />
        </div>

        <div style={{ display: 'flex', gap: 12, alignItems: 'flex-start' }}>
          <Panel style={{ flex: 1, minWidth: 0 }} title="진행 단계" subtitle="단계마다 처리한 수와 실패를 함께 보여드려요.">
            <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
              {steps.map(([t, c, st]) => (
                <div key={t} style={{
                  display: 'flex', alignItems: 'center', gap: 11, padding: '12px 13px', borderRadius: 'var(--radius-md)',
                  background: st === 'active' ? 'var(--purple-50)' : 'var(--white)',
                  border: '1px solid ' + (st === 'active' ? 'var(--purple-100)' : 'var(--line)')
                }}>
                  <span style={{
                    width: 22, height: 22, flex: '0 0 auto', borderRadius: 'var(--radius-pill)',
                    display: 'flex', alignItems: 'center', justifyContent: 'center',
                    background: st === 'done' ? 'var(--decision-dot)' : st === 'active' ? 'var(--purple-600)' : 'var(--ivory-100)',
                    border: '1px solid ' + (st === 'todo' ? 'var(--line)' : 'transparent'),
                    color: st === 'todo' ? 'var(--text-muted)' : 'var(--white)', font: 'var(--fw-bold) 11px/1 var(--font-ui)'
                  }}>{st === 'done' ? '✓' : st === 'active' ? '•' : ''}</span>
                  <span style={{ flex: 1, display: 'flex', flexDirection: 'column', gap: 2 }}>
                    <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.2 var(--font-ui)', color: 'var(--text-title)' }}>{t}</span>
                    <Line>{c}</Line>
                  </span>
                  <Badge tone={st === 'done' ? 'success' : st === 'active' ? 'info' : 'neutral'} size="sm">
                    {st === 'done' ? '완료' : st === 'active' ? '진행 중' : '대기'}
                  </Badge>
                </div>
              ))}
              <div style={{ height: 8, borderRadius: 4, background: 'var(--ivory-100)', border: '1px solid var(--line)', overflow: 'hidden' }}>
                <div style={{ width: '64%', height: '100%', background: 'var(--purple-600)' }} />
              </div>
            </div>
          </Panel>

          <Panel style={{ width: 330, flex: '0 0 auto' }} title="실패와 재시도" subtitle="실패해도 같은 계산이 두 번 반영되지 않아요.">
            <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
              <div style={{ padding: '12px 13px', borderRadius: 'var(--radius-md)', background: 'var(--danger-bg)', border: '1px solid var(--danger-line)', display: 'flex', flexDirection: 'column', gap: 6 }}>
                <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.4 var(--font-ui)', color: 'var(--money-out)' }}>후보 12개 계산 실패</span>
                <Line>오류 ID SIM-4471 · 실패 단계: 현금흐름 계산 · 재시도 가능</Line>
                <Button variant="secondary" size="sm">실패한 후보만 다시 계산</Button>
              </div>
              <DataTable
                columns={[{ key: 'k', label: '항목' }, { key: 'v', label: '값', align: 'right', strong: true }]}
                rows={[
                  { k: '작업 ID', v: 'job_20260828_0412' },
                  { k: '요청 ID', v: 'req_9f31c2' },
                  { k: '상태', v: 'RUNNING' },
                  { k: '사용한 Twin 버전', v: 'v14' },
                  { k: '엔진 버전', v: 'engine 1.3.0' }
                ]} />
              <TipBox tone="info">계산 중에 새 거래가 들어와도 시작할 때의 Twin 버전으로 끝내요. 끝난 뒤 최신 버전으로 다시 실행할지 물어볼게요.</TipBox>
            </div>
          </Panel>
        </div>
      </prototypeWindow.Page>
    );
  };

  /* ── GAP-D. SCR-13 저장된 미래 ─────────────────────────── */
  prototypeWindow.GapSaved = function GapSaved() {
    const [tab, setTab] = React.useState('전체');
    const rows = [
      { name: '겨울 확장안', state: 'ACTIVE', low: '+620,000원', gap: '없음', margin: '-2,380,000원', saved: '2026.08.20', re: '오늘 09:12' },
      { name: '채용 먼저안', state: 'SAVED', low: '-1,240,000원', gap: '11.14', margin: '-4,240,000원', saved: '2026.08.18', re: '3일 전' },
      { name: '장비 미루기안', state: 'SAVED', low: '+180,000원', gap: '없음', margin: '-2,820,000원', saved: '2026.08.11', re: '3일 전' },
      { name: '광고 확대안(초안)', state: 'DRAFT', low: '—', gap: '—', margin: '—', saved: '저장 안 됨', re: '—' },
      { name: '여름 성수기안', state: 'ARCHIVED', low: '+1,020,000원', gap: '없음', margin: '-1,980,000원', saved: '2026.06.30', re: '보관됨' }
    ];
    const tone = { ACTIVE: 'success', SAVED: 'info', DRAFT: 'neutral', ARCHIVED: 'neutral' };
    const list = tab === '전체' ? rows.filter(r => r.state !== 'ARCHIVED') : tab === '보관' ? rows.filter(r => r.state === 'ARCHIVED') : rows.filter(r => r.state === tab);
    return (
      <prototypeWindow.Page gap={16} bodyStyle={{ paddingTop: 24 }} header={<>
        <prototypeWindow.Wordmark size={26} />
        <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 2 }}>
            <p style={{ margin: 0, font: 'var(--fw-bold) var(--fs-h3)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>SCR-13 저장된 미래</p>
            <Line>저장한 미래를 모아두는 곳이에요. 목표로 삼을 미래는 한 번에 하나만 고를 수 있어요.</Line>
          </span>
          <Tabs tabs={['전체', 'ACTIVE', 'SAVED', 'DRAFT', '보관']} value={tab} onChange={setTab} />
      </>}>

        <div style={{ display: 'flex', gap: 12, alignItems: 'flex-start' }}>
          <Panel style={{ flex: 1, minWidth: 0 }} title="목록" subtitle={list.length + '개'} pad={false}>
            <DataTable
              columns={[
                { key: 'name', label: '이름' }, { key: 'st', label: '상태' },
                { key: 'low', label: '가장 적은 잔액', align: 'right', strong: true },
                { key: 'gap', label: '잔액 0원 미만' }, { key: 'margin', label: '안전마진', align: 'right' },
                { key: 'saved', label: '저장일' }, { key: 're', label: '마지막 재평가' }
              ]}
              rows={list.map(r => ({
                name: r.name,
                st: <Badge tone={tone[r.state]} size="sm">{r.state}</Badge>,
                low: r.low, gap: r.gap, margin: r.margin, saved: r.saved, re: r.re
              }))} />
          </Panel>

          <Panel style={{ width: 340, flex: '0 0 auto' }} title="겨울 확장안" subtitle="지금 목표로 삼은 미래예요.">
            <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 8 }}>
                <StatCard label="상태" value="ACTIVE" caption="가게당 1개만" badge={<Badge tone="success" size="sm">목표</Badge>} />
                <StatCard label="재평가" value="오늘" caption="새 거래 반영됨" />
              </div>
              <div style={{ display: 'flex', flexDirection: 'column', gap: 7 }}>
                <Button variant="primary" size="lg" full trailing="›">최신 데이터로 다시 평가</Button>
                <div style={{ display: 'flex', gap: 7 }}>
                  <Button variant="secondary" full>복제</Button>
                  <Button variant="secondary" full>편집</Button>
                </div>
                <div style={{ display: 'flex', gap: 7 }}>
                  <Button variant="secondary" full>보관하기</Button>
                  <Button variant="secondary" full>삭제</Button>
                </div>
              </div>
              <InsightItem tone="info" icon="i">다른 미래를 목표로 고르면 지금 목표는 자동으로 해제돼요.</InsightItem>
              <DataTable
                columns={[{ key: 'k', label: '저장 당시 기록' }, { key: 'v', label: '값', align: 'right', strong: true }]}
                rows={[
                  { k: 'Twin 버전', v: 'v14' }, { k: '엔진 버전', v: 'engine 1.3.0' },
                  { k: '데이터 기준 시점', v: '2026.08.28 09:00' }, { k: '카드 수', v: '5개' }
                ]} />
              <TipBox tone="info">저장할 때의 데이터·조건·결과를 그대로 남겨둬서, 나중에도 왜 이렇게 나왔는지 다시 볼 수 있어요.</TipBox>
            </div>
          </Panel>
        </div>
      </prototypeWindow.Page>
    );
  };
})();



