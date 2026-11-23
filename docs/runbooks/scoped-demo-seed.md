# 테스트 가게에만 시드 연결 적용

승인 범위: 로컬카페 역삼점, business 4 / store 3. 다른 가게와 실제 금융망 설정은 유지한다.

Financial API와 Batch가 같은 읽기 전용 시드 디렉터리를 사용해야 한다. 기본은 비활성이며, 누락되거나 해시 검증에 실패한 설정으로는 시작하지 않는다.

환경 설정 예시:

```dotenv
DEMO_SEED_BUSINESS_IDS=4
DEMO_SEED_VERSION=2.2.20260925
DEMO_SEED_HOST_DIRECTORY=/home/ubuntu/demo-data/cafe-auto-20260925
DEMO_SEED_DIRECTORY=/opt/apseogage/demo-seed
```

이 날짜 버전의 식당 시드도 존재하므로 카페 generatorRuleVersion과 manifest hash를 확인한다. 저장소의 식당 폴더로 대체하지 않는다. 위 호스트 디렉터리는 별도 생성·검증한 카페 원장을 가리킨다.

1. 대상 가게 자료를 먼저 비공개 백업한다. 저장된 Twin·계획·알림은 유지한다.
2. Gateway·Financial API/Batch·Frontend 호환 버전을 배포한다.
3. 대상 가게 계좌 목록에서 MOCK 및 지정 버전을 확인한다. 다른 가게에는 이 출처가 반환되지 않아야 한다.
4. 기존 승인된 직접 적재 원장은 백업 후 중복 집계되지 않도록 정리하고, 계좌·카드·대출을 기존 연결/수집 API로 가져온다.
5. 같은 manifest의 POS_STANDARD 및 SEED_DOCUMENTED_V1 정산 자료를 가져온다.
6. 새 Twin의 기본 예상 월별 12개와 simulationReady=true를 확인하고, 카드 미리보기·결과까지 검증한다.

connection_status, simulationReady, 사용자 확인 플래그나 수집 작업 성공 결과를 SQL로 꾸며서 준비 상태를 통과시키지 않는다.

## 여러 시연 가게를 동시에 (사업장별 라우트)

위 네 값은 그대로 두고, 다른 시드가 필요한 사업장만 `DEMO_SEED_ROUTES` 에 더한다.
형식은 `사업장ID=버전@컨테이너 안 디렉터리` 이고 여러 개면 `;` 로 잇는다.

```dotenv
# 로컬카페(4)는 위 설정 그대로 카페 시드를 쓴다.
DEMO_SEED_ROUTES_HOST_DIRECTORY=/home/ubuntu/apseogage/infra/seed
DEMO_SEED_ROUTES=7=2.2.20260925@/opt/apseogage/demo-seed-routes/2.2.20260925;5=2.2.20260928@/opt/apseogage/demo-seed-routes/2.2.20260928
```

- 같은 사업장을 두 곳에 적으면 기동하지 않는다. 형식 오류·해시 불일치도 마찬가지다.
- 버전 이름이 같아도(카페·식당 `2.2.20260925`) 사업장마다 경로가 정해지므로 섞이지 않는다.
  시연 사업장을 라우트에서 빼지 않는다 — 빠진 MOCK 소스는 공통 어댑터(real)로 가서 수집이 거절된다.
- 자동 기본 예상은 Twin 생성일이 시드 기준일과 같을 때만 준비된다. 한 매장에 두 시드 버전을 연결하지 않는다.
- 값을 바꾼 뒤 Financial API·Batch 를 함께 재시작한다.
