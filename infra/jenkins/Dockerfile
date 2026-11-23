# 배포 전용 Jenkins.
#
# 순정 jenkins/jenkins:lts 로는 배포할 수 없다 — docker CLI 가 들어있지 않다.
# CLI 와 plugin 만 넣는다. Docker 데몬은 호스트 것을 socket 으로 빌려 쓴다 (Docker-out-of-Docker).
#
# buildx 를 반드시 함께 넣는다. 없으면 docker build 가 legacy builder 로 떨어지는데,
# legacy 와 BuildKit 은 빌드 캐시 저장소가 다르다. 호스트에서 만든 캐시를 못 읽어
# 배포마다 Gradle 배포판부터 새로 받는 콜드 빌드가 된다 (실측 25분 vs 캐시 시 3~5분).
#
# JDK / Node 를 넣지 않는다.
# Gradle 빌드는 각 서비스 Dockerfile 의 멀티스테이지(eclipse-temurin:21-jdk-alpine) 안에서,
# 프론트 빌드는 node:24-alpine 안에서 돈다. Jenkins 는 docker build 를 호출할 뿐이다.
# 여기에 JDK 를 또 넣으면 "CI 와 운영이 다른 JDK 를 쓰는" 상황만 만든다.
#
# 빌드:
#   docker build -t apseogage/jenkins:lts -f infra/jenkins/Dockerfile infra/jenkins
#
# 실행은 docs/environment/EC2-배포-런북.md §7 참조.
FROM jenkins/jenkins:lts

USER root

# 전 계층 KST (NFR-001 결정론의 전제).
# 호스트 EC2 는 UTC 다. 이걸 안 넣으면 Jenkins 빌드 시각과 deploy.sh 로그가
# 운영 컨테이너·PostgreSQL 로그와 9시간 어긋나 장애 추적 때 시간을 맞출 수 없다.
# TZ 환경변수와 /etc/localtime 링크만으로 셸과 JVM 이 둘 다 KST 를 쓴다.
# -Duser.timezone 은 필요 없다 — 검증: java.util.TimeZone.getDefault() -> Asia/Seoul
ENV TZ=Asia/Seoul

# Docker 공식 apt 저장소에서 CLI 와 compose plugin 만 설치한다 (데몬 제외).
# 호스트와 같은 출처를 써야 compose 파일 문법 해석이 어긋나지 않는다.
RUN apt-get update && \
    apt-get install -y --no-install-recommends ca-certificates curl gnupg && \
    install -m 0755 -d /etc/apt/keyrings && \
    curl -fsSL https://download.docker.com/linux/debian/gpg \
        | gpg --dearmor -o /etc/apt/keyrings/docker.gpg && \
    chmod a+r /etc/apt/keyrings/docker.gpg && \
    echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] \
https://download.docker.com/linux/debian $(. /etc/os-release && echo $VERSION_CODENAME) stable" \
        > /etc/apt/sources.list.d/docker.list && \
    apt-get update && \
    apt-get install -y --no-install-recommends \
        docker-ce-cli docker-buildx-plugin docker-compose-plugin tzdata && \
    ln -snf /usr/share/zoneinfo/$TZ /etc/localtime && echo $TZ > /etc/timezone && \
    rm -rf /var/lib/apt/lists/*

USER jenkins
