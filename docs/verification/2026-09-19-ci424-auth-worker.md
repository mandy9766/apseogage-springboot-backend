# S15P21A308-424 / NFR-026 — Auth·Worker CI 실패 보완

## 원격 증거

- Develop `e9c855b2`, pipeline #208724, backend job #586855:
  https://lab.ssafy.com/s15-fintech-finance-sub1/S15P21A308/-/jobs/586855
- PasswordResetResponseTimingTest 1건, SimulationJobWorkerUserContextTest 5건 실패.
- 이번 251 API 재시도 변경 이전의 Backend 실패다. 후속 #208768의 Frontend는 브라우저에서 Passed를 확인했다. Backend 전체 성공은 확인하지 않았다.

## 원인과 수정

- Auth의 단일 parkNanos는 permit·interrupt·spurious wakeup으로 조기 반환할 수 있었다. 남은 시간을 재확인하는 루프로 실제 최소 응답 시간을 보장하고, 대기 중 인터럽트는 최종 반환 전에 복원한다. FR-AUTH-012의 계정 존재 여부 보호를 유지한다.
- Worker 사용자 문맥 테스트의 고정 `v1`이 지원 엔진 검증에 먼저 차단됐다. HTTP 문맥 검증용 fixture만 SimulationEngine.ENGINE_VERSION으로 교정했다. 미지원 엔진 거절과 사용자 없는 요청 차단 로직은 유지한다. 관련 S15P21A308-269 / BE-042.
- 공개 API·DB·이벤트·고정 아키텍처 변경 없음. CI 규칙·검증 강도를 완화하지 않았다.

## 로컬 검증

- 수정 전 Auth 조기 반환 회귀 3건 실패, Worker 기존 7건 중 CI와 같은 5건 실패 재현.
- 수정 후 PasswordResetResponseTimingTest 3건·PasswordResetServiceTest 15건·SimulationJobWorkerUserContextTest 7건: 총 25건 통과.
- Auth·Simulation bootJar 성공. Java 21, 한글 경로용 기존 UTF-8 compilation init script 사용.
- Worker 전체 관련 테스트 확장 실행은 Docker daemon 미접속으로 58건 중 50건이 context 시작 실패했다. Docker Desktop 시작 시도 후에도 Linux engine pipe를 확인하지 못해 해당 통합 검증은 미완료다. 이를 코드 회귀 통과로 보고하지 않는다.
- 앞선 251 후속 전체 프론트 검증 126파일 1,425건은 별도 실행 기록이며 이번 Backend 검증을 대체하지 않는다.
- 로그: 저장소 밖 `.codex-tmp/ci424-red.log`, `ci424-simulation-red.log`, `ci424-green.log`, `ci424-targeted-green.log`.
- 사용자 요청으로 구현과 검증 문서를 함께 커밋·푸시한다. MR 생성·병합·원격 CI 재실행은 포함하지 않는다.
