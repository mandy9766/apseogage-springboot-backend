# S15P21A308-233 — DS-02/04 영속 멱등 결과

2026-09-21 사용자 승인 결함 6·7 수정. 기준 Develop 1066907d.

FR-DATA-001/016/024, NFR-006/008 및 API common의 IDEMPOTENCY_KEY_REUSED 규칙을 따른다.
Financial은 자기 DB의 연결 변경·검증 일회 소비와 요청 receipt를 한 트랜잭션으로 저장한다.
사업장·operation·key 단위 transaction lock 후 기존 receipt의 정규화 command/자격증명 전체 해시를 비교한다.
같은 요청은 마스킹된 최초 응답을 돌려주고 다른 본문/사용자/대상은 409다. 원문 credential은 저장하지 않는다.
신규 요청의 Redis 선점 실패는 기존처럼 쓰기를 막는다. DB 성공 이후 Redis complete 장애는 결과를
실패로 바꾸지 않는다. 완료된 DB receipt는 Redis 없이 재생한다. 기존 Redis-only 키는 본문 동일성을
확인할 수 없어 409로 거절한다. 새 키를 사용하되 기존 연결 중복 검사는 유지한다.

Financial V33 data_source_request_receipt를 추가한다. 동결 아키텍처·Public API shape·Event·UI는 변경하지 않는다.
검증: Redis complete 장애/DB rollback/동일 응답/본문 변경/재연결 대상 변경/동시 동일 키.
실제 금융 제공자 연결, 공유 DB migration, 배포, Git publishing은 범위 밖이다.

현재 호출자는 트랜잭션이 없는 DataSourceController 두 메서드뿐이다. receipt TransactionTemplate이
실제 커밋 경계를 소유하며 creator/reconnector는 참여한다. 새 상위 트랜잭션 호출자를 추가할 때는
Redis complete가 실제 커밋 뒤 실행되는지 다시 검증해야 한다. DB receipt는 소스와 함께 보존하며
기존 Redis 24시간 TTL은 캐시 수명이다. common/ds 계약에는 키 재사용 허용 TTL이 없다.
