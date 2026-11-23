# Jenkins #268 이미지 빌드 디스크 부족

- 대상: Develop `07561800`, GitLab CI #223027의 backend/frontend/contract/parity 모두 성공.
- 실패: notification-service 이미지 추출 중 containerd의 `app.jar` 쓰기가 `no space left on device`로 종료.
- 서버 루트 디스크: 309 GB 중 308 GB 사용, 여유 약 994 MB. 실행 중인 12개 서비스는 healthy, CURRENT_VERSION은 `6468d136`으로 유지됨.
- 재생성 가능한 Docker 빌드 캐시만 정리하여 30.92 GB를 회수했다고 Docker가 보고했고, 파일시스템의 실제 여유는 약 17 GB가 됨. 이미지·볼륨·실행 컨테이너 및 롤백 버전은 삭제하지 않음.

## 재발 방지

`infra/build-images.sh`는 신규 이미지 빌드 전에 최소 12 GiB의 여유를 확인한다. 부족할 때에만 `docker builder prune --force --min-free-space 30GB`로 빌드 캐시를 정리한 뒤 재측정한다. 정리에 실패하거나 여유가 여전히 부족하면 이미지 빌드/배포 전에 종료한다. 완성된 기존 릴리스 재사용 및 수동 롤백 경로는 캐시 정리를 실행하지 않는다.

배포 EC2에서 저장소 bind mount와 Docker/containerd가 같은 루트 디스크를 사용하는 것을 확인했다. Jenkins와 호스트의 Docker CLI 모두 `--min-free-space` 옵션을 지원한다. 저장소와 Docker 저장소를 다른 디스크로 분리하면 용량 측정 경로도 조정해야 한다.

## 검증

- 실제 스크립트를 격리된 Git/Docker/df 대역으로 실행하는 infra 회귀 테스트에 공간 부족 → 캐시 정리 → 빌드, 정리 실패, 정리 후에도 부족, 충분한 공간의 캐시 보존 시나리오를 추가.
- 기존 테스트의 정상 컨테이너 수를 현재 운영 기준 12개에 맞춤.
- 보관 이미지 삭제나 볼륨 정리를 자동화하지 않는다. 태그 보관량 증가로 캐시 정리만으로 공간을 확보할 수 없으면 디스크 증설 또는 별도의 보관 정책 검토가 필요하다.
