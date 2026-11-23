# 서울 상권 자료 적재 · 시연 사업장 상권 프로필

근거: Spec `docs/specs/2026-09-26-ai-chat-demo-upgrade.md` §D · 계약 `docs/api-spec/internal/simulation.md` `SIM-I08`·`SIM-I04`.

챗봇의 "우리 동네 상권" 탭은 **자료가 적재되고 사업장 프로필이 설정된 사업장에서만** 켜진다
(`/ai/context` 의 `externalSourcesAvailable`). 둘 중 하나라도 없으면 화면은 "상권 자료 준비 중" 을 보인다.

순서는 **적재 → 프로필** 이다. 프로필 설정은 참조 자료에 있는 행정동·업종 조합만 받는다(없으면 400).

## 0. 준비

- 운영 서버의 배포 디렉터리(예 `/home/ubuntu/apseogage`)에서 작업한다. 모든 명령은 `docker compose -f docker-compose.prod.yml` 기준이다.
- `/internal/**` 은 Nginx 로 열려 있지 않다. 호출은 **simulation-service 컨테이너 안에서** `curl` 로 한다(컨테이너에 curl 이 있다 — healthcheck 가 쓴다).
- 인증키·실제 키 값을 Git·이슈·채팅에 남기지 않는다(CLAUDE.md §9).

## 1-A. OpenAPI 로 적재 (인증키가 있을 때)

1. 서울 열린데이터광장(https://data.seoul.go.kr)에서 발급한 일반 인증키를 운영 `.env` 에 넣는다.

   ```dotenv
   SEOUL_OPEN_DATA_API_KEY=<발급받은 키>
   ```

2. simulation-service 를 다시 만든다(환경변수는 재생성해야 반영된다).

   ```bash
   sudo docker compose -f docker-compose.prod.yml up -d --force-recreate simulation-service
   ```

3. 적재한다. `yearQuarter` 는 제공 기관이 공개한 최신 분기(`STDR_YYQU_CD`, 예 `20252` = 2025년 2분기)다.

   ```bash
   sudo docker compose -f docker-compose.prod.yml exec simulation-service \
     curl -sS -X POST http://localhost:8082/internal/commercial-area/loads \
       -H 'X-Internal-Caller: operator' -H 'Content-Type: application/json' \
       -d '{"yearQuarter":"20252","source":"API"}'
   ```

   `{"yearQuarter":"20252","source":"API","applied":N}` — `N` 이 수만 건이면 정상이다. `applied=0` 이면 그 분기가 아직 공개되지 않았다.
   `503` 이면 키 미설정 또는 제공 기관 장애다 → 1-B 로 간다.

## 1-B. CSV 로 적재 (키가 없거나 API 가 막혔을 때)

1. 서울 열린데이터광장에서 두 파일을 내려받는다. **파일명을 바꾸지 않는다.**
   - `서울시 상권분석서비스(점포-행정동).csv` (OA-22172)
   - `서울시 상권분석서비스(추정매출-행정동).csv` (OA-22175)

   인코딩은 cp949 그대로 둔다(UTF-8 BOM 판본도 읽는다).

2. 호스트의 `infra/commercial-area/` 에 둔다(다른 곳에 두려면 `.env` 의 `COMMERCIAL_AREA_CSV_HOST_DIRECTORY`).
   컨테이너에는 `/data/commercial-area` 로 **읽기 전용** 마운트된다.

   ```bash
   mkdir -p infra/commercial-area
   # 로컬 PC 에서: scp '서울시 상권분석서비스(점포-행정동).csv' '서울시 상권분석서비스(추정매출-행정동).csv' ubuntu@<서버>:/home/ubuntu/apseogage/infra/commercial-area/
   sudo docker compose -f docker-compose.prod.yml up -d --force-recreate simulation-service   # 마운트가 처음이면 필요
   sudo docker compose -f docker-compose.prod.yml exec simulation-service ls -l /data/commercial-area
   ```

3. 파일 안의 최신 분기를 적재한다(파일에 여러 분기가 있어도 요청한 분기 행만 읽는다).

   ```bash
   sudo docker compose -f docker-compose.prod.yml exec simulation-service \
     curl -sS -X POST http://localhost:8082/internal/commercial-area/loads \
       -H 'X-Internal-Caller: operator' -H 'Content-Type: application/json' \
       -d '{"yearQuarter":"20252","source":"CSV"}'
   ```

   `400` + "필요한 열이 없습니다" 면 제공 기관이 열 이름을 바꾼 판본이다. 파일 첫 줄을 확인하고 보고한다(임의로 열을 고쳐 넣지 않는다).

같은 분기를 여러 번 불러도 행 수는 늘지 않는다(UNIQUE upsert). 자료가 고쳐져 다시 나오면 다시 부르면 된다.

## 2. 시연 사업장 상권 프로필 설정

시연 사업장: **싸피식당** — 행정동 **역삼1동 `11680640`**, 업종 **한식음식점 `CS100001`**.

내부 ID 는 운영 DB 기준이다(2026-09 기준 business `5`, user `6`). **배포 전에 다시 확인한다.**
`X-User-Id` 는 "누가 확인했는가" 로 저장된다 — 사장님 계정의 user ID 를 쓴다.

```bash
sudo docker compose -f docker-compose.prod.yml exec simulation-service \
  curl -sS -X PUT http://localhost:8082/internal/businesses/5/commercial-profile \
    -H 'X-User-Id: 6' -H 'X-Business-Id: 5' -H 'X-Internal-Caller: operator' \
    -H 'Content-Type: application/json' \
    -d '{"adminDongCode":"11680640","serviceIndustryCode":"CS100001"}'
```

`200` + `confirmedAt` 이면 끝이다. `400` 이면 1단계 적재가 안 됐거나 그 분기에 역삼1동 한식음식점 행이 없다.

확인:

```bash
sudo docker compose -f docker-compose.prod.yml exec simulation-service \
  curl -sS http://localhost:8082/internal/businesses/5/commercial-profile \
    -H 'X-User-Id: 6' -H 'X-Business-Id: 5' -H 'X-Internal-Caller: operator'
```

## 3. 화면 확인

1. 시연 계정으로 로그인 → "AI에게 물어보기".
2. "우리 동네 상권" 탭에 "· 준비 중" 이 **없어야** 한다. 있으면 `/ai/context` 가 아직 자료 없음으로 본다 → 1·2 단계를 다시 본다.
3. "우리 가게 매출이 같은 동네 같은 업종 평균보다 높아?" → 답변 출처에 `서울열린데이터광장 · 역삼1동 · 기간 · 갱신일` 이 보인다.

## 알아 둘 것

- 자료의 기준 분기가 현재 분기보다 3분기 이상 오래되면(`COMMERCIAL_AREA_STALE_AFTER_QUARTERS`) 답변에 "오래된 자료" 경고가 함께 나간다. 서울시 자료는 2~3분기 늦게 공개되므로 정상이다.
- 정기 갱신 스케줄러는 없다(Spec 제외 범위). 새 분기가 공개되면 1단계를 다시 한다.
- 프로필 삭제 경로는 없다. 기준을 바꾸려면 2단계를 다른 값으로 다시 한다(행은 하나로 유지된다). 참조 자료는 모든 사업장이 공유하므로 지우지 않는다.
