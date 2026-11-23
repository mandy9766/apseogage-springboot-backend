# 카페 24개월 Seed 시연

> 자동 기본 예상의 발표 준비·화면 순서는 [새 시연 시나리오](cafe-auto-baseline-demo.md)를 따른다.

> 2026-09-23 후속 안내: 아래는 기존 **2.0.0·명시 가정 확인 경로**의 절차다.
> 신규2.1.0/날짜별2.2 자동 기본 예상은 별도 [설계](../specs/2026-09-23-auto-baseline-demo-design.md)와
> [진행 중 검증·실행 명령](../verification/2026-09-23-auto-baseline-demo.md)을 따른다.
> 새 버전의 공개 정산 가져오기는 해시·사업장·원본 일치 검증이 있는 `SEED_DOCUMENTED_V1`으로
> 제한하며, 일반 JSON 업로드나 실제 제공자 대사 지원으로 확대 해석하지 않는다.
> 자동 경로는 아직 전체 인수 전이며 기존 시연 사업장의 버전·자료를 덮어쓰지 않는다.

불변 `2.1.0`의 대출 원문에는 만기 `2029-08-31`과 잔액 23,280,639원·연 4.8%·월 650,000원
상환 조건 사이의 불일치가 남아 있다. 이 만기를 상환 조건과 대사 완료된 값으로 설명하지 않는다.
발행된 `2.1.0` 원문·manifest는 보존하며, 현재 자동 시연용 날짜별 `2.2`는 잔여 상환 계산으로
별도 만기를 생성한다. 기존 원문을 소급 수정한 것으로 취급하지 않는다.

상태: 로컬 공개 API 통합 검증 통과. 공유 서버에 적용하지 않았다. 실제 업주의 개인정보나 실제 금융거래가 아닌 합성 원장이며, 화면에 직접 숫자를 넣는 방식이 아니라 제공자 어댑터 → 수집 → DB → 조회·분석 경로를 사용한다. [검증 결과와 잔여 범위](../verification/2026-09-22-cafe-seed-24months.md)를 함께 확인한다.

## 준비

- 기존 1.0.0/1.1.0과 기존 사업장은 보존한다. 별도 시연 사업장·매장에서만 새 연결을 만든다.
- 승인된 로컬 환경에서 Financial API/Batch 모두 `SEED_VERSION=2.0.0`, `ADAPTER_FINANCIAL=mock`, `ADAPTER_POS=mock`, `ADAPTER_SETTLEMENT=mock`으로 일치시킨다. 기본값은 바꾸지 않았다.
- 은행 화면도 격리 시연 빌드에서만 `VITE_BANK_SEED_VERSION=2.0.0`을 설정한다. 미설정은 기존 REAL 요청이다. 모드를 자동 감지하거나 REAL 오류를 MOCK으로 재시도하지 않는다. 서버가 REAL이면 MOCK 요청은 거절된다.
- Financial V36 마이그레이션이 필요하다. 기존 배포에 적용하기 전에 번호 충돌·백업·배포 승인을 별도로 확인한다.
- REAL 실패를 Seed로 대체하지 않는다. 외부 금융망 API 키·가짜 회원 생성은 필요 없다.

## 확인 순서

1. 계좌 목록에서 운영·예비 계좌를 각각 소유 확인하고 연결한다. Mock 인증번호는 기존 계약의 `1234`다. 수집 후 두 잔액의 합과 이체 양쪽 기록을 확인한다.
2. 카드 목록의 `테스트 자료 기반 · 버전 2.0.0`을 확인하고 재료비 카드·운영비 카드 2장을 연결한다. 연결과 수집은 별도 동작이다.
3. 마이페이지 상세의 월 필터로 2024-09, 2025-04, 2026-08을 조회한다. 2025-04의 승인 12,000원·취소 18,000원, 2026-08-31 미청구 7,000원을 확인한다. 최근 20건만 보고 24개월 전체를 확인했다고 하지 않는다.
4. INITIAL은 최대 36개월을 요청하므로 Seed가 없는 구간은 `PARTIAL`일 수 있다. 이것은 정상 0건이 아니라 제공기간 제한이다. 확보된 자료는 조회 가능하며 카드의 `coverageStatus=UNKNOWN`, `analysisApplied=false`를 유지한다.
5. 아래 POS 가져오기와 대출 연결을 수행하고 먼저 공개 ‘분석하기’로 최초 Twin 생성을 요청한다. 최신 Develop은 수집과 분석을 분리하므로 수집 직후 반복 후보가 없을 수 있다. 분석에서 생성된 반복 후보를 화면에서 검토·확정/제외한 뒤 새 Twin으로 반영한다. 카드 승인·청구는 근거이며 현금은 은행 카드대금 출금만 반영한다. 취소 거래나 이미 청구에 포함된 승인을 추가 채무로 확정하지 않는다.
6. 현재 구현된 가정 확인 경로에서 비용·정산 일정·잔액 범위와 미지급 카드대금의 반영 관계를 명시적으로 확인한다. 사업주 인출은 영업비가 아니며, 카드로 이미 지급한 재료비·장비 구매를 중복 추가하지 않는다.
7. 24개월 과거 이력과 12개월 미래 전망을 구분해서 보여준다. 고정 역사 기간은 2024-09-01~2026-08-31이다. 실제 계산 시작월은 선택 Twin의 기준월을 따른다. 자료 부족을 숨기거나 준비 상태를 SQL로 강제로 바꾸지 않는다.

## 데이터 시나리오

실행일 기준 이상변화 알림 시연은 별도의 [날짜별 후속 절차](cafe-anomaly-demo.md)를 사용한다. 고정 2.0.0을 배포하는 것만으로 최근 이상변화가 자동 발생하지 않는다.

월요일·명절 휴무, 여름 매출/전기료 변동, 2025-07 에어컨 수리, 2025-11 광고, 2026-03 원두 단가 인상, 2026-06 그라인더 교체, 정산 지연, 내부 이체, 대출 원리금, 두 카드의 주차별 청구와 지급을 포함한다. 광고와 매출의 관계는 시연 가정이며 효과를 실증한 것이 아니다.

독립 검산은 [2.0.0 검산표](../../infra/seed/hand-check/2.0.0.md)를 확인한다. 생성 데이터의 `golden/monthly-ledger.json`은 원장 합계 대조용이고 예측 정확도 증명이 아니다.

기존 스냅샷은 수집·설정 변경 후에도 보존한다. 새 버전으로 자료를 바꾸려면 기존 연결의 버전을 덮지 않고 별도 신규 연결·사업장으로 분리한다. 커밋·푸시·배포는 별도 승인 대상이다.

## POS 가져오기 · 대출 연결 (PowerShell 7, 격리 환경만)

화면의 일반 파일 선택은 `USER_FILE`이므로 아래처럼 합성 출처를 명시한다. 토큰은 채팅이나 파일에 쓰지 않고 운영자가 현재 로컬 로그인 세션의 값을 `CAFE_DEMO_TOKEN` 환경변수에 설정한다. 아래 ID/포트는 실제 로컬 시연 값으로 바꾼다.

```powershell
python infra/seed/tools/generate_seed_200.py --verify
New-Item -ItemType Directory -Force build | Out-Null
python infra/seed/tools/generate_seed_200.py --export-pos build/cafe-seed-pos.csv
$demoBusiness = 'biz_로컬사업장ID'
$demoStore = 'str_로컬매장ID'
$demoRoot = "http://localhost:8080/api/v1/businesses/$demoBusiness"
$demoScope = "$demoRoot/stores/$demoStore"
$demoHeaders = @{ Authorization = "Bearer $env:CAFE_DEMO_TOKEN" }
$demoOrigin = @{ kind='TEST_FIXTURE'; datasetVersion='2.0.0'; manifestHash=(Get-FileHash infra/seed/2.0.0/manifest.json -Algorithm SHA256).Hash.ToLowerInvariant() } | ConvertTo-Json -Compress
$validation = Invoke-RestMethod "$demoScope/imports/validate" -Method Post -Headers $demoHeaders -Form @{ importType='POS_STANDARD'; platform='POS_STANDARD'; provenance=$demoOrigin; file=(Get-Item build/cafe-seed-pos.csv) }
if ($validation.errorRows -ne 0 -or $validation.validRows -ne 2920) { throw 'POS 검증 실패' }
$demoHeaders['Idempotency-Key'] = [guid]::NewGuid().ToString()
$importJob = Invoke-RestMethod "$demoScope/imports" -Method Post -Headers $demoHeaders -ContentType 'application/json' -Body (@{validationId=$validation.validationId; errorRowPolicy='ABORT_ALL'} | ConvertTo-Json)
$demoHeaders['Idempotency-Key'] = [guid]::NewGuid().ToString()
$loanSource = Invoke-RestMethod "$demoRoot/data-sources" -Method Post -Headers $demoHeaders -ContentType 'application/json' -Body '{"type":"LOAN","provider":"MOCK","adapterMode":"MOCK","seedVersion":"2.0.0"}'
$demoHeaders['Idempotency-Key'] = [guid]::NewGuid().ToString()
$loanJob = Invoke-RestMethod "$demoRoot/sync-jobs" -Method Post -Headers $demoHeaders -ContentType 'application/json' -Body (@{syncType='INITIAL';dataSourceIds=@($loanSource.dataSourceId)} | ConvertTo-Json)
```

`GET $demoRoot/jobs/{importJob.jobId}`가 SUCCEEDED인지 확인하고 `resultRef.id`로 `GET $demoScope/imports/{id}`의 적용 2,920행·TEST_FIXTURE를 확인한다. 대출은 `GET $demoRoot/sync-jobs/{loanJob.jobId}` 성공을 확인한다. 부채 28,987,151원/대출 1건은 Financial의 동결 Twin에 기록되며 현재 공개 Twin 화면 응답에는 부채 필드가 없다. 통신이 끊겼으면 저장한 멱등 키/Job부터 조회하고 새 키로 재등록하지 않는다. CSV 내보내기는 기존 파일을 덮어쓰지 않는다.

## 정산 자료의 범위 제한

`raw/settlements.json`에는 24개월의 카드·배달 정산 예정/실제 지급 근거가 있고 은행에는 실제 입금만 있다. **이 JSON 전체를 공개 API로 적재하는 기능은 현재 없다.** 기존 쿠팡이츠 XLSX 경로는 금액 사실과 미확인 상태를 저장하며 입금일·정산 기준을 확정하지 않는다. 따라서 JSON을 임의 XLSX로 바꾸어 ‘예정·실입금 대사까지 완료’로 표시하지 않는다. 이번 공개 E2E는 계좌·카드·대출·POS·명시 가정의 12개월 계산까지만 검증하며, 정산 예정/미수금 시연의 완전한 공개 적재는 별도 후속이다.
