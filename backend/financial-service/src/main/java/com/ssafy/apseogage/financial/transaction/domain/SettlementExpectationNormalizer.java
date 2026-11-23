package com.ssafy.apseogage.financial.transaction.domain;

import com.ssafy.apseogage.financial.integration.domain.Direction;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * POS 매출 + 승인 가정 → 정산 예정 {@code cash_flow_event} (BE-015 · FR-REC-001·002).
 *
 * <h2>같은 POS 원본의 두 번째 이벤트다</h2>
 * BE-013 의 {@link PosSaleNormalizer} 가 같은 원본으로 {@code POS_SALE} 을 이미 만들었다.
 * 이것은 그 옆에 서는 {@code SETTLEMENT} 다. 둘이 한 원본을 공유하므로 V11 이
 * {@code cash_flow_event_source_record_uq} 를 {@code (source_record_id, event_type)} 으로
 * 바꿨다 (OI-054).
 *
 * <table>
 *   <caption>한 POS 원본에서 나오는 두 이벤트</caption>
 *   <tr><th></th><th>{@code POS_SALE}</th><th>{@code SETTLEMENT}</th></tr>
 *   <tr><td>{@code flow_status}</td><td>{@code OBSERVED}</td><td>{@code EXPECTED}</td></tr>
 *   <tr><td>{@code affects_cash_balance}</td><td>{@code false}</td><td>{@code true}</td></tr>
 *   <tr><td>{@code amount}</td><td>순매출</td><td>공제 후 실입금 예정액</td></tr>
 *   <tr><td>시각</td><td>{@code occurred_at} = 영업일 자정</td><td>{@code expected_at} = 예정일 자정</td></tr>
 * </table>
 *
 * <h2>왜 이것만 현금인가</h2>
 * BR-001 이 POS 매출을 현금 유입에서 뺀다. 실제로 계좌에 들어오는 것은 정산금이고 이
 * 이벤트가 그 예정이다. 그래서 {@code affects_cash_balance = true} 다 (field-mapping §8.1).
 *
 * <p>그래도 <b>실제 입금과 함께 두 번 세면 안 된다.</b> 실입금이 확인되면 계좌 거래의
 * {@code OBSERVED} 가 잔액 기준이 되고(BR-003 · FR-REC-006) 이 예정은 매칭으로 닫힌다.
 * 닫는 일은 BE-016 이 한다 — 이 변환기는 예정을 만들 뿐 대사하지 않는다.
 *
 * <h2>계약에 없어 정한 것</h2>
 * <table>
 *   <caption>임의 기본값</caption>
 *   <tr><th>컬럼</th><th>값</th><th>이유</th></tr>
 *   <tr><td>{@code source_type}</td><td>{@code POS}</td>
 *       <td>field-mapping §8.1 은 {@code SETTLEMENT_FILE} 을 적지만 그것은 정산 파일에서
 *           오는 경로다. 이 경로에는 파일이 없다 — 출처가 POS 매출과 사용자 승인 가정이라
 *           {@code POS} 가 사실에 맞는다. 파일이 없는데 파일이라고 적지 않는다</td></tr>
 *   <tr><td>{@code occurred_at}</td><td>{@code null}</td>
 *       <td>아직 일어나지 않았다. {@code EXPECTED} 는 {@code expected_at} 만 갖는다</td></tr>
 *   <tr><td>{@code category}</td><td>{@code UNKNOWN}</td>
 *       <td>{@link PosSaleNormalizer} 와 같은 이유다. 변환이 분류를 시작하면 사용자 확정
 *           우선(BR-004)의 경계가 흐려진다</td></tr>
 *   <tr><td>{@code counterparty_name}</td><td>{@code null}</td>
 *       <td>입금처를 아직 모른다. 그것을 찾는 것이 BE-016 의 매칭이다. 지어내지 않는다</td></tr>
 * </table>
 *
 * <p>{@code supports()} 가 {@code POS_SALE} 이지만 <b>이 클래스는 빈이 아니다.</b>
 * 빈으로 두면 {@code CashFlowNormalizerCoverageTest.oneNormalizerPerType} 이 깨진다 —
 * 그 규칙은 "한 원본 종류를 두 변환기가 맡지 않는다" 이고, 이것은 새 소스를 맡는 변환기가
 * 아니라 기존 POS 이벤트에서 파생되는 두 번째 이벤트라 규칙의 대상이 아니다.
 * {@code SettlementExpectationWriter} 가 직접 만들어 쓴다.
 */
public final class SettlementExpectationNormalizer implements CashFlowNormalizer<SettlementProjection> {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	@Override
	public SourceRecordType supports() {
		return SourceRecordType.POS_SALE;
	}

	/** 매핑 정본은 field-mapping §8.1 다 (field-mapping §0.2). */
	@Override
	public NormalizationRule rule() {
		return NormalizationRule.SETTLEMENT_EXPECTATION;
	}

	@Override
	public NormalizedCashFlow normalize(SourceRecordRef ref, SettlementProjection projection) {
		if (ref.recordType() != SourceRecordType.POS_SALE) {
			throw new IllegalArgumentException("정산 예정 변환기에 다른 원본이 들어왔다: " + ref.recordType());
		}
		if (projection.expectedNetAmount() < 0L) {
			// 공제가 매출보다 큰 날이다. 방향이 다른 사건이라 이 변환기로 표현할 수 없다.
			// 승인 가정의 공제율이 1 미만이라 정상 경로에서는 나오지 않는다 (V5 CHECK).
			throw new IllegalArgumentException("정산 예정액이 음수다 sourceRecordId="
					+ ref.sourceRecordId() + " net=" + projection.expectedNetAmount());
		}
		return new NormalizedCashFlow(
				ref.businessId(),
				ref.storeId(),
				ref.sourceRecordId(),
				CashFlowEventType.SETTLEMENT,
				Direction.IN,
				projection.expectedNetAmount(),
				FlowStatus.EXPECTED,
				// 아직 일어나지 않았다.
				null,
				midnight(projection.expectedOn()),
				TransactionCategory.UNKNOWN,
				description(projection),
				CashFlowSourceType.POS,
				// 실제로 계좌에 들어올 돈이다 (BR-002 · field-mapping §8.1).
				true,
				false,
				false,
				null,
				null,
				ClassificationSource.UNCLASSIFIED,
				null,
				metadata(projection),
				false,
				ReviewStatus.NEEDS_REVIEW);
	}

	/** 예정일의 KST 자정. 가정이 준 것은 날짜뿐이라 시각은 우리가 정한다. */
	private static Instant midnight(LocalDate expectedOn) {
		return expectedOn.atStartOfDay(KST).toInstant();
	}

	private static String description(SettlementProjection projection) {
		return NormalizedCashFlow.truncate(
				"정산 예정 " + projection.paymentChannel() + " " + projection.salesDate());
	}

	/**
	 * 공제 전후를 둘 다 남긴다.
	 *
	 * <p>{@code amount} 가 공제 후 한 값이라 총액과 공제액이 컬럼에서 사라진다.
	 * FR-REC-004 가 "매출액·정산액·정산 차이·정산 시차" 네 값을 한 흐름에서 보여달라고
	 * 하므로 그 근거를 여기 보존한다.
	 *
	 * <p>{@code assumptionVersion} 은 재계산 판단에 쓴다. 사용자가 가정을 바꾸면 어느
	 * 예정이 옛 버전으로 만들어졌는지 이 값으로 찾는다.
	 */
	private static Map<String, Object> metadata(SettlementProjection projection) {
		Map<String, Object> metadata = new LinkedHashMap<>();
		metadata.put("paymentChannel", projection.paymentChannel());
		metadata.put("grossAmount", projection.grossAmount());
		metadata.put("deductionAmount", projection.deductionAmount());
		metadata.put("salesDate", projection.salesDate().toString());
		metadata.put("expectedOn", projection.expectedOn().toString());
		metadata.put("assumptionVersion", projection.assumptionVersion());
		// 파일에서 읽은 정산액이 아니라 승인 가정으로 계산한 값이라는 표시.
		metadata.put("derivedFromAssumption", true);
		metadata.put("dayBasis", "CALENDAR_DAYS");
		return metadata;
	}
}
