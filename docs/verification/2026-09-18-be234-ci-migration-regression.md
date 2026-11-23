# S15P21A308-234 / BE-004 — CI 마이그레이션 회귀 수정

- 기준: Develop `7cdf19e9`, 2026-09-18.
- 작업 브랜치: `fix/be-business-credentials-ci-S15P21A308-234`.
- 실패 파이프라인: [#204722](https://lab.ssafy.com/s15-fintech-finance-sub1/S15P21A308/-/pipelines/204722).
- 실패 backend Job: [#571594](https://lab.ssafy.com/s15-fintech-finance-sub1/S15P21A308/-/jobs/571594).

## 원인과 수정

원격 Job에서 Financial 테스트 1,967건 중 `RecurringPatternStorageMigrationTest.appliesOnEmptyDatabase` 1건이 실패했다.
V27의 `financial.provider_business_identity` 추가로 Financial 테이블은 43개지만 해당 테스트는 42개를 기대했다.
별도 `FlywayMigrationTest`의 기대값은 이미 43개였으며, 이전 234 검증에서는 반복 거래 마이그레이션 테스트를 누락했다.

해당 기대값을 43개로 수정하고 V27 테이블을 설명에 추가했다. 테스트 이름도 실제 동작인 최신 마이그레이션 전체 적용으로 정정했다.
빈 DB 전체 적용·다른 서비스 스키마 격리 검증은 유지한다. 운영 코드·SQL·CI 설정·공개 계약·고정 아키텍처는 변경하지 않는다.

## 이번 실행 증거

환경: JDK 21, Docker Desktop Linux Engine, Testcontainers PostgreSQL 17.11.
Windows 한글 경로 대응 JVM 인코딩과 기존 UTF-8 컴파일 init script를 사용했다.

```text
:financial-service:test --tests '*RecurringPatternStorageMigrationTest.appliesOnEmptyDatabase'
수정 전: 1건 중 1건 실패, expected "42", actual "43" (exit 1)

:financial-service:test --tests '*RecurringPatternStorageMigrationTest*' --tests '*FlywayMigrationTest*'
수정 후: 59건 통과 (반복 거래 50 + Flyway 9), 실패·오류·skip 0 (exit 0)
```

전체 `:financial-service:test`도 완료했다: 291개 suite, 1,967건 통과, 실패·오류·skip 0 (exit 0, 6분 55초).
59건의 집중 검증은 전체 1,967건에 포함되므로 별도 신규 테스트 수로 합산하지 않는다.
JUnit XML 집계와 `git diff --check`로 결과·공백 오류 없음을 확인했다.

## 범위와 남은 확인

원격 CI는 아직 수정 전 커밋의 실패 기록이다. 수정 브랜치 발행 후 새 파이프라인 결과를 별도로 확인해야 한다.
다른 서비스와 프론트엔드는 이번 수정 대상이 아니며 이번에 다시 실행하지 않았다.
사용자 후속 요청으로 수정과 검증 문서를 함께 커밋·푸시한다. MR 생성·병합·배포는 수행하지 않는다.
