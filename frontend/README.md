# 앞서가게 Frontend

원본 프로토타입과 동일한 React 18.3.1, TypeScript, Vite 기반의 앞서가게 웹 애플리케이션이다.

계좌 연결의 기존 `live` 화면은 공개 Gateway의 DS-06 → DS-07 → DS-08 → DS-02/04 → SYNC-01을 사용한다.
1원 인증 시작은 사용자가 버튼을 누른 뒤에만 요청하며, 수집 Job의 성공·부분 수집을 확인해야 다음 단계로 진행한다.
기존 실패·해제 연결은 재인증하고, 대기 중 수집은 상태 조회로 복구한다. 계좌번호를 제공하지 않는 기존 연결은 직접 선택한다.
요청 결과가 불확실하면 같은 멱등 키로 재시도하며 컴포넌트 재진입까지 메모리에 진행 상태를 보존한다.
사업장 전환·로그아웃 때 진행 상태를 폐기한다. 인증번호·제공자 자격증명은 저장하지 않는다.
`live=false`는 기존 명시적 시연이며 실제 API 실패를 샘플 성공으로 바꾸지 않는다. 실제 외부 금융망 실행 검증은 별도다.

## 실행

Node.js 24를 사용한다.

```bash
npm ci
npm run dev
```

## 검증

```bash
npm run lint
npm run typecheck
npm run test
npm run build
```

## 구조

기능과 도메인에 관련 코드가 모이도록 Feature-Sliced Design을 경량 적용한다.

```text
src/
├─ app/                  # 앱 초기화, Provider, 프로토타입 컨트롤러, 전역 스타일·테스트 설정
│  ├─ providers/
│  ├─ prototype/
│  ├─ styles/
│  └─ test/
├─ pages/                # URL에 대응하는 화면
├─ features/             # 사용자 행동 단위 기능
├─ entities/             # 공유 비즈니스 개념
└─ shared/
   ├─ api/               # 공통 HTTP 클라이언트와 생성된 OpenAPI 타입
   ├─ lib/               # 목적별 순수 유틸리티
   └─ ui/                # 비즈니스 로직 없는 공통 UI
```

상세한 배치 및 의존성 규칙은 [`src/README.md`](src/README.md)를 따른다. 내부 경로는
`@/` 별칭을 사용하며, slice 외부에서는 각 폴더의 `index.ts` 공개 API를 통해 접근한다.

## 상태 관리

- 서버 상태·캐시: TanStack Query
- 여러 화면에서 공유하는 클라이언트 상태: Zustand
- 한 컴포넌트 안에서 끝나는 UI 상태: React 로컬 상태

서버 응답을 Zustand에 복제하지 않는다. API별 query key와 query function은 사용하는
도메인의 `api` 세그먼트에 함께 둔다.

## 스타일링

- 컴포넌트 스타일은 같은 폴더의 `*.module.css`에 둔다.
- 색상, 간격, 글꼴 같은 전역 디자인 토큰은 `app/styles`에서 CSS custom property로 관리한다.
- reset과 문서 기본값 외의 화면 스타일을 전역 CSS에 추가하지 않는다.
- Tailwind CSS는 사용하지 않는다.

## API 타입 생성

실행 중인 Gateway API에서 생성:

```bash
npm run api:types
```

Gateway가 생성한 OpenAPI 파일에서 생성:

```bash
npm run api:types:file
```

생성 결과는 `src/shared/api/schema.d.ts`이며 직접 수정하지 않는다.

## v7 프로토타입

오프라인 v7 프로토타입을 기준으로 TypeScript/React 모듈로 옮겼다. 원본의 시각 구성을
유지하되, 실제 기능으로 교체하는 구획의 샘플·미연동·오류 상태는 구분한다. 앱 컨트롤러는 `src/app/prototype`, 화면은
`src/pages/ui`, 목 데이터는 `src/entities`, 공통 UI와 런타임
호환 계층은 각각 `src/shared/ui`, `src/shared/lib`에 둔다. 원본 이미지와 글꼴은
`public/assets`에서 로컬로 제공한다.

원본 HTML에서 동일한 결과물을 다시 추출해야 할 때만 아래 명령을 사용한다.

```bash
node scripts/migrate-prototype-v7.mjs "<오프라인 프로토타입 HTML 경로>"
```

현재 산출물이 원본에서 추출될 내용과 완전히 같은지 확인:

```bash
node scripts/migrate-prototype-v7.mjs "<오프라인 프로토타입 HTML 경로>" --verify
```

생성된 프로토타입 모듈은 원본 동작 보존을 우선하는 호환 코드다. 기능을 변경할 때는
생성 스크립트와 테스트를 함께 수정하고, `npm run test`로 34개 화면 렌더링과 주요
화면 전환을 확인한다.

### 결과 리포트 · FE-014-1 / S15P21A308-342

- `sim-result`의 `SimReport`는 `features/result-comparison`의 공개 진입점을 사용한다.
- 현재 v7 진입은 `PrototypeResultReport`의 고정 샘플 미리보기다. 편집한 카드로 실행한 결과나 서버 조회 성공이 아니다.
- 실제 연결용 `ResultReport`에는 사업장·결과 식별 정보와 `ComparisonLoader`를 주입한다. SIM-02가 REVIEW이므로 HTTP 어댑터는 만들지 않았다. `ComparisonSnapshot`은 내부 표시 모델이며 API DTO가 아니다.
- 판정·잔액 세 장면·적합도·기여도와 FE-009 그래프/표는 같은 스냅샷을 사용한다. 로딩·없음·오류·재시도와 요청 변경 시 이전 응답 무시를 검증한다.
- FE-014-2/343의 원인·개선안·상세 근거는 원래 위치에서 미연동으로 표시한다. FE-015 최종 저장은 비활성 상태이며, 배치 다시 하기는 기존 편집 화면으로 이동한다.
- 재생성 시 `prototype-result-adapter.mjs`가 같은 교체를 적용하며 어댑터 테스트도 `npm run test`에 포함된다.
- 이번 실행에서는 다운로드 폴더의 HTML과 현재 생성 파일·글꼴이 일치하지 않아 전체 `--verify`가 실패했다. 임의 재생성하지 않았으며, 정확한 v7 원본 확보 후 다시 대조해야 한다. 상세 근거와 남은 검증은 [342 Spec](../docs/specs/2026-09-09-result-summary-fe014-1.md)에 기록한다.
