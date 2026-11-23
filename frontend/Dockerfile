# 멀티스테이지 — 운영 이미지에 Node 를 남기지 않는다.
FROM node:24-alpine AS build
WORKDIR /app

COPY package.json package-lock.json ./
RUN npm ci

COPY . .

# Vite 는 빌드 시점에 `VITE_*` 를 번들에 굽는다. `frontend/.env` 는 `.gitignore` 대상이라
# 배포 머신의 빌드 컨텍스트에는 없다 — build-arg 로 넣지 않으면 빈 값으로 구워져
# 카카오 버튼이 조용히 비활성이 된다 (S15P21A308-436).
#
# `client_id` 는 OAuth 인가 주소 쿼리로 나가는 **공개값**이라 이미지에 있어도 된다.
# `client_secret` 은 여기 오지 않는다 — auth-service 만 갖는다 (CLAUDE.md §9).
#
# redirect URI 는 인자가 아니다. 런타임 오리진에서 만든다 (socialProviders.ts).
ARG VITE_KAKAO_CLIENT_ID=
ENV VITE_KAKAO_CLIENT_ID=$VITE_KAKAO_CLIENT_ID

RUN npm run build

FROM nginx:1.27-alpine
ENV TZ=Asia/Seoul
RUN apk add --no-cache tzdata curl && \
    cp /usr/share/zoneinfo/Asia/Seoul /etc/localtime && \
    echo "Asia/Seoul" > /etc/timezone

COPY --from=build /app/dist /usr/share/nginx/html

# nginx.conf 는 이미지에 굽지 않고 Compose 에서 볼륨으로 마운트한다.
# 설정을 고칠 때마다 이미지를 다시 빌드하지 않기 위해서다.
