#!/usr/bin/env bash
#
# 앞서가게 로컬 개발 환경을 한 번에 띄우고 내린다. (Mac / Linux / Git Bash)
# Windows PowerShell 은 scripts/dev.ps1 을 쓴다. 동작은 같다.
#
# 수동으로 하던 순서를 그대로 묶었다 (docs/environment/로컬-개발환경-실행가이드.md).
#   1. .env 로드 + 필수 비밀번호 검사
#   2. 인프라 컨테이너 4개 기동 (PostgreSQL · Redis · Kafka · MinIO)
#   3. 전부 healthy 될 때까지 대기
#   4. Kafka 토픽 생성 (멱등 — 볼륨을 지웠을 때만 실제로 만들어진다)
#   5. 백엔드 5개 · AI · 프론트를 백그라운드로 실행, 로그는 logs/ 로
#   6. 헬스 확인
#
# 사용:
#   bash scripts/dev.sh                       전부 띄운다
#   bash scripts/dev.sh up --infra-only       인프라만 (앱은 IDE 에서)
#   bash scripts/dev.sh up --services gateway-api,web
#   bash scripts/dev.sh status
#   bash scripts/dev.sh down                  앱 종료 + 컨테이너 중지 (데이터 유지)
#   bash scripts/dev.sh down --clean          볼륨까지 삭제. 다음 up 에서 스키마·토픽 재생성

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
COMPOSE="$ROOT/docker-compose.local.yml"
LOG_DIR="$ROOT/logs"
PID_FILE="$LOG_DIR/dev-pids.txt"

INFRA_CONTAINERS=(apseogage-postgres apseogage-redis apseogage-kafka apseogage-minio)

# name|kind|기본포트|포트 환경변수|헬스 경로|프로파일(선택, 기본 SPRING_PROFILES_ACTIVE 를 덮어씀)
# 기본 포트는 docker-compose.local.yml · application-*.yml 과 같다.
#
# simulation-service 는 로컬에서도 Server A(worker+api) 로 띄운다.
# InternalSimulationJobController 는 @Profile("api") 라 'local' 만으로는 등록되지 않는다
# (NFR-009 — Server B 가 Gateway 를 우회하는 두 번째 진입점이 되지 않게 하는 방어선).
# docker-compose.local.yml 의 simulation-a 와 같은 조합(worker,api)을 맞춘다.
APPS=(
	"gateway-api|gradle|8080|EDGE_PORT|/actuator/health"
	"auth-service|gradle|8084|AUTH_PORT|/actuator/health"
	"financial-service|gradle|8081|FINANCIAL_PORT|/actuator/health"
	"simulation-service|gradle|8082|SIMULATION_PORT|/actuator/health|local,worker,api"
	"notification-service|gradle|8083|NOTIFICATION_PORT|/actuator/health"
	"ai|ai|8000|AI_PORT|/health"
	"web|web|5173||/"
)

COMMAND="up"
INFRA_ONLY=0
CLEAN=0
SERVICES="gateway-api,auth-service,financial-service,simulation-service,notification-service,ai,web"

step() { printf '\n== %s\n' "$1"; }
ok()   { printf '   OK  %s\n' "$1"; }
info() { printf '   ..  %s\n' "$1"; }
warn() { printf '   !!  %s\n' "$1"; }
die()  { printf '\n실패: %s\n' "$1" >&2; exit 1; }

parse_args() {
	if [ $# -gt 0 ] && [[ "$1" != --* ]]; then
		COMMAND="$1"
		shift
	fi
	case "$COMMAND" in
		up | down | status) ;;
		*) die "알 수 없는 명령: $COMMAND (up | down | status)" ;;
	esac

	while [ $# -gt 0 ]; do
		case "$1" in
			--infra-only) INFRA_ONLY=1 ;;
			--clean)      CLEAN=1 ;;
			--services)   shift; SERVICES="${1:-}" ;;
			*)            die "알 수 없는 옵션: $1" ;;
		esac
		shift
	done
}

assert_docker() {
	if ! docker info >/dev/null 2>&1; then
		die "Docker 에 연결할 수 없습니다. Docker Desktop 을 켜고 다시 실행하세요."
	fi
}

# Spring Boot 는 .env 를 자동으로 읽지 않는다. 셸 환경변수로 올린다.
load_dotenv() {
	if [ ! -f "$ROOT/.env" ]; then
		cp "$ROOT/.env.example" "$ROOT/.env"
		die ".env 가 없어서 .env.example 에서 만들었습니다. DB 비밀번호 4개를 채운 뒤 다시 실행하세요: $ROOT/.env"
	fi

	set -a
	# shellcheck disable=SC1091
	. "$ROOT/.env"
	set +a

	# .env 의 SPRING_PROFILES_ACTIVE 는 docker 다 — 컨테이너용이라 DB 호스트를 'postgres' 로 본다.
	# 호스트에서 실행할 때는 localhost 를 보는 local 이어야 한다 (application-local.yml).
	# .env 를 읽은 "뒤에" 덮어써야 한다.
	export SPRING_PROFILES_ACTIVE=local

	local missing=()
	for key in AUTH_DB_PASSWORD FINANCIAL_DB_PASSWORD SIMULATION_DB_PASSWORD NOTIFICATION_DB_PASSWORD; do
		[ -n "${!key:-}" ] || missing+=("$key")
	done
	if [ ${#missing[@]} -gt 0 ]; then
		die ".env 에 값이 비어 있습니다: ${missing[*]}
   빈 값으로 두면 나중에 'password authentication failed' 로 나타납니다."
	fi

	ensure_jwt_keys
	ensure_ci_hash_secret
}

# .env 의 KEY= 줄을 값으로 바꾼다. 그 줄이 없으면 끝에 붙인다.
#
# 구분자를 | 로 쓴다. base64 값에는 / 가 들어가지만 | 는 들어가지 않는다.
set_dotenv() {
	local key="$1" value="$2" file="$ROOT/.env"
	if grep -q "^${key}=" "$file"; then
		sed -i.bak "s|^${key}=.*|${key}=${value}|" "$file"
		rm -f "$file.bak"
	else
		printf '%s=%s\n' "$key" "$value" >>"$file"
	fi
}

# JWT 키가 없으면 로컬 전용 RS256 키페어를 만들어 .env 에 넣는다.
#
# auth-service 는 키가 없으면 기동을 거부한다 (JwtConfiguration). 운영에서는 그게 맞지만
# 로컬에서 그 때문에 스택이 안 뜨면 원인을 찾기 어렵다 — auth 가 unhealthy 면
# gateway 도 depends_on 으로 함께 막힌다.
#
# 저장소에는 키를 두지 않는다 (CLAUDE.md §9, .gitignore 의 *.pem). 여기서 만들어
# .env 에만 남기며 .env 는 커밋하지 않는다. 이미 값이 있으면 건드리지 않는다.
ensure_jwt_keys() {
	if [ -n "${JWT_PRIVATE_KEY_BASE64:-}" ] && [ -n "${JWT_PUBLIC_KEY_BASE64:-}" ]; then
		return
	fi

	command -v openssl >/dev/null 2>&1 || die "JWT 키가 .env 에 없고 openssl 도 찾을 수 없습니다.
   키를 직접 만들어 .env 의 JWT_PRIVATE_KEY_BASE64 · JWT_PUBLIC_KEY_BASE64 에 넣으세요.
   명령은 .env.example 의 '인증' 항목에 있습니다."

	step "JWT 키 생성 (로컬 전용, .env 에만 저장)"

	local dir priv pub
	dir="$(mktemp -d)"
	if ! openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$dir/jwt.pem" 2>/dev/null \
		|| ! openssl rsa -in "$dir/jwt.pem" -pubout -out "$dir/jwt.pub" 2>/dev/null; then
		rm -rf "$dir"
		die "RSA 키페어 생성에 실패했습니다. openssl 설치 상태를 확인하세요."
	fi
	priv="$(openssl base64 -A -in "$dir/jwt.pem")"
	pub="$(openssl base64 -A -in "$dir/jwt.pub")"
	rm -rf "$dir"

	set_dotenv JWT_PRIVATE_KEY_BASE64 "$priv"
	set_dotenv JWT_PUBLIC_KEY_BASE64 "$pub"
	export JWT_PRIVATE_KEY_BASE64="$priv" JWT_PUBLIC_KEY_BASE64="$pub"

	ok "RS256 키페어를 .env 에 넣었습니다 — 이 키는 로컬 전용이며 운영 키가 아닙니다"
}

# CI 보호 키 (AUTH-09 · NFR-032). 비어 있으면 본인인증 검증이 502 라 로컬에서 그 경로를
# 아예 밟을 수 없다. JWT 키와 같은 이유로 여기서 만들어 .env 에만 남긴다.
#
# 운영에서는 절대 자동 생성하지 않는다 — 이 값을 바꾸면 저장된 CI 비교값이 전부
# 무효가 되어 기존 계정이 연결 후보로 잡히지 않는다. 로컬은 DB 볼륨을 함께 날리므로 무관하다.
ensure_ci_hash_secret() {
	if [ -n "${CI_HASH_SECRET:-}" ]; then
		return
	fi
	command -v openssl >/dev/null 2>&1 || die "CI_HASH_SECRET 이 .env 에 없고 openssl 도 찾을 수 없습니다.
   32바이트 이상 난수를 만들어 .env 의 CI_HASH_SECRET 에 넣으세요."

	step "CI 보호 키 생성 (로컬 전용, .env 에만 저장)"
	local secret
	secret="$(openssl rand -base64 48)"
	set_dotenv CI_HASH_SECRET "$secret"
	export CI_HASH_SECRET="$secret"
	ok "CI_HASH_SECRET 을 .env 에 넣었습니다 — 로컬 전용이며 운영 값이 아닙니다"
}

# down / status 는 .env 가 깨져 있어도 동작해야 한다.
load_dotenv_quietly() {
	if [ -f "$ROOT/.env" ]; then
		set -a
		# shellcheck disable=SC1091
		. "$ROOT/.env" 2>/dev/null || true
		set +a
	else
		info ".env 가 없어 기본 포트로 진행합니다"
	fi
}

app_field() { echo "$1" | cut -d'|' -f"$2"; }

app_port() {
	local entry="$1"
	local port_var
	port_var="$(app_field "$entry" 4)"
	if [ -n "$port_var" ] && [[ "${!port_var:-}" =~ ^[0-9]+$ ]]; then
		echo "${!port_var}"
	else
		app_field "$entry" 3
	fi
}

wait_infra_healthy() {
	local timeout=${1:-180}
	local deadline=$((SECONDS + timeout))

	while true; do
		local pending=""
		local states
		states="$(docker inspect --format '{{.Name}}={{.State.Health.Status}}' "${INFRA_CONTAINERS[@]}" 2>/dev/null || true)"
		pending="$(echo "$states" | grep -v '=healthy$' || true)"

		if [ -n "$states" ] && [ -z "$pending" ]; then
			ok "인프라 4개 healthy"
			return
		fi
		if [ $SECONDS -gt $deadline ]; then
			die "인프라가 ${timeout}초 안에 healthy 가 되지 않았습니다: $(echo "$pending" | tr '\n' ' ')
   docker compose -f docker-compose.local.yml logs 로 확인하세요."
		fi

		info "대기 중: $(echo "$pending" | tr '\n' ' ')"
		sleep 3
	done
}

# auto.create.topics.enable=false 라 토픽은 명시적으로 만들어야 한다.
# create-topics.sh 가 멱등해서 매번 돌려도 된다 — 이미 있으면 건너뛴다.
create_kafka_topics() {
	docker cp "$ROOT/infra/kafka/create-topics.sh" apseogage-kafka:/tmp/create-topics.sh \
		|| die "create-topics.sh 를 컨테이너로 복사하지 못했습니다."
	docker exec apseogage-kafka bash /tmp/create-topics.sh \
		|| die "Kafka 토픽 생성에 실패했습니다."
}

port_owner_pids() {
	local port="$1"
	if command -v lsof >/dev/null 2>&1; then
		lsof -ti "tcp:$port" -sTCP:LISTEN 2>/dev/null || true
	elif command -v fuser >/dev/null 2>&1; then
		fuser "$port/tcp" 2>/dev/null || true
	fi
	# Git Bash 에는 lsof 가 없다. Windows 에서는 scripts/dev.ps1 을 쓴다.
}

proc_name() { ps -p "$1" -o comm= 2>/dev/null | xargs -r basename 2>/dev/null || true; }

# uvicorn --reload · npm · gradle 은 모두 자식을 만든다.
# 부모만 죽이면 자식이 리스닝 소켓을 물려받은 채 남아 포트를 계속 잡는다 (2026-09-02 실측).
# 프로세스 그룹째 정리하고, 남은 자식이 있으면 개별로 한 번 더 잡는다.
kill_tree() {
	local target="$1" pgid own_pgid child
	pgid="$(ps -o pgid= -p "$target" 2>/dev/null | tr -d ' ')"
	own_pgid="$(ps -o pgid= -p $$ 2>/dev/null | tr -d ' ')"
	# 대상이 이 스크립트와 같은 프로세스 그룹이면 그룹째 죽이면 안 된다 — 스스로를 죽인다.
	if [ -n "$pgid" ] && [ "$pgid" != "1" ] && [ "$pgid" != "$own_pgid" ]; then
		kill -9 -- "-$pgid" 2>/dev/null || true
	fi
	for child in $(pgrep -P "$target" 2>/dev/null || true); do
		kill -9 "$child" 2>/dev/null || true
	done
	kill -9 "$target" 2>/dev/null || true
}

# 포트 소유자로 보고된 PID 가 이미 죽었으면, 그 PID 를 부모로 갖는 살아있는 자식을 대신 찾는다.
resolve_port_owner() {
	local reported="$1" child
	if kill -0 "$reported" 2>/dev/null; then
		echo "$reported"
		return
	fi
	for child in $(pgrep -P "$reported" 2>/dev/null || true); do
		echo "$child"
	done
}

# down 이 포트만 보고 아무 프로세스나 죽이면 안 된다.
# 8080 을 EC2 로 가는 ssh 터널이 쓰고 있을 수도 있다 (2026-09-02 실측).
# 우리가 띄우는 런타임의 프로세스명일 때만 종료한다.
is_our_process() {
	case "$(proc_name "$1")" in
		java | node | npm | uv | uvicorn | python | python3) return 0 ;;
		*) return 1 ;;
	esac
}

# stdout/stderr 만 돌리면 자식이 터미널의 stdin 을 그대로 물려받는다.
# Vite dev server 가 그것을 잡아("press h + enter to show help")
# up 이 끝난 뒤 터미널에 입력할 수 없게 된다 (2026-09-02 실측).
# </dev/null 로 끊는다 — nohup 의 stdin 처리는 구현 재량이라 명시해야 한다.
start_app() {
	local entry="$1"
	local name kind port profiles
	name="$(app_field "$entry" 1)"
	kind="$(app_field "$entry" 2)"
	port="$(app_port "$entry")"
	profiles="$(app_field "$entry" 6)"

	case "$kind" in
		gradle)
			(
				cd "$ROOT"
				# profiles 가 지정된 앱만 이 서브셸 안에서 SPRING_PROFILES_ACTIVE 를 덮어쓴다.
				# 서브셸이라 부모 셸(다른 앱)의 값에는 영향이 없다.
				[ -n "$profiles" ] && export SPRING_PROFILES_ACTIVE="$profiles"
				nohup ./gradlew --console=plain ":${name}:bootRun" \
					</dev/null >"$LOG_DIR/$name.log" 2>"$LOG_DIR/$name.err.log" &
				printf '%s\t%s\n' "$name" "$!" >>"$PID_FILE"
			)
			;;
		ai)
			(
				cd "$ROOT/ai/ai-service"
				nohup uv run uvicorn app.main:app --host 127.0.0.1 --port "$port" --reload \
					</dev/null >"$LOG_DIR/$name.log" 2>"$LOG_DIR/$name.err.log" &
				printf '%s\t%s\n' "$name" "$!" >>"$PID_FILE"
			)
			;;
		web)
			(
				cd "$ROOT/frontend"
				nohup npm run dev \
					</dev/null >"$LOG_DIR/$name.log" 2>"$LOG_DIR/$name.err.log" &
				printf '%s\t%s\n' "$name" "$!" >>"$PID_FILE"
			)
			;;
	esac
	info "$name 시작 -> logs/$name.log"
}

install_dependencies() {
	local selected="$1"

	if [[ ",$selected," == *",web,"* ]] && [ ! -d "$ROOT/frontend/node_modules" ]; then
		info "frontend 의존성 설치 (npm ci) — 처음 한 번만 걸립니다"
		(cd "$ROOT/frontend" && npm ci) || die "npm ci 실패"
	fi
	if [[ ",$selected," == *",ai,"* ]] && [ ! -d "$ROOT/ai/ai-service/.venv" ]; then
		info "ai-service 의존성 설치 (uv sync)"
		(cd "$ROOT/ai/ai-service" && uv sync) || die "uv sync 실패"
	fi
}

wait_apps_healthy() {
	local timeout=${1:-240}
	local deadline=$((SECONDS + timeout))
	local left=("${SELECTED[@]}")
	local still entry url

	while [ ${#left[@]} -gt 0 ] && [ $SECONDS -lt $deadline ]; do
		still=()
		for entry in "${left[@]}"; do
			url="http://localhost:$(app_port "$entry")$(app_field "$entry" 5)"
			if curl -fsS --max-time 3 "$url" >/dev/null 2>&1; then
				ok "$(app_field "$entry" 1)  $url"
			else
				still+=("$entry")
			fi
		done

		left=()
		[ ${#still[@]} -eq 0 ] || left=("${still[@]}")
		[ ${#left[@]} -eq 0 ] || sleep 5
	done

	[ ${#left[@]} -eq 0 ] && return 0

	for entry in "${left[@]}"; do
		warn "$(app_field "$entry" 1) 이 아직 응답하지 않습니다 - logs/$(app_field "$entry" 1).err.log 를 확인하세요"
	done
	return 1
}

do_up() {
	assert_docker
	load_dotenv
	mkdir -p "$LOG_DIR"

	step "인프라 기동 (PostgreSQL · Redis · Kafka · MinIO)"
	docker compose -f "$COMPOSE" up -d || die "docker compose up 실패"

	step "healthy 대기"
	wait_infra_healthy

	step "Kafka 토픽 확인/생성"
	create_kafka_topics

	if [ "$INFRA_ONLY" -eq 1 ]; then
		step "인프라만 띄웠습니다"
		echo "   앱은 IDE 에서 SPRING_PROFILES_ACTIVE=local 로 실행하세요."
		return
	fi

	SELECTED=()
	for entry in "${APPS[@]}"; do
		if [[ ",$SERVICES," == *",$(app_field "$entry" 1),"* ]]; then
			SELECTED+=("$entry")
		fi
	done
	[ ${#SELECTED[@]} -gt 0 ] || die "띄울 앱이 없습니다. --services 값을 확인하세요: $SERVICES"

	# 이미 떠 있는 포트에 다시 띄우면 앱이 조용히 죽고 로그에만 남는다. 먼저 막는다.
	local busy=() port owner
	for entry in "${SELECTED[@]}"; do
		port="$(app_port "$entry")"
		for reported in $(port_owner_pids "$port"); do
			for owner in $(resolve_port_owner "$reported"); do
				busy+=("$(app_field "$entry" 1)($port <- $(proc_name "$owner") PID $owner)")
			done
		done
	done
	if [ ${#busy[@]} -gt 0 ]; then
		die "이미 사용 중인 포트가 있습니다: ${busy[*]}
   우리 앱이면 bash scripts/dev.sh down 으로 정리하세요.
   다른 프로그램(ssh 터널 등)이면 그것을 끄거나 .env 에서 포트를 바꾸세요."
	fi

	install_dependencies "$SERVICES"

	step "앱 기동 (${#SELECTED[@]}개)"
	local jvm_count=0
	for entry in "${SELECTED[@]}"; do
		[ "$(app_field "$entry" 2)" = "gradle" ] && jvm_count=$((jvm_count + 1))
	done
	[ "$jvm_count" -lt 3 ] || warn "JVM ${jvm_count}개를 동시에 띄웁니다. 담당 서비스만 띄우려면 --services 를 쓰세요."

	rm -f "$PID_FILE"
	for entry in "${SELECTED[@]}"; do start_app "$entry"; done

	step "기동 확인 (최대 4분 — Gradle 첫 빌드가 오래 걸립니다)"
	local all_up=0
	wait_apps_healthy || all_up=1

	step "완료"
	for entry in "${SELECTED[@]}"; do
		printf '   %-22s http://localhost:%s\n' "$(app_field "$entry" 1)" "$(app_port "$entry")"
	done
	echo "   로그 보기 : tail -f logs/gateway-api.log"
	echo "   종료      : bash scripts/dev.sh down"

	return $all_up
}

do_down() {
	step "앱 종료"
	load_dotenv_quietly

	# PID 파일만으로는 부족하다. gradlew 는 Gradle 데몬을 거쳐 앱 JVM 을 따로 fork 하므로
	# 우리가 띄운 프로세스를 죽여도 앱은 포트를 잡은 채 살아남는다. 포트 기준으로도 정리한다.
	local killed=0

	if [ -f "$PID_FILE" ]; then
		while IFS=$'\t' read -r name proc_pid; do
			[ -n "${proc_pid:-}" ] || continue
			if kill -0 "$proc_pid" 2>/dev/null; then
				kill_tree "$proc_pid"
				killed=$((killed + 1))
			fi
		done <"$PID_FILE"
		rm -f "$PID_FILE"
	fi

	local port owner
	for entry in "${APPS[@]}"; do
		port="$(app_port "$entry")"
		for reported in $(port_owner_pids "$port"); do
			for owner in $(resolve_port_owner "$reported"); do
				if ! is_our_process "$owner"; then
					warn "$port 는 $(proc_name "$owner") (PID $owner) 가 쓰고 있습니다 - 우리 앱이 아니라 건드리지 않습니다"
					continue
				fi
				info "$(app_field "$entry" 1) 종료 (PID $owner / $(proc_name "$owner"))"
				kill_tree "$owner"
				killed=$((killed + 1))
			done
		done
	done
	ok "${killed}개 프로세스 종료"

	step "컨테이너 중지"
	if [ "$CLEAN" -eq 1 ]; then
		warn "--clean: 볼륨까지 삭제합니다. DB 데이터 · Kafka 토픽 · MinIO 버킷이 사라집니다."
		docker compose -f "$COMPOSE" down -v
	else
		docker compose -f "$COMPOSE" down
	fi
	ok "완료"
}

do_status() {
	load_dotenv_quietly

	step "컨테이너"
	docker compose -f "$COMPOSE" ps

	step "앱 포트"
	local port state proc_pid
	for entry in "${APPS[@]}"; do
		port="$(app_port "$entry")"
		state="-"
		for proc_pid in $(port_owner_pids "$port"); do
			state="LISTEN $(proc_name "$proc_pid") (PID $proc_pid)"
		done
		printf '   %-22s %-6s %s\n' "$(app_field "$entry" 1)" "$port" "$state"
	done
}

parse_args "$@"
case "$COMMAND" in
	up)     do_up ;;
	down)   do_down ;;
	status) do_status ;;
esac
