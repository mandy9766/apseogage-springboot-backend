# 공개 API 프런트 연결 구현 계획

> 실행: 독립 파일 범위는 parallel agents, 통합·검증은 주 작업에서 수행한다. 각 구현은 실패하는 소비자 테스트 → 최소 연결 → 회귀 검증 순서다.

**Goal:** 이미 구현된 공개 API를 기존 화면에서 실제로 호출한다.
**Architecture:** 기존 공통 apiFetch, 인증 세션, 사업장 store, React Query를 재사용한다. Nginx/Gateway 단일 공개 진입·서비스 경계·원본 화면을 유지한다.
**Tech Stack:** React 18, TypeScript, React Query, Vitest/Testing Library, Vite.
**Spec:** `2026-09-16-frontend-public-api-integration.md`.

## 파일 소유와 실행

- [x] 챗봇: `frontend/src/features/ai-chat/**` 신규, `pages/ui/diagnostics.tsx`의 AiChat 구획만 변경. AI-14/AI-11 정확한 본문, 문맥 실패·재시도·상태·history 한도·scope 변경 테스트.
- [x] 진단/결과: `features/diagnostic-summary/**`, `features/result-comparison`의 실제 ID 설명 연결. `diagnostics.tsx`의 FirstDashboard 한 줄 진단만 변경. AI-15/06 상태와 실제 ID 없는 요청 금지, 응답 범위 검사.
- [x] 카드: `features/card-library/**`, `pages/ui/simulation.tsx`의 SimPick 목록 연결. 공개 nullable/기준 차이를 보존하고 필터/빈/실패/재시도 테스트. 공개 SCN 없는 상태에서 서버 저장을 가장하지 않는다.
- [x] 마이페이지: `features/business`의 최소 잔액 편집 기능, `pages/ui/diagnostics.tsx` MyPage, `PrototypeV7App.tsx`의 기존 생성 화면 이동. BIZ ETag·PATCH·0/빈 값·취소·충돌·사업장 변경 테스트.
- [x] 통합: 파일 소유별 변경을 검토하고 공통 범위 처리·generated schema와 충돌하지 않는지 확인한다.
- [x] 검증: `node node_modules/vitest/vitest.mjs run`, `node node_modules/typescript/bin/tsc -b`, lint/build를 실행한다. 실제 서비스 통신과 브라우저 상태를 별도 기록한다.
- [x] 문서: CURRENT_STATE/프런트 연결 계약에 연결 완료·런타임 미검증·선행 공백을 구분해 반영한다. Requirement/API 상태·Event/DB·고정 아키텍처를 임의 변경하지 않는다.

커밋·푸시·MR·Jira 상태 변경은 사용자 별도 요청 전 수행하지 않는다.
