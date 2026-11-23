#!/usr/bin/env bash
#
# Kafka Topic 생성 (Phase 3-D).
#
# auto.create.topics.enable=false 다. 오타 난 토픽명이 조용히 새 토픽을 만들면
# Producer 는 성공하고 Consumer 는 영원히 기다리는 상황이 된다.
# 그래서 토픽은 여기서 명시적으로 만든다.
#
# 사용:
#   docker exec -i apseogage-kafka bash < infra/kafka/create-topics.sh
#
# 멱등하다. 이미 있으면 건너뛴다.

set -euo pipefail

BOOTSTRAP="${KAFKA_BOOTSTRAP:-localhost:9092}"
KAFKA_BIN="${KAFKA_BIN:-/opt/kafka/bin}"

# 파티션 3 / 복제계수 1.
#
# 복제계수 1 은 단일 브로커라서다. 브로커가 죽으면 데이터가 사라진다 —
# MVP 범위에서 감수하는 트레이드오프이고, 운영 확장 시 3 으로 올린다.
#
# 파티션 3 이어도 순서는 깨지지 않는다. Key 가 businessId 라
# 같은 사업자의 이벤트는 항상 같은 파티션으로 간다.
PARTITIONS=3
REPLICATION=1

# 토픽명 : 설명
#
# 아키텍처 v53 기준 6개. 계약 정본은 docs/event-contract.md 다.
# Topics.java (4개 모듈) 와 이 목록이 어긋나면 Producer 는 성공하고 Consumer 는 대기한다.
TOPICS=(
	# ── 작업 큐 — 서로 순서 관계가 없다 ──
	"SIMULATION_JOB_REQUESTED:Gateway -> Simulation. Job 접수 (FR-JOB-003, FR-JOB-006)"
	"FINANCIAL_SYNC_REQUESTED:Financial API -> Financial Batch. 수집·동기화 Job 접수 (FR-JOB-001)"
	"AI_EXPLANATION_REQUESTED:Simulation -> AI. 긴 설명 비동기 생성 (Producer/Consumer 미구현)"
	# ── 도메인 이벤트 — businessId 기준 순서 보장 ──
	"FINANCIAL_TWIN_UPDATED:Financial Batch -> Simulation. Twin 갱신 -> 재평가 (FR-RES-011)"
	"ANOMALY_DETECTED:Financial Batch -> Notification. 이상 탐지 (FR-ALERT-003)"
	"SCENARIO_RISK_CHANGED:Simulation -> Notification. 위험도 변화 (FR-ALERT-002)"
)

# TRANSACTION_CLASSIFICATION_CORRECTED 는 만들지 않는다.
# 분류 정정도 결국 Twin 을 바꾸므로 FINANCIAL_TWIN_UPDATED 의 changeReason 으로 표현한다.
#
# "토픽을 늘리면 순서를 맞출 수 없다" 는 논거는 **도메인 이벤트에만** 해당한다.
# 같은 현실 변화가 두 경로로 전파되면 BR-019 가 깨진다.
# v53 에서 추가한 2개는 작업 큐라서 서로 순서 관계가 없고, 이 판단은 그대로 유효하다.

create() {
	local topic="$1" desc="$2"

	if "$KAFKA_BIN/kafka-topics.sh" --bootstrap-server "$BOOTSTRAP" \
			--list 2>/dev/null | grep -qx "$topic"; then
		echo "  = $topic (이미 존재)"
		return
	fi

	"$KAFKA_BIN/kafka-topics.sh" --bootstrap-server "$BOOTSTRAP" \
		--create --topic "$topic" \
		--partitions "$PARTITIONS" --replication-factor "$REPLICATION" \
		--config retention.ms=604800000 \
		>/dev/null
	echo "  + $topic  — $desc"

	# DLT — 재시도 상한을 넘긴 메시지가 가는 곳.
	# 조용히 버리면 무엇이 왜 실패했는지 알 수 없다.
	# 원본보다 오래 보관한다(30일). 사후 분석이 목적이기 때문이다.
	local dlt="${topic}.DLT"
	"$KAFKA_BIN/kafka-topics.sh" --bootstrap-server "$BOOTSTRAP" \
		--create --topic "$dlt" \
		--partitions "$PARTITIONS" --replication-factor "$REPLICATION" \
		--config retention.ms=2592000000 \
		>/dev/null
	echo "  + $dlt"
}

echo "Kafka Topic 생성 ($BOOTSTRAP)"
for entry in "${TOPICS[@]}"; do
	create "${entry%%:*}" "${entry#*:}"
done

echo
echo "현재 토픽:"
"$KAFKA_BIN/kafka-topics.sh" --bootstrap-server "$BOOTSTRAP" --list | sed 's/^/  /'
