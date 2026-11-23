# Seed 1.1.0 선택 및 거래처 정규화 후속

S15P21A308-450 / TX-01~05 · FR-DATA-021·022, FR-NORM-001·004·010, FR-DATA-013, BR-004.
기준 Develop dddb4fb1. 사용자가 Seed 병합 후 다음 업무 진행 및 거래처 정규화 인수를 승인했다.

- SEED_VERSION 기본값 1.0.0 유지. 1.1.0은 명시 선택하며 빈 값·없는 버전·manifest 불일치는 기동 실패.
- application.yml과 local/prod Compose의 Financial API·batch 공통 환경에 전달한다.
- SEED_DIRECTORY는 기존대로 로컬 JVM용 경로다. 컨테이너는 이미지 안의 버전 자료를 선택한다.
- MerchantNameNormalizer는 NFKC, Unicode 연속 공백 축약, trim만 수행한다.
- 원본 이름이 없으면 null. 대소문자나 문장부호를 제거하지 않고 적요에서 추측하지 않는다.
- 255자를 넘는 매칭 키는 절단 충돌 방지를 위해 null로 두어 단건 검토 대상으로 남긴다.
- 신규 계좌 이벤트, 새 TX 분류 규칙, 반복 탐지 입력에 같은 유틸을 쓴다.
- BANK_TRANSACTION mappingVersion=2로 신규 변환 근거를 구분한다. 기존 이벤트·규칙·Twin 백필은 하지 않는다.
- 1.0.0 Seed 파일은 변경하지 않는다. 기존 데이터 없는 격리 DB에 1.1.0만 적재한다.

API 응답 형태·DB migration·Event·ENGINE_VERSION·고정 아키텍처·UI 변경은 없다.
정규화 없는 기존 거래는 그대로이므로 이 변경의 배포만으로 기존 거래를 일괄 수정할 수 있는 것은 아니다.

검증은 설정을 읽는 Spring context, 실제 Loader·Adapter·Normalizer·Writer, 격리 PostgreSQL의
TX-02/04/05 서비스 호출을 사용한다. 별도 Gateway HTTP·전체 Twin/분석 인수와는 구분한다.
