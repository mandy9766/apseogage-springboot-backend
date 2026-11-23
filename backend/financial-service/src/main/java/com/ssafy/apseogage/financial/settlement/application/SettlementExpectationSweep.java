package com.ssafy.apseogage.financial.settlement.application;

import com.ssafy.apseogage.financial.settlement.infrastructure.PendingSettlementExpectationReader;
import com.ssafy.apseogage.financial.settlement.infrastructure.PendingSettlementExpectationReader.PendingSettlement;
import com.ssafy.apseogage.financial.settlement.infrastructure.SettlementEvidenceReader;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 정산 예정이 없는 POS 매출을 찾아 채운다 (BE-015 · FR-REC-002).
 *
 * <h2>왜 배치인가</h2>
 * 만들 수 있는 시점이 매출 적재 시점이 아니다. 사용자가 정산 가정을 승인해야 근거가
 * 생기고, 그것은 Import 보다 나중일 수도 훨씬 나중일 수도 있다. 적재 경로에 얹으면
 * 승인 전에 들어온 매출은 영영 예정을 갖지 못한다 — BE-013 이 POS 변환을 Import
 * 트랜잭션 밖에 둔 것과 같은 이유다.
 *
 * <p>가정이 나중에 승인돼도 이 스윕이 다음 주기에 집는다. 백필과 신규가 같은 코드다.
 *
 * <h2>커서 순회</h2>
 * BE-013 의 POS 스윕과 같은 방식이다. 인스턴스별 마지막 시도 ID 와 순회 시작 시점의
 * 최대 원본 ID 를 들고, <b>실패한 행도 커서를 전진시킨다.</b> 성공한 행만 전진시키면
 * 실패 행이 배치 상한을 채울 때 뒤의 원본이 영영 막힌다.
 *
 * <p>건너뛴 행({@code SKIPPED})도 마찬가지다. 승인 가정이 없는 사업장의 매출이 앞에
 * 쌓여 있으면 그것들이 매 주기 배치를 채운다 — 순회 위치는 지나가고, 상한까지 간 뒤
 * 처음으로 돌아와 다시 본다.
 */
@Service
public class SettlementExpectationSweep {

	private static final Logger log = LoggerFactory.getLogger(SettlementExpectationSweep.class);

	private final PendingSettlementExpectationReader pending;
	private final SettlementExpectationWriter writer;
	private final Clock clock;

	// DB 처리 상태가 아니라 이 인스턴스의 순회 위치다. 재기동 시 처음부터 재시도한다.
	private long afterSourceRecordId;
	private long upperSourceRecordId;

	public SettlementExpectationSweep(PendingSettlementExpectationReader pending,
			SettlementExpectationWriter writer, Clock clock) {
		this.pending = pending;
		this.writer = writer;
		this.clock = clock;
	}

	/**
	 * 정산 예정이 없는 POS 매출을 {@code limit} 건까지 시도한다 (건너뜀·실패 포함).
	 *
	 * @return 새로 만든 정산 예정 수
	 */
	public synchronized int sweep(int limit) {
		if (limit <= 0) {
			return 0;
		}
		LocalDate today = LocalDate.now(clock.withZone(SettlementEvidenceReader.ZONE));
		if (upperSourceRecordId == 0) {
			upperSourceRecordId = pending.highestSourceRecordId();
		}
		List<PendingSettlement> batch =
				pending.findPending(afterSourceRecordId, upperSourceRecordId, today, limit);
		if (batch.isEmpty() && afterSourceRecordId > 0) {
			afterSourceRecordId = 0;
			upperSourceRecordId = pending.highestSourceRecordId();
			batch = pending.findPending(afterSourceRecordId, upperSourceRecordId, today, limit);
		}

		int created = 0;
		int already = 0;
		int skipped = 0;
		int failed = 0;

		for (PendingSettlement record : batch) {
			try {
				switch (writer.write(record)) {
					case CREATED -> created++;
					case ALREADY_PRESENT -> already++;
					case SKIPPED -> skipped++;
					case FAILED -> failed++;
				}
			}
			catch (RuntimeException e) {
				failed++;
				log.error("정산 예정 적재 중 오류 — 이 건만 건너뛴다 sourceRecordId={}",
						record.sourceRecordId(), e);
			}
			afterSourceRecordId = record.sourceRecordId();
		}
		if (batch.size() < limit || afterSourceRecordId >= upperSourceRecordId) {
			afterSourceRecordId = 0;
			upperSourceRecordId = 0;
		}

		if (created + already + skipped + failed > 0) {
			// 조용한 주기에는 아무것도 남기지 않는다. 큐가 빈 상태의 로그가 실제 사건을 덮는다.
			log.info("정산 예정 스윕 생성={} 기존={} 건너뜀={} 실패={}", created, already, skipped, failed);
		}
		return created;
	}
}
