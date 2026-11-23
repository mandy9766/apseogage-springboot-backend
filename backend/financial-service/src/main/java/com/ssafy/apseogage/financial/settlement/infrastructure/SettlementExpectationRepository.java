package com.ssafy.apseogage.financial.settlement.infrastructure;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * {@code financial.settlement_expectation} 적재 (BE-015 · FR-REC-002).
 *
 * <h2>충돌을 예외로 만들지 않는다</h2>
 * 적재는 {@code ON CONFLICT DO NOTHING} 이고 반환은 삽입 건수다. <b>0 은 "이미 있다"</b>
 * 라는 뜻이며 정상 경로다. 스윕이 같은 매출을 다시 집어도 행이 늘지 않는다.
 *
 * <p>심판은 V11 의 {@code settlement_expectation_cash_flow_event_uq} 다. 조회해서 없으면
 * INSERT 하는 방식은 쓰지 않는다 — 두 인스턴스가 동시에 같은 매출을 집으면 두 조회가
 * 모두 "없음" 을 본다. {@code transaction/} 이 이벤트에 쓴 방식과 같다.
 *
 * <p>{@code business_id} 를 조건이 아니라 값으로 넣는 INSERT 뿐이라 격리는 부르는 쪽이
 * 이미 확인한 것을 그대로 쓴다 — {@code CashFlowEventWriter} 가 원본 소유를 잠그고
 * 확인한 뒤에야 여기까지 온다 (NFR-007).
 */
@Repository
public class SettlementExpectationRepository {

	private final JdbcTemplate jdbc;

	public SettlementExpectationRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

    /** Provider statements carry an explicit period; do not collapse a week into a single sales day. */
    public int insertDocumentedIfAbsent(long business,Long store,long source,long event,String channel,
            LocalDate from,LocalDate to,long gross,long deduction,long net,LocalDate due,String publicId,Instant now) {
        return jdbc.update("""
            INSERT INTO financial.settlement_expectation(business_id,store_id,source_record_id,cash_flow_event_id,
              payment_channel,sales_date,sales_period_start,sales_period_end,gross_amount,deduction_amount,
              expected_net_amount,expected_settlement_at,settlement_status,public_id,created_at,updated_at)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,'PENDING',?,?,?) ON CONFLICT(cash_flow_event_id) DO NOTHING
            """,business,store,source,event,channel,to,from,to,gross,deduction,net,
            due.atStartOfDay(SettlementEvidenceReader.ZONE).toOffsetDateTime(),publicId,now.atOffset(ZoneOffset.UTC),now.atOffset(ZoneOffset.UTC));
    }

	/**
	 * 정산 예정 1행.
	 *
	 * @param cashFlowEventId 먼저 만든 예정 이벤트. {@code NOT NULL} 이라 순서를 뒤집을 수 없다
	 *                        (field-mapping §8.1)
	 * @return 삽입 건수. {@code 1} 이면 새로 만들었고 {@code 0} 이면 이미 있다
	 */
	public int insertIfAbsent(long businessId, Long storeId, long sourceRecordId, long cashFlowEventId,
			String paymentChannel, LocalDate salesDate, long grossAmount, long deductionAmount,
			long expectedNetAmount, LocalDate expectedOn, String publicId, Instant now) {
		OffsetDateTime at = now.atOffset(ZoneOffset.UTC);
		return jdbc.update("""
				INSERT INTO financial.settlement_expectation (
				    business_id, source_record_id, cash_flow_event_id, payment_channel,
				    sales_date, gross_amount, deduction_amount, expected_net_amount,
				    expected_settlement_at, settlement_status, created_at, updated_at,
				    store_id, public_id)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', ?, ?, ?, ?)
				ON CONFLICT (cash_flow_event_id) DO NOTHING
				""",
				businessId, sourceRecordId, cashFlowEventId, paymentChannel,
				salesDate, grossAmount, deductionAmount, expectedNetAmount,
				// 예정일의 KST 자정. 이벤트의 expected_at 과 같은 순간이어야 한다.
				expectedOn.atStartOfDay(SettlementEvidenceReader.ZONE).toOffsetDateTime(),
				at, at, storeId, publicId);
	}
}
