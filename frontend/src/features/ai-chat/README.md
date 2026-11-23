# AI 질의 공개 연결

S15P21A308-310·393·394 / FE-024, 통합 359 / FE-018-2.

공통 인증 클라이언트로 선택 사업장/대표 매장의 AI-14를 읽고 AI-11 동기 JSON으로 질문한다.
history는 최근 10turn/4,000자, 질문은 1,000자 이내다. 화면 세션 메모리만 사용하고 사용자/사업장
변경·새 대화·화면 이탈·로그아웃에서 응답과 이전 대화를 폐기한다.

VERIFIED 답변만 본문으로 표시한다. UNAVAILABLE/DISCARDED, 서버 수치·출처·한계·후속 질문·
HTTP 오류는 의미를 보존한다. 문맥 충돌은 기준 재조회 후 명시적 재전송으로 처리한다.
외부 근거의 metadata/reference 계약(446), 실제 계획 선택과 scenarioVersion 검증이 갖춰지기 전
해당 기능은 이유와 함께 비활성이다. 내부 API, 데모 응답, 서버 대화 저장은 사용하지 않는다.

실제 서비스 및 브라우저 검증 범위는 `docs/reviews/2026-09-16-frontend-public-api-integration-verification.md`를 따른다.
