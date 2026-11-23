package com.ssafy.apseogage.financial.integration.infrastructure.config;

import com.ssafy.apseogage.financial.integration.domain.PaymentChannel;
import java.util.List;

/**
 * 정산 엑셀 헤더 → 개념 항목 대응표 (Mapping Profile).
 *
 * <p>카드사·배달사마다 열 이름이 다르고, 실제 파일 헤더를 아직 확보하지 못했다
 * (open-issues OI-002, OI-003). 그래서 파서에 열 이름을 <b>하드코딩하지 않고</b>
 * 설정으로 뺀다 — 샘플이 들어오면 코드를 고치지 않고 프로파일 한 줄을 추가한다.
 *
 * <p>기본값은 <b>비어 있다.</b> 프로파일이 없으면 파서는 "알려진 형식이 아니다" 로
 * 되돌린다. 추측한 열 이름을 넣어 두면 헤더가 우연히 맞는 순간 잘못된 열을 금액으로
 * 읽어 조용히 틀린다.
 *
 * <p>설정 예시 ({@code application-local.yml}) — 샘플 확보 후에 채운다:
 * <pre>
 * apseogage.integration.settlement.profiles:
 *   - name: "카드사A-정산예정"
 *     channel: CARD
 *     sales-date-column: "매출일자"
 *     gross-column: "매출금액"
 *     deduction-columns: ["가맹점수수료"]
 *     net-column: "입금액"
 *     settlement-date-column: "입금일"
 *     date-format: "yyyy-MM-dd"
 * </pre>
 *
 * @param deductionColumns 공제 성분 열들. 여러 개면 합계가 {@code deduction_amount} 이고
 *                         성분은 {@code event_metadata} 에 원본 열 이름 그대로 남는다
 * @param salesDateColumn 건별 파일일 때. 기간 집계 파일이면 비우고 period 열을 쓴다
 */
public record SettlementColumnProfile(
		String name,
		PaymentChannel channel,
		String salesDateColumn,
		String periodStartColumn,
		String periodEndColumn,
		String grossColumn,
		List<String> deductionColumns,
		String netColumn,
		String settlementDateColumn,
		String dateFormat) {

	/** 이 프로파일이 반드시 있어야 한다고 보는 열. 하나라도 없으면 이 파일이 아니다. */
	public List<String> requiredColumns() {
		List<String> required = new java.util.ArrayList<>();
		required.add(grossColumn);
		required.add(netColumn);
		required.add(settlementDateColumn);
		if (deductionColumns != null) {
			required.addAll(deductionColumns);
		}
		return required.stream().filter(c -> c != null && !c.isBlank()).toList();
	}
}
