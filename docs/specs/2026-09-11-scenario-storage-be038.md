# S15P21A308-285 / BE-038 — 저장 시나리오와 버전 Snapshot

2026-09-11 · FR-RES-006·007·010·016, FR-SCN-020·030, BR-034.

## 승인한 범위

사용자는 기존 카드 저장을 재사용한 시나리오 조회·이름 변경·복제·삭제와 Snapshot 보존,
285 브랜치에 277 로컬 병합을 승인했다. Develop `cbc7fb1`과 277 `5f6a07f`의
병합 기준은 `cf3e946`이다. 기존 승인 worktree를 재사용하며 418 변경은 원래 폴더에 보존한다.

Simulation의 기존 scenario/card 저장 흐름을 확장한다. 새 서비스나 공개 진입점을 만들지 않는다.
미완성 DRAFT 생성·조회, 이름 변경의 버전 증가, SAVED/ACTIVE에서 독립 DRAFT 복제,
ACTIVE 삭제 차단, 사업장·매장 격리와 과거 입력 보존을 내부 application 계층에서 구현한다.
SAVED/ACTIVE/ARCHIVED 전환과 대표 계획 정책은 286 / BE-043 범위다.

## 저장과 동시성

- 생성은 호출자가 Auth에서 검증한 사용자·사업장·매장 scope와 같은 scope의 검증된 Twin
  내부 식별자를 받아 빈 DRAFT/버전 1을 만든다. 이 타입 자체는 인증·Twin 조회 증거가 아니다.
  공개 adapter가 준비되기 전에는 HTTP에 노출하지 않는다. 조회가 Job을 만들지 않는다.
- 이름은 공백 제거 후 Unicode 문자 1~40개다. 현재 DRAFT의 예상 버전이 일치할 때만 변경한다.
  기존 시나리오 행 잠금과 버전 복사·포인터 이동 트랜잭션을 재사용한다.
- 버전 입력에는 Twin 참조, 카드/효과/실행 월/허용 월, 운영 정책과 검색 제약을 보존한다.
  새 버전에는 당시 이름과 전망 기간도 보관한다. 기존 버전의 알 수 없는 이름/기간을
  현재 값이나 기본값으로 역추정하지 않는다. 신규 초안은 현행 12개월 전망을 사용한다.
- 복제는 원본을 잠그고 SAVED/ACTIVE의 현재 입력을 새 DRAFT 버전 1에 깊이 복사한다.
  Scenario/Card/Effect public ID는 새로 발급한다. 구형 NULL, 비활성 효과, 금액·분모·기간,
  정책과 제약은 그대로 보존한다. 평가·Run·Result·Job·알림은 복제하지 않는다.
- 복제된 검색 제약의 명시적인 `cardId`/`fixedCardIds`는 새 카드 ID로 연결한다. 설명 문자열이나
  알 수 없는 구형 필드는 임의 변경하지 않는다. 금액/비율 JSON 숫자의 정밀도를 보존한다.
- V11 이전 초안을 편집한 새 버전은 그 시점에 확인한 현재 이름을 기록한다. 이미 존재하던
  버전의 NULL과 미기록 전망 기간은 그대로 둔다.
- 삭제는 scenario.deleted_at으로 숨겨 원본 버전과 계산 결과의 참조를 보존한다.
  ACTIVE는 거절한다. 삭제된 계획은 목록·상세·카드 수정·계획 기반 AI 조회에서 찾을 수 없다.
  기존 결과 ID의 권한 있는 과거 결과 조회와 데이터 보존은 유지한다.
- 읽기는 일관된 DB Snapshot에서 수행한다. 목록은 사업장·매장 조건, 안정적 정렬과
  페이지/전체 개수를 사용하고 기본 목록에서 ARCHIVED와 삭제된 행을 제외한다.
- V1~V10은 유지하고 V11을 추가한다. 과거 행에는 새 메타데이터를 NULL로 둔다.

## 공개 API와 기존 화면

SCN-01~06은 현재 REVIEW다. Gateway에 해당 라우팅/Controller가 없으며 기존
simulation-history의 ManagementConnection은 실제 상세/ETag 및 전체 초안 복원을 요구한다.
AUTH-I01은 Develop에 READY 구현이 있으므로 과거의 ‘권한 계약 미작성’을 차단 근거로 쓰지 않는다.

공개 연결에는 SCN-02의 생성 멱등성·DRAFT 제한·검증된 Twin 선택, SCN-03의 전체 v6 입력
복원 및 ETag, SCN-06의 복제 생성 결과가 불명확할 때 재조회 계약 합의와 Gateway adapter가
남아 있다. 내부 식별자를 HTTP DTO로 보내거나 내부 서비스로 프론트가 직접 호출하지 않는다.
현재 작업에서 UI 또는 샘플 성공을 추가하지 않는다. READY 계약과 실제 공개 경로가 확인되면
기존 화면의 실제 연결도 같은 범위에서 수행한다. 내부 DB 검증을 HTTP 통합 완료로 보고하지 않는다.

## 검증과 문서

실제 폐기용 PostgreSQL에서 Migration 보존, 복제 후 카드 변경의 원본/과거 버전 독립성,
검색 제약·운영 정책·결과 참조 보존, Unicode 이름, 버전 충돌/동시 편집, 삭제 후 접근 차단,
실패 롤백, 목록의 scope/페이지를 검사한다. 이후 Simulation 회귀와 JAR 빌드를 실행한다.
ERD·schema ownership·scenario README·SCN 구현 상태·CURRENT_STATE를 맞춘다.
요구사항의 의미, 고정 아키텍처, Event 계약, UI는 변경하지 않는다.
새 기능 커밋·푸시·MR·Jira 상태 변경·공유 DB 적용은 이번 승인에 포함되지 않는다.

## 검증 기록

- V11 작성 전 새 필드가 없다는 Migration assertion 실패를 확인했다. 생성 서비스는 미구현
  상태의 assertion 실패를 확인한 뒤 실제 생성/조회로 통과시켰다.
- 복제·이름 변경·삭제·동시성 테스트의 미구현 실패를 확인하고 구현했다. 첫 결과 fixture는
  V1의 삭제된 public_job_id를 사용해 실패했으며 별도 현재 스키마 fixture로 수정했다.
- 독립 코드 리뷰에서 복제 정책이 원본 카드 ID를 유지하는 문제와 구형 DRAFT 편집의 새 버전에
  이름이 빠지는 문제를 찾았다. 두 회귀 테스트의 실제 실패 후 수정·통과를 확인했다.
  재검토에서 추가 결함은 발견되지 않았다. AI 계획/결과 Tool 삭제 차단과 기존 결과 ID의
  권한 있는 설명 조회 유지도 실제 PostgreSQL에서 검증했다.
- 최초 전체 실행은 845개 중 V10 전용 테스트 1개가 V11의 미적용 상태까지 validate하여
  실패했다. V10 전용 검증/재실행을 버전 10에 고정하고 V1→최신 전체 검증과 새 V11 검증을 유지했다.
- **최종 직접 실행: 2026-09-11 17:23 KST, 166 suites·845개 테스트, 실패/오류/생략 0,
  JAR 빌드 성공(1분 54초).** Java 21.0.12.1+1과 기존 UTF-8 compilation init script를 사용했다.

  ```text
  :simulation-service:test :simulation-service:bootJar --rerun-tasks --continue --console=plain
  -Dorg.gradle.jvmargs=-Xmx1g -Duser.timezone=Asia/Seoul -Dfile.encoding=MS949
  ```

  실제 wrapper 실행은 `gradle/wrapper/gradle-wrapper.jar`의 GradleWrapperMain으로 수행했다.
  deprecated API·JVM CDS 경고는 남아 있다. 테스트 PostgreSQL은 폐기용 컨테이너이며 공유 DB가 아니다.
- git diff --check 및 신규 파일 whitespace 검사를 통과했다. V1~V10·UI·고정 아키텍처·Event는
  변경하지 않았다. ERD/schema ownership/SCN/README/CURRENT_STATE와 BE-038 담당자·Sprint 표기를
  정렬했다. docs에 활성 Excel 파일은 없으며 요구사항 기능 문구는 바꾸지 않았다.
- 마무리 fetch의 Develop도 `cbc7fb1`이다. 공개 SCN/Gateway 경로는 여전히 준비되지 않아
  FE·실제 HTTP·브라우저 통합 검증은 미실행이다. 내부 저장 검증을 실제 API 완료로 계산하지 않는다.
- 원래 폴더의 418 변경 20개 파일은 기존 보존 기록과 SHA-256·HEAD·Git 상태가 같다.
  ai.zip도 보존했다. 승인한 로컬 병합 이외에 새 기능 커밋·푸시·MR·Jira 상태 변경은 수행하지 않았다.

## 2026-09-11 커밋·푸시 승인 후 재검증

사용자가 현재 S15P21A308-285 / BE-038 변경의 커밋·푸시를 별도로 승인했다.
위의 미커밋 표기는 구현 당시 기록이다. 발행 전 fetch한 Develop은 `cbc7fb1`이며
승인된 277 기반 병합과 함께 현재 브랜치에 포함돼 있어 추가 병합은 필요하지 않다.

- **직접 재실행: 2026-09-11 17:34 KST, 166 suites·845개 테스트, 실패/오류/생략 0,
  JAR 빌드 성공(1분 45초).** 위와 동일한 Java 21·wrapper·UTF-8 init script와
  `:simulation-service:test :simulation-service:bootJar --rerun-tasks --continue --console=plain`을 사용했다.
- 검토한 25개 변경 파일만 발행한다. 원래 폴더의 418 변경·ai.zip과 로컬 검증/MR 인계 파일은 제외한다.
- 공개 SCN/Gateway·FE 연결 및 실제 HTTP 검증은 미완료다. Draft MR 제목·본문을 준비하며
  실제 커밋·원격 SHA는 Git 이력과 저장소 밖 MR 인계 파일에 남긴다.
  MR 생성·병합, Jira 수동 상태 변경, 공유 DB 적용은 승인 범위에 포함하지 않는다.

## 2026-09-11 MR 충돌 해소

최초 푸시 `937449c` 이후 Develop이 `cbc7fb1`에서 `9bab663`으로 갱신됐다.
277·278·279와 AI 후속 수정이 병합됐으며 `git merge-tree`에서 충돌은
`docs/CURRENT_STATE.md` 상단 한 곳으로 재현됐다. 285·279·278 기록을 모두 보존한
해결본을 준비했으며 DB Migration·고정 아키텍처에 추가 변경은 없다.

- 실제 브랜치를 변경하기 전 별도 병합 후보 복사본에서 Java 21과 기존 UTF-8 compilation
  init script로 `:simulation-service:test :simulation-service:bootJar --rerun-tasks --continue
  --console=plain`을 직접 실행했다. **18:11 KST, 170 suites·907개 테스트,
  실패/오류/생략 0, BUILD SUCCESSFUL(2분 12초)**다. 기존 JVM/사용 중단 API 경고는 남는다.
- 사용자가 최신 Develop을 285에 로컬 병합하고 후속 커밋·푸시하는 것을 승인했다.
  승인 후 fetch에서도 source `937449c`와 Develop `9bab663`은 같았다. 실제 병합 결과와
  검증 후보의 Git blob을 비교해 코드·테스트·설정이 동일하며 문서 해결본도 같음을 확인했다.
  이후 변경은 이 검증 이력과 CURRENT_STATE 기록뿐이다. 승인 후 전체 테스트를 중복 실행하지 않았다.
- 최신 Develop의 자동 병합 변경은 그대로 재사용한다. 이번 해결로 공개 API·프론트 기능,
  Financial/Python 통합 검증, 공유 DB 적용을 완료한 것으로 처리하지 않는다.
  원격 MR 생성·병합이나 Jira 수동 상태 변경은 하지 않는다. 최종 커밋·원격 SHA는
  Git 이력과 저장소 밖 MR 인계 파일을 따른다.
