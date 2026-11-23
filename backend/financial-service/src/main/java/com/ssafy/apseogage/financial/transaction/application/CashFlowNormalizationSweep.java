package com.ssafy.apseogage.financial.transaction.application;

import com.ssafy.apseogage.financial.transaction.domain.PosSaleNormalizer;
import com.ssafy.apseogage.financial.transaction.domain.SourceRecordRef;
import com.ssafy.apseogage.financial.transaction.domain.SourceRecordType;
import com.ssafy.apseogage.financial.transaction.infrastructure.PendingPosNormalizationReader;
import com.ssafy.apseogage.financial.transaction.infrastructure.PendingPosNormalizationReader.PendingPosRecord;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 파일 경로 원본을 공통 이벤트로 옮기는 스윕 (FR-NORM-001).
 *
 * <h2>왜 Import 안에서 하지 않는가</h2>
 * 셋이다.
 *
 * <ol>
 *   <li><b>이미 쌓인 원본</b>이 있다. 파일을 다시 올려도 중복으로 거부되므로 Import 경로에
 *       변환을 얹으면 기존 행은 영영 이벤트를 갖지 못한다. 계좌 경로는 재수집의 중복
 *       분기에서 백필했지만 파일에는 그 경로가 없다</li>
 *   <li><b>계약이 유지된다.</b> BE-010 의 Import 결과는
 *       {@code createdEvents = 0}, {@code cashFlowStatus = NOT_APPLIED} 로 규정돼 있다
 *       (field-mapping §7, imp.md). 변환을 Import 트랜잭션 밖에 두면 그 문장이 계속 참이다</li>
 *   <li><b>백필과 신규가 같은 코드</b>다. 일회성 백필을 따로 만들면 두 경로가 생기고
 *       한쪽만 고치는 사고가 난다</li>
 * </ol>
 *
 * <p>계좌 경로가 수집 시점 변환인 것과 다른 이유는 입력이 어디 있느냐다. 계좌는 제공자
 * 응답이 어댑터 밖으로 나오지 않아 그 자리에서만 변환할 수 있었고, POS 는 파싱 결과가
 * {@code pos_daily_sales} 에 영속돼 있어 언제든 다시 변환할 수 있다.
 *
 * <h2>한 건의 실패가 스윕을 멈추지 않는다</h2>
 * {@link CashFlowEventWriter} 가 변환 실패를 예외가 아니라 결과로 돌려주고, 그 바깥의
 * DB 오류만 여기서 잡는다. 실패한 원본은 이벤트가 없으니 다음 순회에도 대상이 되며,
 * 어느 원본인지는 writer 가 이미 로그에 남겼다.
 */
@Service
public class CashFlowNormalizationSweep {

	private static final Logger log = LoggerFactory.getLogger(CashFlowNormalizationSweep.class);

	private final PendingPosNormalizationReader pending;
	private final CashFlowEventWriter writer;
	private final PosSaleNormalizer posNormalizer;

	// DB 처리 상태가 아니라 이 인스턴스의 순회 위치다. 재기동 시 처음부터 재시도한다.
	private long afterSourceRecordId;
	private long upperSourceRecordId;

	public CashFlowNormalizationSweep(PendingPosNormalizationReader pending,
			CashFlowEventWriter writer, PosSaleNormalizer posNormalizer) {
		this.pending = pending;
		this.writer = writer;
		this.posNormalizer = posNormalizer;
	}

	/**
	 * 미변환 POS 원본을 {@code limit} 건까지 시도한다 (실패 포함).
	 * 고정된 상한까지 진행한 뒤 앞의 실패 행으로 돌아간다. 여러 호출의 커서 경합은
	 * 인스턴스 안에서 직렬화하고, 인스턴스 간 중복 적재는 DB 유니크가 막는다.
	 *
	 * @return 새로 만든 이벤트 수
	 */
	public synchronized int sweepPosSales(int limit) {
		if (limit <= 0) {
			return 0;
		}
		if (upperSourceRecordId == 0) {
			upperSourceRecordId = pending.highestSourceRecordId();
		}
		List<PendingPosRecord> batch = pending.findPending(afterSourceRecordId, upperSourceRecordId, limit);
		if (batch.isEmpty() && afterSourceRecordId > 0) {
			// 남은 행을 다른 인스턴스가 처리했어도 앞의 실패 행을 다시 방문한다.
			afterSourceRecordId = 0;
			upperSourceRecordId = pending.highestSourceRecordId();
			batch = pending.findPending(afterSourceRecordId, upperSourceRecordId, limit);
		}
		int created = 0;
		int already = 0;
		int failed = 0;

		for (PendingPosRecord record : batch) {
			try {
				SourceRecordRef ref = new SourceRecordRef(record.businessId(), record.storeId(),
						record.sourceRecordId(), SourceRecordType.POS_SALE);
				switch (writer.write(posNormalizer, ref, record.sales())) {
					case CREATED -> created++;
					case ALREADY_PRESENT -> already++;
					case FAILED -> failed++;
				}
			} catch (RuntimeException e) {
				// 원본 하나의 DB 오류가 뒤에 있는 원본까지 막지 않는다.
				failed++;
				log.error("POS 원본 변환 중 오류 — 이 건만 건너뛴다 sourceRecordId={}",
						record.sourceRecordId(), e);
			}
			// 성공한 행만 전진시키면 실패 행이 limit을 채울 때 뒤의 원본이 영영 막힌다.
			afterSourceRecordId = record.sourceRecordId();
		}
		if (batch.size() < limit || afterSourceRecordId >= upperSourceRecordId) {
			afterSourceRecordId = 0;
			upperSourceRecordId = 0;
		}

		if (created + already + failed > 0) {
			// 조용한 주기에는 아무것도 남기지 않는다. 큐가 빈 상태의 로그가 실제 사건을 덮는다.
			log.info("POS 정규화 스윕 생성={} 기존={} 실패={}", created, already, failed);
		}
		return created;
	}
}
