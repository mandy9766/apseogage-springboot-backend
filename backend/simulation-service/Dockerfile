# 멀티스테이지 — 운영 이미지에 JDK·Gradle 캐시를 남기지 않는다.
# 태그를 고정한다 (latest 금지).
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /workspace

# Wrapper 와 빌드 스크립트를 먼저 복사해 의존성 레이어를 캐시한다
COPY gradlew gradlew.bat settings.gradle build.gradle gradle.properties ./
COPY gradle gradle
# 12개월 Seed 픽스처 (INF-003). 이게 없으면 processResources 가 조용히 건너뛰어
# jar 는 성공하지만 기동 때 "classpath 에 Seed 파일이 없다" 로 죽는다.
COPY infra/seed infra/seed
COPY backend backend
RUN chmod +x gradlew && ./gradlew :simulation-service:bootJar --no-daemon

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# 컨테이너 전 구간 KST (docs 3-1)
ENV TZ=Asia/Seoul
RUN apk add --no-cache tzdata curl &&     cp /usr/share/zoneinfo/Asia/Seoul /etc/localtime &&     echo "Asia/Seoul" > /etc/timezone &&     addgroup -S app && adduser -S app -G app

COPY --from=build /workspace/backend/simulation-service/build/libs/*.jar app.jar
RUN chown app:app app.jar
USER app

# mem_limit 를 걸면 JVM 이 그 값의 25% 만 heap 으로 잡는다. 70% 로 올린다.
# user.timezone 은 Gradle 밖(운영 컨테이너)에서도 필요하다.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+UseSerialGC -Xss512k -Duser.timezone=Asia/Seoul"

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
