# 2026-09-23 배포 장애 조사 및 CI 회귀 검증

- Jenkins #223: Develop `129d5055`, GitLab CI 조회가 폐기된 gitlab-api-token으로 401 실패. 배포 단계는 실행하지 않음.
- 사용자가 Jenkins credential을 교체한 뒤 #224 실행. GitLab 조회 200 확인. 파이프라인 217812/frontend 621922의 실패로 배포 중단.
- 해당 GitLab job은 connection-flow.test.tsx 10건 실패, 나머지 137파일/1576테스트 통과. 기존 테스트가 카드 연결 즉시 수집 및 예전 CTA를 기대함.
- 로컬에서도 동일 10건 실패 재현. 현재 작업트리 제품 소스는 origin/Develop과 동일하며 차이는 이번 테스트 수정뿐임.

## 수정

- 연결 화면은 연결만 하고 sync API를 호출하지 않는 승인된 흐름으로 기대값 갱신.
- 계정/사업장 전환 후 늦게 돌아온 연결 응답이 다음 화면을 열지 않는 검증 유지.
- 부분 수집(0/2건), 완료 intake 이후 실제 상태 검증, 실패/불확실 응답의 멱등성, 실행 중 Job 재조회, 소스별 고유 키는 최종 수집 helper 테스트에서 검증.
- 분석 CTA를 현재 이름으로 갱신. 생산 코드·CI 게이트·서버 계약 변경 없음.

## 검증

- `node node_modules/vitest/vitest.mjs run --reporter=dot`: 138파일, 1586테스트 전부 통과 (52.64초).
- `node node_modules/typescript/bin/tsc -b`: 통과.
- `node node_modules/oxlint/bin/oxlint`: 종료 0, 기존 다른 파일 경고 잔존.
- `node node_modules/vite/bin/vite.js build`: 종료 0, 청크 크기 경고 잔존.
- `git diff --check`: 통과.

## 서버 조치 및 남은 일

- `docker builder prune --force --filter until=24h --keep-storage 20GB`로 오래된 미사용 빌드 캐시만 정리. Docker 보고 9.56GB 정리; 실제 파일시스템 여유 3.1GB→7.8GB. 이미지·컨테이너·데이터 볼륨은 삭제하지 않음.
- Jenkins #224 시점 기존 서비스 컨테이너들은 healthy, 배포 버전 d75a67fd 유지.
- 이번 테스트 수정은 아직 커밋·푸시·병합하지 않음. Develop 반영 후 GitLab CI 성공과 Jenkins 배포 성공을 별도로 확인해야 함.
- 루트 디스크 98% 사용 중으로 장기 이미지 보관 정책 정리는 여전히 필요함.
