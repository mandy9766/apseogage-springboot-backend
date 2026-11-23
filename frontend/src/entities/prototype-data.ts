// Generated from the supplied v7 prototype. Keep values unchanged for visual parity.
const prototypeWindow = window as unknown as Window & Record<string, any>

/* 지금 목표로 삼은 계획 — 이름과 카드 배치를 한 곳에서 */
prototypeWindow.ACTIVE_PLAN = '11월 채용 + 12월 장비 교체';
/* 연결한 매장 정보 — 화면마다 같은 값을 씁니다 */
prototypeWindow.SHOP = {
  name: '망원동 커피클럽', display: '커피클럽 망원', biz: '123-45-00000',
  owner: '김철수', tel: '02-337-1204',
  addr: '서울특별시 마포구 월드컵로19길 12 (망원동)',
  hours: '월–금 10:00–22:00 · 토·일 11:00–21:00',
  id: '42', branch: '연남점', branchAddr: '서울 마포구 연남로 45 · 카페',
  industry: 'CAFE' /* biz.md 업종 Enum — 업종 카드 필터 (FE-012) */
};
prototypeWindow.ACTIVE_PLAN_CARDS = [['직원 채용', 2, 3], ['장비 구매', 3, 4], ['가격 인상', 5, 6], ['광고비 집행', 6, 7]];
prototypeWindow.LF_DATA = {
  cards: {
    hire:       { id: 'hire',       category: 'decision', label: '직원 채용',   timelineLabel: '직원 1명 채용', amount: '+103만원', icon: 'hire',       month: 1,  row: 0 },
    machine:    { id: 'machine',    category: 'cost',     label: '머신 구매',   timelineLabel: '머신 구매',     amount: '-500만원', icon: 'machine',    month: 3,  row: 1 },
    ads:        { id: 'ads',        category: 'decision', label: '광고비 집행', timelineLabel: '광고비 집행',   amount: '+100만원', icon: 'ads',        month: 4,  row: 2 },
    loan:       { id: 'loan',       category: 'decision', label: '대출 상환',   timelineLabel: '대출 상환',     amount: '-300만원', icon: 'loan',       month: 7,  row: 2 },
    revenue:    { id: 'revenue',    category: 'shock',    label: '매출 -15%',   timelineLabel: '매출 -15%',     amount: '-15%',     icon: 'revenue',    month: 6,  row: 0 },
    settlement: { id: 'settlement', category: 'shock',    label: '정산 +3일',   timelineLabel: '정산 +3일',     amount: '+3일',     icon: 'settlement', month: 9,  row: 1 },
    shock:      { id: 'shock',      category: 'sudden',   label: '돌발 지출',   timelineLabel: '돌발 지출',     amount: '-100만원', icon: 'shock',      month: 11, row: 2 }
  },
  decisionIds: ['hire', 'machine', 'ads', 'loan'],
  cardLibrary: [
    { label: '직원 채용', amount: '월 -280만원', icon: 'hire', category: 'decision' },
    { label: '알바 채용', amount: '월 -120만원', icon: 'hire', category: 'decision' },
    { label: '장비 구매', amount: '-500만원', icon: 'machine', category: 'cost' },
    { label: '인테리어 공사', amount: '-800만원', icon: 'machine', category: 'cost' },
    { label: '광고비 집행', amount: '월 -100만원', icon: 'ads', category: 'decision' },
    { label: '배달앱 입점', amount: '수수료 12%', icon: 'ads', category: 'decision' },
    { label: '신메뉴 출시', amount: '+7% 예상', icon: 'ads', category: 'decision' },
    { label: '가격 인상', amount: '+5%', icon: 'revenue', category: 'decision' },
    { label: '영업시간 연장', amount: '월 -60만원', icon: 'hire', category: 'decision' },
    { label: '대출 상환', amount: '-300만원', icon: 'loan', category: 'decision' },
    { label: '신규 대출', amount: '+1,000만원', icon: 'loan', category: 'decision' },
    { label: '임대료 인상', amount: '월 -18만원', icon: 'loan', category: 'shock' },
    { label: '매출 감소', amount: '-15%', icon: 'revenue', category: 'shock' },
    { label: '정산 지연', amount: '+3일', icon: 'settlement', category: 'shock' },
    { label: '돌발 지출', amount: '-100만원', icon: 'shock', category: 'sudden' },
    { label: '휴업', amount: '2주', icon: 'shock', category: 'sudden' }
  ],
  shockIds: ['revenue', 'settlement', 'shock'],
  steps: ['미래 비교', '시나리오 편집', '시뮬레이션 결과'],
  stepCaptions: ['유형별 추천 미래를 비교하세요', '카드를 배치하고 고정하며 바로 예측을 확인하세요', '결과를 확인하고 인사이트를 얻으세요'],
  strategies: [
    { key: '안정형', icon: '🛡', subtitle: '위험 줄이기와 현금 흐름 안정에 집중',
      body: '고정비 관리를 우선시하고, 보수적인 투자로 안정적인 운영을 추구하는 전략입니다. 예상 외 변수에 강하고, 현금 흐름 악화를 최소화할 수 있어요.' },
    { key: '균형형', icon: '⚖', subtitle: '안정과 성장을 균형있게 추구',
      body: '고정비를 유지하면서 선별적으로 투자합니다. 성장 여력과 안정성을 함께 확보하고 싶을 때 선택하세요.' },
    { key: '성장형', icon: '📈', subtitle: '공격적 투자로 빠른 성장 추구',
      body: '매장 확장과 마케팅에 선제적으로 투자합니다. 가장 적은 잔액이 낮아질 수 있으므로 자금 여력이 있을 때 선택하세요.' }
  ],
  months: ['1월','2월','3월','4월','5월','6월','7월','8월','9월','10월','11월','12월'],
  baseline: [800000,-840000,-320000,120000,420000,0,230000,-150000,-420000,-650000,-1100000,-300000],
  plan:     [1200000,620000,880000,1150000,1380000,1050000,1350000,1020000,780000,320000,100000,900000],
  baselineM: [1000,900,550,300,50,-150,-350,-150,-420,-680,-920,-1120],
  planM:     [1000,1080,1110,1150,1120,1220,1140,1230,930,1010,770,620],
  insights: [
    { tone: 'danger', icon: '↓', text: '11월 장비 구매가 가장 적은 잔액 하락에 가장 큰 영향을 줘요.' },
    { tone: 'warn', icon: '!', text: '10월 채용은 유지 가능하지만 광고 집행 시점 조정이 필요해요.' },
    { tone: 'success', icon: '✓', text: '현재 계획 기준으로 2월에 현금 여유가 가장 낮습니다.' }
  ],
  gaps: [
    { month: '10월', delta: '+1,690만원', icon: 'loan', label: '대출 상환으로 이자 부담 감소', note: '(월 -60만원)' },
    { month: '11월', delta: '+1,690만원', icon: 'ads', label: '광고비 집행 효과로 매출 회복', note: '(월 +100만원)' },
    { month: '12월', delta: '+1,740만원', icon: 'revenue', label: '연말 보너스 효과로 매출 증가', note: '(월 +80만원)' },
    { month: '7월', delta: '+1,490만원', icon: 'hire', label: '직원 채용으로 운영 안정화', note: '(매출 유지 효과)' },
    { month: '5월', delta: '+1,070만원', icon: 'machine', label: '머신 구매 후 원가 절감', note: '(월 +50만원)' }
  ],
  assumptions: [
    { item: '직원 월비용', value: '280만원', src: '사용자 입력', note: '직원 1명 기준' },
    { item: '현재 잔액', value: '1,000만원', src: '금융 데이터', note: '시뮬레이션 시작 잔액' },
    { item: '12월 매출', value: '1,140만원', src: '기준 시나리오', note: '연말 보너스 효과 반영' }
  ],
  connections: [
    { key: 'pos', name: 'Toss Place POS', caption: '매출·주문·결제수단 데이터', detail: '망원동 커피클럽 · 단일 매장', state: 'done' },
    { key: 'bank', name: '사업계좌', caption: '잔액·거래내역·정산 입금', detail: '신한 110-***-****21', state: 'done' },
    { key: 'card', name: '사업용 카드 2장', caption: '결제 내역·주차별 청구서', detail: '신한 ****3391 · KB ****7742', state: 'done' },
    { key: 'loan', name: '대출', caption: '잔액·금리·월 상환액', detail: '운영자금 대출 1건 조회됨', state: 'active' }
  ],
  syncSteps: [
    { title: '주문·결제 내역 불러오기', caption: '토스 POS에서 1년치 주문을 100건씩 나눠 받아요', unit: '주문' },
    { title: '계좌 거래내역 불러오기', caption: '연결한 계좌의 입출금 내역과 오늘 잔액을 읽어요', unit: '거래' },
    { title: '카드 결제·청구 내역 불러오기', caption: '켜둔 카드의 결제 내역과 주차별 청구서를 받아와요', unit: '결제' },
    { title: '겹치는 거래 맞추기', caption: '카드 매출과 정산 입금이 두 번 세지지 않게 짝을 지어요', unit: '대사' },
    { title: '거래 분류하기', caption: '임대료 · 급여 · 식자재비 · 카드정산으로 나눠요', unit: '분류' },
    { title: '반복되는 흐름 찾기', caption: '매달 같은 날 같은 금액으로 오가는 돈을 찾아요', unit: '패턴' }
  ],
  syncLog: [
    { t: '거래 1,284건 수집', note: '2025.03.01 ~ 2025.08.24', state: 'done' },
    { t: '중복 거래 37건 제거', note: '겹쳐서 불러온 거래', state: 'done' },
    { t: '거래 분류 완료', note: '분류 안 된 거래 3건 · 확인 필요', state: 'done' },
    { t: '반복되는 돈 흐름 5건 찾음', note: '임대료 · 급여 · 대출 · 카드정산 · 공과금', state: 'active' },
    { t: '내 가게 사본 생성', note: '기준 시점 2025.08.24 14:03', state: 'todo' }
  ],
  patterns: [
    { icon: 'loan', label: '임대료', when: '매월 1일', amount: '-180만원' },
    { icon: 'hire', label: '직원 급여', when: '매월 25일', amount: '-250만원' },
    { icon: 'machine', label: '식자재비', when: '주 2회', amount: '-320만원' },
    { icon: 'loan', label: '대출 원리금', when: '매월 25일', amount: '-45만원' },
    { icon: 'settlement', label: '카드 정산', when: '영업일 2일 뒤', amount: '+1,100만원' }
  ],
  baseline30: [1000, 1042, 968, 912, 874, 806, 742, 688, 621, 574, 512, 468, 401, 352, 296, 241, 188, 132, 96, 54, 12, -38, -84, -31, 96, 168, 240, 312, 366, 420],
  savedScenarios: [
    { name: '가을 채용 계획', emoji: '🎃', type: '안정형', state: '안전', margin: '+620만원', note: '최근 재평가 2일 전' },
    { name: '겨울 확장안', emoji: '❄️', type: '성장형', state: '주의', margin: '+87만원', note: '남는 돈 391만 → 87만' },
    { name: '안정 운영안', emoji: '🌿', type: '안정형', state: '안전', margin: '+412만원', note: '최근 재평가 5일 전' }
  ],
  alerts: [
    { tone: 'danger', icon: '↓', title: '월요일 매출이 4주 평균보다 22.8% 낮아요', when: '오늘 09:12' },
    { tone: 'warn', icon: '!', title: '재료비 비중이 21.3%에서 27.7%로 올랐어요', when: '오늘 09:12' },
    { tone: 'info', icon: '⟳', title: '저장한 계획을 최신 거래로 다시 계산했어요', when: '어제 18:40' }
  ],
  aiExamples: [
    '10월쯤 직원 한 명 뽑고 머신도 올해 사고 싶어. 대출은 가능하면 안 받고 싶어',
    '주말 아르바이트생 한 명 고용하고 겨울에 인테리어도 하고 싶어',
    '광고비를 두 배로 올리면 언제까지 버틸 수 있을까?'
  ],
  aiRequest: '10월쯤 직원 한 명 뽑고 머신도 올해 사고 싶어. 대출은 가능하면 안 받고 싶어.',
  aiCards: [
    { id: 'hire', type: '직원 채용', title: '직원 1명 채용', icon: 'hire', category: 'decision',
      fields: [['인원', '1명', 'ok'], ['월 급여', '280만원', 'ok'], ['시작일', '9월 · 10월 · 11월', 'search']] },
    { id: 'machine', type: '장비 구매', title: '장비 구매', icon: 'machine', category: 'cost',
      fields: [['가격', '500만원', 'ok'], ['구매일', '10월 ~ 12월', 'search'], ['결제 방식', '일시불 · 6개월', 'search']] }
  ],
  aiAsk: { card: '직원 1명 채용', field: '월 급여', question: '월 급여는 얼마 정도로 생각하고 계세요?', hint: '주변 카페 평균은 월 280만원이에요', options: ['250만원', '280만원', '310만원'] },
  aiFixed: ['머신은 올해 안에 구매', '직원 채용은 미루지 않기'],
  aiSearchable: ['직원 채용 월 (9월 · 10월 · 11월)', '머신 구매 월 (10월 · 11월 · 12월)', '머신 분할 개월 (일시불 · 6개월)'],
  aiPreferences: ['신규 대출 최소화', '계획 지연 최소화', '남는 돈 최대화'],
  candidates: [
    { key: '안정형', mark: '🛡', label: '직원 11월 · 머신 12월 6개월 분할', gap: '없음', low: '+337만원', delay: '1개월', cost: '+18만원', state: 'ok',
      note: '현금을 가장 두텁게 남기는 배치예요. 대신 채용이 한 달 늦어져요.' },
    { key: '균형형', mark: '⚖', label: '직원 10월 · 머신 12월 6개월 분할', gap: '없음', low: '+142만원', delay: '없음', cost: '+18만원', state: 'best',
      note: '채용을 늦추지 않고도 현금이 깨지지 않는 배치예요.' },
    { key: '성장형', mark: '🚀', label: '직원 9월 · 머신 10월 일시불', gap: '-160만원', low: '-160만원', delay: '없음', cost: '없음', state: 'fail',
      note: '가장 빠르게 키우는 배치지만 2월에 현금이 깨져요.' }
  ],
  tradeoffs: {
    안정형: [
      { tone: 'success', icon: '✓', text: '1년 내내 잔액이 337만원 밑으로 안 내려가요.' },
      { tone: 'success', icon: '✓', text: '새 대출을 쓰지 않았어요.' },
      { tone: 'warn', icon: '!', text: '직원 채용이 11월로 한 달 밀려요. (사장님 1순위를 양보)' },
      { tone: 'info', icon: 'ⓘ', text: '머신 도입도 늦어져 원가 절감 시점이 두 달 밀려요.' }
    ],
    균형형: [
      { tone: 'success', icon: '✓', text: '채용 시점을 늦추지 않았어요. (사장님 1순위)' },
      { tone: 'success', icon: '✓', text: '새 대출을 쓰지 않았어요.' },
      { tone: 'warn', icon: '!', text: '머신을 6개월로 나눠 내며 이자 18만원이 더 들어요.' },
      { tone: 'info', icon: 'ⓘ', text: '가장 적은 잔액이 142만원까지 내려가 여유는 크지 않아요.' }
    ],
    성장형: [
      { tone: 'success', icon: '✓', text: '채용과 머신을 가장 빨리 진행해요.' },
      { tone: 'success', icon: '✓', text: '분할 이자가 없어 금융비용은 0원이에요.' },
      { tone: 'danger', icon: '↓', text: '2월에 현금이 160만원 부족해져요. 대출 없이는 못 버텨요.' },
      { tone: 'warn', icon: '!', text: '돌발 지출이 한 번 생기면 바로 흔들려요.' }
    ]
  },
  gapCause: [
    { label: '신규 직원 인건비', amount: '-280만원', icon: 'hire' },
    { label: '비수기 매출 감소', amount: '-175만원', icon: 'revenue' },
    { label: '장비 비용', amount: '-42만원', icon: 'machine' },
    { label: '2월 28일 카드 정산', amount: '+230만원', icon: 'settlement' }
  ],
  notifications: [
    { id: 'n1', sev: '중요', tone: 'danger', icon: '↓', title: '월요일 매출이 4주 평균보다 22.8% 낮아요',
      body: '최근 4주 월요일 평균 145만원 → 이번 월요일 112만원', when: '오늘 09:12', cat: '평소와 다름', read: false },
    { id: 'n2', sev: '중요', tone: 'warn', icon: '!', title: '재료비 비중이 21.3%에서 27.7%로 올랐어요',
      body: '매출 규모는 비슷한데 식자재 지출만 늘었어요', when: '오늘 09:12', cat: '평소와 다름', read: false },
    { id: 'n3', sev: '중요', tone: 'info', icon: '⟳', title: '저장한 계획을 최신 거래로 다시 계산했어요',
      body: '최근 매출·재료비 변화를 반영해 저장한 계획을 다시 계산했어요', when: '어제 18:40', cat: '계획 재평가', read: false },
    { id: 'n4', sev: '보통', tone: 'warn', icon: '⏱', title: '카드 정산이 하루 늦어졌어요',
      body: '예상 2일 뒤 → 실제 3일 뒤 · 132만원', when: '어제 11:05', cat: '정산 이상', read: true },
    { id: 'n5', sev: '참고', tone: 'info', icon: '🏠', title: '임대료가 180만원에서 198만원으로 바뀌었어요',
      body: '반복 고정비를 새 금액으로 갱신했어요 (+10%)', when: '8월 22일', cat: '고정비 변경', read: true }
  ],
  anomalyDetail: {
    title: '월요일 매출 급감',
    metric: '-22.8%',
    rows: [
      ['기준 평균', '4주 동일 요일', '145만원'],
      ['현재', '08.25 (월)', '112만원'],
      ['변화율', '변화율', '-22.8%'],
      ['판정', '위험 -25% / 경고 -15%', '중요'],
      ['확인 방식', '매출 급감 확인', 'v2']
    ],
    together: [
      { tone: 'warn', icon: '!', text: '같은 기간 재료비 비중도 21.3%에서 27.7%로 올랐어요.' },
      { tone: 'info', icon: 'ⓘ', text: '정산은 정상이에요. 현금 유입 지연이 원인은 아니에요.' }
    ],
    affected: [
      { name: '겨울 확장안', before: '+391만원', after: '+87만원', state: '주의' },
      { name: '가을 채용 계획', before: '+742만원', after: '+620만원', state: '안전' }
    ]
  },
  scenarios: [
    { name: '가을 채용 계획', date: '2025.05.10 14:35', type: '안정형', state: '안전', emoji: '🎃' },
    { name: '겨울 확장안', date: '2025.05.08 10:22', type: '성장형', state: '주의', emoji: '❄️' },
    { name: '안정 운영안', date: '2025.05.05 09:15', type: '안정형', state: '안전', emoji: '🌿' },
    { name: '기본 시나리오', date: '2025.05.01 16:40', type: '안정형', state: '안전', emoji: '☕' }
  ],
  txnCategories: [
    { label: '식자재',  pct: 38, amount: '3,200,000원', color: '#A9E0BC' },
    { label: '인건비',  pct: 30, amount: '2,500,000원', color: '#6FC391' },
    { label: '임대료',  pct: 22, amount: '1,800,000원', color: '#49A873' },
    { label: '대출상환', pct: 5,  amount: '450,000원',   color: '#2F8759' },
    { label: '공과금',  pct: 4,  amount: '380,000원',   color: '#1F6342' },
    { label: '기타',    pct: 1,  amount: '120,000원',   color: '#3B4652' }
  ],
  txnClassified: [
    { id: 't1', icon: 'settlement', label: '카드 매출 입금',  when: '영업일 2일 뒤', amount: '+1,100만원', src: 'POS+계좌', n: 246,
      rows: [['08.26', '신한카드 정산', '+412,000원'], ['08.25', '삼성카드 정산', '+318,500원'], ['08.24', 'KB카드 정산', '+287,000원']] },
    { id: 't2', icon: 'revenue',    label: '현금 매출',      when: '매일',        amount: '+120만원',  src: 'POS', n: 312,
      rows: [['08.27', '현금 주문 14건', '+96,000원'], ['08.26', '현금 주문 11건', '+72,500원'], ['08.25', '현금 주문 17건', '+118,000원']] },
    { id: 't3', icon: 'settlement', label: '배달앱 정산 입금', when: '매주 수요일',   amount: '+310만원',  src: 'POS+계좌', n: 52,
      rows: [['08.27', '배달의민족 정산', '+412,000원'], ['08.20', '배달의민족 정산', '+388,000원'], ['08.13', '쿠팡이츠 정산', '+204,000원']] },
    { id: 't4', icon: 'loan',       label: '임대료',        when: '매월 1일',     amount: '-180만원',  src: '계좌', n: 12,
      rows: [['08.01', '망원빌딩 자동이체', '-1,800,000원'], ['07.01', '망원빌딩 자동이체', '-1,800,000원'], ['06.01', '망원빌딩 자동이체', '-1,800,000원']] },
    { id: 't5', icon: 'hire',       label: '직원 급여',      when: '매월 25일',    amount: '-250만원',  src: '계좌', n: 24,
      rows: [['08.25', '박OO 급여', '-1,450,000원'], ['08.25', '이OO 급여', '-1,050,000원'], ['07.25', '박OO 급여', '-1,450,000원']] },
    { id: 't6', icon: 'machine',    label: '식자재 대금',     when: '주 2회',      amount: '-320만원',  src: '계좌', n: 104,
      rows: [['08.26', '커피원두 도매', '-480,000원'], ['08.23', '유제품 납품', '-215,000원'], ['08.19', '커피원두 도매', '-460,000원']] },
    { id: 't7', icon: 'loan',       label: '대출 원리금',     when: '매월 25일',    amount: '-45만원',   src: '계좌', n: 12,
      rows: [['08.25', '운영자금 대출 상환', '-450,000원'], ['07.25', '운영자금 대출 상환', '-450,000원'], ['06.25', '운영자금 대출 상환', '-450,000원']] },
    { id: 't8', icon: 'shock',      label: '공과금',        when: '매월 15일',    amount: '-38만원',   src: '계좌', n: 36,
      rows: [['08.15', '한국전력 요금', '-242,000원'], ['08.15', '상하수도 요금', '-64,000원'], ['08.15', '도시가스 요금', '-71,000원']] }
  ],
  txnUnclassified: [
    { id: 'u1', icon: 'hire',       label: '김철수 출금',  when: '매월 10일', amount: '-80만원', src: '계좌' },
    { id: 'u2', icon: 'shock',      label: '현금 출금',    when: '수시',      amount: '-35만원', src: '계좌' },
    { id: 'u3', icon: 'settlement', label: '기타 입금',    when: '수시',      amount: '+12만원', src: '계좌' }
  ],
  classify: {
    merchant: '㈜ABC', sub: '월 평균 -800만원 · 최근 6개월 12건',
    recent: '-800만원', recentWhen: '8/25 출금',
    outOptions: [['식자재', 'machine'], ['인건비', 'hire'], ['임대료', 'loan'], ['대출상환', 'loan'], ['공과금', 'shock']],
    inOptions: [['카드 매출', 'settlement'], ['현금 매출', 'revenue'], ['배달앱 정산', 'settlement'], ['지원금·환급', 'loan'], ['기타 입금', 'revenue']]
  },
  firstLabels: ['이번 달','1개월 후','2개월 후','3개월 후','4개월 후','5개월 후','6개월 후','7개월 후','8개월 후','9개월 후','10개월 후','11개월 후','12개월 후'],
  firstIn:  [1.2,1.3,1.1,1.2,1.3,1.2,1.4,1.2,1.1,1.3,1.2,1.3,1.2],
  firstOut: [-0.9,-0.9,-0.9,-0.9,-0.9,-0.9,-0.9,-0.9,-0.9,-0.9,-0.9,-0.9,-0.9],
  firstCum: [10.0,10.3,10.5,10.8,11.2,11.5,12.0,12.3,12.5,12.9,13.2,13.5,13.8],
  inflowParts: [
    { label: '평균 매출', amount: '800,000원', pct: 66.7, color: '#5CA972' },
    { label: '배달 정산 금액', amount: '400,000원', pct: 33.3, color: '#A9D8B8' }
  ],
  outflowParts: [
    { label: '재료비', amount: '-500,000원', pct: 55.6, color: '#DE5A52' },
    { label: '인건비', amount: '-300,000원', pct: 33.3, color: '#EE8C86' },
    { label: '고정비 등 기타 비용', amount: '-100,000원', pct: 11.1, color: '#F7C3BF' }
  ],
  outflowItems: [
    { label: '임대료', amount: '-1,800,000원' },
    { label: '알바비', amount: '-1,200,000원' },
    { label: '자재비', amount: '-3,200,000원' },
    { label: '공과금', amount: '-450,000원' }
  ],
  inflowItems: [
    { label: '평균 매출', amount: '+8,000,000원' },
    { label: '배달 정산 금액', amount: '+4,000,000원' }
  ],
  planPresets: {
    A: { hire: 1,  machine: 3,  ads: 4, loan: 7,  revenue: 6, settlement: 9,  shock: 11 },
    B: { hire: 2,  machine: 5,  ads: 6, loan: 8,  revenue: 6, settlement: 10, shock: 11 },
    C: { hire: 3,  machine: 8,  ads: 5, loan: 9,  revenue: 6, settlement: 9,  shock: 12 },
    D: { hire: 4,  machine: 10, ads: 7, loan: 10, revenue: 6, settlement: 9,  shock: 12 }
  },
  strategyPresets: {
    안정형: { hire: 3,  machine: 9,  ads: 6, loan: 8,  revenue: 6, settlement: 9, shock: 12 },
    균형형: { hire: 2,  machine: 6,  ads: 5, loan: 7,  revenue: 6, settlement: 9, shock: 11 },
    성장형: { hire: 1,  machine: 2,  ads: 3, loan: 6,  revenue: 6, settlement: 9, shock: 10 }
  },
};


export {}
