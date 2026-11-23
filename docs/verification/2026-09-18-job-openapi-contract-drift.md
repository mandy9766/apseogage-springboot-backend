# Job OpenAPI 생성 파일 드리프트 수정

기준: Develop `90da2b86` 및 문서 커밋 `ede8c6d3`. 2026-09-18.

## 원인과 변경

[파이프라인 204207의 contract 작업 569400](https://lab.ssafy.com/s15-fintech-finance-sub1/S15P21A308/-/jobs/569400)은
최신 Gateway OpenAPI로 생성한 프런트 타입과 커밋된 파일의 설명 주석 두 곳이 달라 실패했다.
JOB-01 조회·JOB-03 재시도의 Simulation 지원 설명은 Gateway에 반영됐지만 생성 파일에 남지 않았다.

기존 `OpenApiSpecTest`로 명세를 새로 생성하고 `openapi-typescript 7.13.0`으로
`frontend/src/shared/api/schema.d.ts`를 재생성했다. 변경은 설명 두 줄뿐이며
경로·필드·타입·실행 코드·CI 설정·DB·이벤트·계산 규칙은 변경하지 않았다.

## 직접 실행한 검증

1. `:gateway-api:test --tests '*OpenApiSpecTest*' --offline --console=plain`: 통과.
   Windows 한글 경로의 클래스 로딩 문제를 피하도록 저장소 밖 기존 init script로 build 출력만 영문 임시 경로에 지정했다.
2. 같은 명세를 저장소 밖 임시 타입 파일로 생성 후 기존 파일과 `git diff --no-index` 비교:
   종료 코드 1, 원격 CI와 동일한 JOB-01·JOB-03 설명 두 곳 차이를 재현했다.
3. 저장소 생성 파일 재생성 후 같은 비교: 종료 코드 0, 차이 없음.
4. `tsc -b frontend`: 종료 코드 0.
5. `git diff --check`: 통과.

OpenAPI 생성 입력은 `backend/gateway-api/build/openapi.json`이며 생성 명령은
`openapi-typescript backend/gateway-api/build/openapi.json -o frontend/src/shared/api/schema.d.ts`다.
JSON·임시 기대 파일·빌드 산출물은 Git 변경에 포함하지 않는다.

원격 CI 재실행과 전체 서비스 테스트는 이번 검증에 포함하지 않는다.
현재 커밋된 이전 파일과의 diff는 수정 사항이므로 존재하며, **재생성 기대 결과와 수정 파일의 일치**를 검증했다.
커밋·푸시 후 실제 contract 성공은 별도로 확인해야 한다.
