#!/usr/bin/env sh
# 인증서 갱신 직후 Nginx 컨테이너에 새 인증서를 다시 읽힌다.
#
# EC2 설치 위치: /etc/letsencrypt/renewal-hooks/deploy/reload-nginx.sh (chmod +x)
#
# cron 을 따로 걸지 않는다. Ubuntu certbot 패키지가 certbot.timer 를 이미 설치하며,
# 그 타이머가 갱신 성공 시 renewal-hooks/deploy/* 를 실행한다.
# cron 을 추가하면 갱신이 이중으로 돌아 Let's Encrypt 요청을 낭비한다.
#
# 이 스크립트가 없으면 갱신은 되지만 Nginx 가 옛 인증서를 계속 들고 있다가
# 90일 뒤 만료된다 — 가장 흔한 HTTPS 장애 원인이다.
set -e

CID=$(docker ps -q --filter "name=nginx" | head -1)

if [ -z "$CID" ]; then
    echo "nginx 컨테이너를 찾을 수 없다. reload 를 건너뛴다." >&2
    exit 0
fi

docker exec "$CID" nginx -s reload
echo "nginx reloaded ($CID)"
