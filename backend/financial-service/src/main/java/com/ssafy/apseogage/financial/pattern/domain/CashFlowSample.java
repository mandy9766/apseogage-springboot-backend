package com.ssafy.apseogage.financial.pattern.domain;

import java.time.LocalDate;
import com.ssafy.apseogage.financial.common.text.MerchantNameNormalizer;
import java.util.Objects;

/**
 * 탐지에 넣는 거래 하나 (FR-NORM-001, FR-NORM-004).
 *
 * <p>{@code financial.cash_flow_event} 한 행에서 <b>탐지에 필요한 것만</b> 뽑은 값이다.
 * Entity 가 아니다 — 도메인이 JPA·DB 를 모르게 유지하면 단위 테스트에 컨테이너가 필요
 * 없고, FR-NORM-004 의 재현성을 픽스처로 증명할 수 있다.
 *
 * <h2>세 개의 boolean 은 무엇인가</h2>
 * 컬럼을 그대로 옮긴 것이며, 탐지 대상을 고르는 규칙이 각각 다른 요구사항에서 온다.
 * 셋을 하나로 합치지 않는 이유는 어느 규칙 때문에 걸러졌는지 테스트가 구분해야 하기
 * 때문이다.
 *
 * <ul>
 *   <li>{@code observed} — {@code flow_status = 'OBSERVED'} 인가. 예정·계획·시나리오
 *       금액에서 반복을 찾으면 예측에서 예측을 만드는 순환이 된다
 *   <li>{@code affectsCashBalance} — BR-001. POS 매출은 매출 발생 정보이며 계좌 현금
 *       유입이 아니다. 이것을 반복 유입으로 잡으면 같은 돈을 두 번 센다
 *   <li>{@code excluded} — FR-DATA-013 으로 사용자가 분석에서 제외한 거래다. 제외한
 *       개인 지출이 평균에 섞이면 사용자가 검산할 수 없다
 * </ul>
 *
 * <p>{@code flow_status} 를 enum 이 아니라 boolean 으로 받는 것은 임시다.
 * {@code CASH_FLOW_EVENT} 는 {@code transaction/} 소유이므로(그 폴더 README) 상태 enum
 * 도 그쪽이 정의한다. 아직 비어 있어서 여기서 만들지 않았다 — 만들면 소유가 뒤바뀐다.
 *
 * @param cashFlowEventId         근거 거래로 되돌려줄 내부 식별자 (FR-NORM-005)
 * @param businessId              사업자
 * @param storeId                 매장. 사업자 공용이면 {@code null}
 * @param direction               현금 이동 방향
 * @param amount                  원 단위 정수 <b>절댓값</b>. 음수를 넣지 않는다 (FR-NORM-003)
 * @param occurredOn              발생일. {@code occurred_at} 의 날짜 부분
 * @param merchantNameNormalized  정규화된 상대방명. {@code null} 이면 묶을 수 없다
 * @param description             적요. 분류 판정에 쓴다 (Spec 구현 범위 2 — 이번 범위 아님)
 * @param observed                {@code flow_status = 'OBSERVED'}
 * @param affectsCashBalance      {@code affects_cash_balance}
 * @param excluded                {@code is_excluded}
 */
public record CashFlowSample(
		long cashFlowEventId,
		long businessId,
		Long storeId,
		Direction direction,
		long amount,
		LocalDate occurredOn,
		String merchantNameNormalized,
		String description,
		boolean observed,
		boolean affectsCashBalance,
		boolean excluded) {

	public CashFlowSample {
		merchantNameNormalized = MerchantNameNormalizer.normalize(merchantNameNormalized);
		Objects.requireNonNull(direction, "direction");
		Objects.requireNonNull(occurredOn, "occurredOn");
		if (amount < 0L) {
			throw new IllegalArgumentException(
					"금액은 절댓값이다. 방향은 direction 으로 표현한다 (FR-NORM-003): " + amount);
		}
	}

	/**
	 * 탐지 대상인가 (BR-001, FR-DATA-013).
	 *
	 * <p>상대방명이 없으면 묶을 수 없으므로 여기서 걸러낸다. 상대방을 모르는 거래끼리
	 * 묶으면 아무 관계 없는 지출이 하나의 반복으로 보인다.
	 *
	 * <p>방향은 여기서 보지 않는다. 유출만 다룬다는 것은 탐지 정책이며
	 * {@link RecurringDetector} 가 판단한다.
	 */
	public boolean eligibleForDetection() {
		return observed
				&& affectsCashBalance
				&& !excluded
				&& merchantNameNormalized != null
				&& !merchantNameNormalized.isBlank();
	}

	/** 이 거래가 속할 묶음. {@link #eligibleForDetection()} 이 참일 때만 부른다. */
	public MerchantGroup group() {
		return new MerchantGroup(businessId, storeId, direction, merchantNameNormalized);
	}
}
