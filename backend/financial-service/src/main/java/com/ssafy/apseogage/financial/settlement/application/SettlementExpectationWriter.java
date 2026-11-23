package com.ssafy.apseogage.financial.settlement.application;

import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.settlement.domain.SettlementEstimator;
import com.ssafy.apseogage.financial.settlement.infrastructure.PendingSettlementExpectationReader;
import com.ssafy.apseogage.financial.settlement.infrastructure.PendingSettlementExpectationReader.PendingSettlement;
import com.ssafy.apseogage.financial.settlement.infrastructure.SettlementEvidenceReader;
import com.ssafy.apseogage.financial.settlement.infrastructure.SettlementExpectationRepository;
import com.ssafy.apseogage.financial.transaction.application.CashFlowEventWriter;
import com.ssafy.apseogage.financial.transaction.application.CashFlowWriteResult;
import com.ssafy.apseogage.financial.transaction.domain.CashFlowEventType;
import com.ssafy.apseogage.financial.transaction.domain.SettlementExpectationNormalizer;
import com.ssafy.apseogage.financial.transaction.domain.SettlementProjection;
import com.ssafy.apseogage.financial.transaction.domain.SourceRecordRef;
import com.ssafy.apseogage.financial.transaction.domain.SourceRecordType;
import com.ssafy.apseogage.financial.transaction.infrastructure.CashFlowEventRepository;
import java.time.Clock;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * POS 매출 1건 → 정산 예정 이벤트 1건 + {@code settlement_expectation} 1행
 * (BE-015 · FR-REC-001·002).
 *
 * <h2>한 트랜잭션이다</h2>
 * 이벤트와 정산 예정이 같이 커밋된다. 나뉘면 {@code cash_flow_event_id} 가 {@code NOT NULL}
 * 이라 정산 예정만 먼저 만들 수 없고, 반대로 이벤트만 남으면 "예정 금액은 있는데 그 근거
 * 행이 없는" 상태가 된다. 순서는 이벤트가 먼저다 (field-mapping §8.1).
 *
 * <h2>건너뛰는 것과 실패하는 것을 구분한다</h2>
 * 승인 가정이 없거나 둘 이상인 것은 <b>실패가 아니다.</b> 아직 만들 근거가 없을 뿐이고
 * 사용자가 가정을 승인하면 다음 순회에서 만들어진다. 로그를 경고로 남기면 정상 상태가
 * 매 주기 경고를 찍는다. 변환 자체가 안 되는 것만 실패로 센다.
 *
 * <p>{@link CashFlowEventWriter} 를 그대로 쓴다. 원본 소유 확인({@code lockMatchingSource})과
 * 격리가 거기 한 곳에 있으므로 이 경로가 우회하면 그 검증이 빈다 (NFR-007).
 */
@Component
public class SettlementExpectationWriter {

	private static final Logger log = LoggerFactory.getLogger(SettlementExpectationWriter.class);

	/**
	 * 빈이 아니다 — {@code CashFlowNormalizerCoverageTest.oneNormalizerPerType} 이
	 * {@code POS_SALE} 을 맡는 변환기를 하나로 제한한다. 이것은 새 소스의 변환기가 아니라
	 * 기존 POS 이벤트에서 파생되는 두 번째 이벤트라 그 목록에 들어가지 않는다.
	 * {@code SettlementAssumptionService} 가 {@code SettlementEstimator} 를 갖는 방식과 같다.
	 */
	private final SettlementExpectationNormalizer normalizer = new SettlementExpectationNormalizer();

	private final CashFlowEventWriter events;
	private final CashFlowEventRepository eventLookup;
	private final SettlementExpectationRepository expectations;
	private final Clock clock;
	private final PendingSettlementExpectationReader pendingReader;

	public SettlementExpectationWriter(CashFlowEventWriter events, CashFlowEventRepository eventLookup,
			SettlementExpectationRepository expectations, Clock clock,
			PendingSettlementExpectationReader pendingReader) {
		this.events = events;
		this.eventLookup = eventLookup;
		this.expectations = expectations;
		this.clock = clock;
		this.pendingReader = pendingReader;
	}

	/** 한 건의 결과. 스윕이 이 값으로 센다. */
	public enum Result {
		/** 예정 이벤트와 정산 예정을 새로 만들었다. */
		CREATED,
		/** 이미 있다. 재실행의 정상 경로다. */
		ALREADY_PRESENT,
		/** 승인된 가정이 없거나 둘 이상이라 만들 근거가 없다. 실패가 아니다. */
		SKIPPED,
		/** 변환하지 못했다. */
		FAILED
	}

	@Transactional
	public Result write(PendingSettlement pending) {
		if (!settlesThroughCard(pending.paymentMethod())) {
			// 현금 매출에는 정산 단계가 없다. 예정을 만들면 오지 않을 입금을 잔액에 더한다.
			log.debug("정산 경로가 없는 결제수단이라 건너뛴다 sourceRecordId={} paymentMethod={}",
					pending.sourceRecordId(), pending.paymentMethod());
			return Result.SKIPPED;
		}
		if (pending.assumptionCount() != 1 || pending.approvedRate() == null
				|| pending.approvedLagDays() == null || pending.assumptionVersion() == null
				|| pending.bankSourceId() == null
				|| !("CONFIRMED".equals(pending.assumptionStatus()) || "MODIFIED".equals(pending.assumptionStatus()))) {
			// 아무거나 고르지 않는다. 근거 없는 값을 지어내지 않는 것과 같은 규칙이다.
			log.debug("승인된 정산 가정이 하나로 정해지지 않아 건너뛴다 sourceRecordId={} 승인건수={}",
					pending.sourceRecordId(), pending.assumptionCount());
			return Result.SKIPPED;
		}

		// The sweep result is detached. FIN-I09 and this transaction hold the same POS
		// scope lock through commit; compare identity, version, status, count and source values.
		var current = pendingReader.lockAndReadCurrent(pending,
				LocalDate.now(clock.withZone(SettlementEvidenceReader.ZONE)));
		if (current.isEmpty() || !pending.equals(current.get())) {
			return Result.SKIPPED;
		}

		SettlementEstimator.Projection projected = SettlementEstimator.project(
				pending.netSalesAmount(), pending.approvedRate(), pending.approvedLagDays(),
				pending.salesDate());

		SourceRecordRef ref = new SourceRecordRef(pending.businessId(), pending.storeId(),
				pending.sourceRecordId(), SourceRecordType.POS_SALE);
		SettlementProjection projection;
		try {
			projection = new SettlementProjection(pending.salesDate(), "CARD",
					projected.salesAmount(), projected.deductionAmount(), projected.expectedNetAmount(),
					projected.expectedOn(), pending.assumptionVersion());
		}
		catch (IllegalArgumentException rejected) {
			log.warn("정산 예정을 만들지 못했다 sourceRecordId={} businessId={} 이유={}",
					pending.sourceRecordId(), pending.businessId(), rejected.getMessage());
			return Result.FAILED;
		}

		CashFlowWriteResult written = events.write(normalizer, ref, projection);
		if (written == CashFlowWriteResult.FAILED) {
			// 어느 원본인지는 writer 가 이미 남겼다.
			return Result.FAILED;
		}

		// ON CONFLICT DO NOTHING 이라 적재가 생성 키를 돌려주지 않는다. 방금 만들었든 이미
		// 있었든 (원본, 종류) 당 1건이 보장되므로 되읽어서 식별자를 얻는다.
		Long eventId = eventLookup
				.findByBusinessIdAndSourceRecordIdAndEventType(
						pending.businessId(), pending.sourceRecordId(), CashFlowEventType.SETTLEMENT)
				.map(e -> e.cashFlowEventId())
				.orElse(null);
		if (eventId == null) {
			log.warn("방금 적재한 정산 예정 이벤트를 찾지 못했다 sourceRecordId={}", pending.sourceRecordId());
			return Result.FAILED;
		}

		int inserted = expectations.insertIfAbsent(
				pending.businessId(), pending.storeId(), pending.sourceRecordId(), eventId,
				projection.paymentChannel(), projection.salesDate(), projection.grossAmount(),
				projection.deductionAmount(), projection.expectedNetAmount(), projection.expectedOn(),
				PublicId.generate(PublicId.Prefix.SCHEDULE).value(), clock.instant());

		return written == CashFlowWriteResult.CREATED || inserted == 1
				? Result.CREATED
				: Result.ALREADY_PRESENT;
	}

	/**
	 * 카드 매출만 정산 예정을 갖는다.
	 *
	 * <p>현금 매출은 정산이라는 단계가 없다 — 그 돈은 이미 사업자에게 있고 계좌 입금으로
	 * 들어오지 않는다. 여기에 예정을 만들면 오지 않을 입금을 잔액에 더하게 된다
	 * ({@code affects_cash_balance = true} 이므로 바로 FR-DATA-019 중복 계상이다).
	 *
	 * <p>{@code payment_channel} 허용값은 {@code CARD / DELIVERY / EASY_PAY} 다 (V1 주석).
	 * POS 결제수단은 그보다 종류가 많고 대응표가 계약에 없다. 간편결제·배달 계열을
	 * 무엇으로 보낼지 정한 근거가 없어 <b>지어내지 않고 건너뛴다.</b> 대응표가 정해지면
	 * 그때 늘린다.
	 *
	 * <p>BE-008 의 가정도 같은 범위다 — 공제율과 지연일을 POS 카드 매출과 확인된 은행
	 * 정산 입금의 관계에서 추정한다 (field-mapping §9.1). 현금·간편결제에 그 값을 적용할
	 * 근거가 애초에 없다.
	 */
	private static boolean settlesThroughCard(String paymentMethod) {
		return "CARD".equalsIgnoreCase(paymentMethod);
	}
}
