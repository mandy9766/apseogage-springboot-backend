package com.ssafy.apseogage.simulation.reevaluation;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.reevaluation.domain.ScenarioRiskChange;
import com.ssafy.apseogage.simulation.reevaluation.domain.ScenarioRiskChange.Metrics;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@code SCENARIO_RISK_CHANGED} payload 규칙 (BE-041 §구현범위 7, OQ-048).
 *
 * <p>순수 도메인이라 컨테이너 없이 돈다. 확인하는 것:
 * <ul>
 *   <li>세 지표 중 하나라도 바뀌어야 발행 대상이다
 *   <li>{@code cashGapChange} 4값이 OQ-047 정의와 같다
 *   <li>payload 가 {@code docs/event-contract.md} 표와 필드·모양까지 일치한다
 *   <li>{@code severity} 를 만들지 않는다
 * </ul>
 */
class ScenarioRiskChangeTest {

	private static Metrics metrics(String verdict, Long balance, String cashGapMonth) {
		return Metrics.of("res_x", verdict, balance,
				cashGapMonth == null ? null : LocalDate.parse(cashGapMonth + "-01"));
	}

	@Nested
	@DisplayName("변화 판정 — 세 지표 중 하나라도 바뀌었는가")
	class Changed {

		@Test
		@DisplayName("세 지표가 전부 같으면 변화가 아니다")
		void allSameIsNotChanged() {
			ScenarioRiskChange change = new ScenarioRiskChange(
					metrics("SAFE", 3_200_000L, null),
					metrics("SAFE", 3_200_000L, null));

			assertThat(change.changed())
					.as("같은 알림 반복을 막는 1차 방어다 (OQ-048) — 여기서 걸러야 Notification 이 Cooldown 만으로 버티지 않는다")
					.isFalse();
		}

		@Test
		@DisplayName("판정만 바뀌어도 변화다")
		void verdictChange() {
			assertThat(new ScenarioRiskChange(
					metrics("SAFE", 3_200_000L, null),
					metrics("CASH_GAP", 3_200_000L, null)).changed()).isTrue();
		}

		@Test
		@DisplayName("최저 월말 잔액만 바뀌어도 변화다")
		void balanceChange() {
			assertThat(new ScenarioRiskChange(
					metrics("SAFE", 3_200_000L, null),
					metrics("SAFE", 900_000L, null)).changed()).isTrue();
		}

		@Test
		@DisplayName("돈 마르는 달만 바뀌어도 변화다")
		void cashGapChangeIsChange() {
			assertThat(new ScenarioRiskChange(
					metrics("CASH_GAP", 900_000L, "2027-01"),
					metrics("CASH_GAP", 900_000L, "2026-11")).changed()).isTrue();
		}

		@Test
		@DisplayName("전환 전 행처럼 잔액이 양쪽 다 null 이면 그 지표는 변화가 아니다")
		void bothNullBalanceIsNotChange() {
			assertThat(new ScenarioRiskChange(
					metrics("SAFE", null, null),
					metrics("SAFE", null, null)).changed()).isFalse();
		}
	}

	@Nested
	@DisplayName("변화량 2지표 (OQ-047 ①과 같은 어휘)")
	class Deltas {

		@Test
		@DisplayName("최저 월말 잔액 차이는 최신 − 이전이다. 줄었으면 음수")
		void balanceDelta() {
			assertThat(new ScenarioRiskChange(
					metrics("SAFE", 3_200_000L, null),
					metrics("SAFE", 900_000L, null)).minimumMonthEndBalanceDelta())
					.isEqualTo(-2_300_000L);
		}

		@Test
		@DisplayName("한쪽 잔액이 없으면 차이를 만들지 않는다 — 0 으로 보정하면 '안 변했다'는 거짓 신호가 된다")
		void balanceDeltaIsNullWhenEitherMissing() {
			assertThat(new ScenarioRiskChange(
					metrics("SAFE", null, null),
					metrics("SAFE", 900_000L, null)).minimumMonthEndBalanceDelta()).isNull();
		}

		@Test
		@DisplayName("없다가 생기면 APPEARED — 당장 조치가 필요하다는 가장 강한 신호다")
		void appeared() {
			assertThat(new ScenarioRiskChange(
					metrics("SAFE", 3_200_000L, null),
					metrics("CASH_GAP", -840_000L, "2027-01")).cashGapChange()).isEqualTo("APPEARED");
		}

		@Test
		@DisplayName("있다가 없어지면 RESOLVED")
		void resolved() {
			assertThat(new ScenarioRiskChange(
					metrics("CASH_GAP", -840_000L, "2027-01"),
					metrics("SAFE", 3_200_000L, null)).cashGapChange()).isEqualTo("RESOLVED");
		}

		@Test
		@DisplayName("달이 옮겨가면 MOVED")
		void moved() {
			assertThat(new ScenarioRiskChange(
					metrics("CASH_GAP", -840_000L, "2027-01"),
					metrics("CASH_GAP", -840_000L, "2026-11")).cashGapChange()).isEqualTo("MOVED");
		}

		@Test
		@DisplayName("양쪽 다 없거나 같은 달이면 NONE")
		void none() {
			assertThat(new ScenarioRiskChange(
					metrics("SAFE", 1L, null), metrics("SAFE", 1L, null)).cashGapChange())
					.isEqualTo("NONE");
			assertThat(new ScenarioRiskChange(
					metrics("CASH_GAP", 1L, "2027-01"), metrics("CASH_GAP", 1L, "2027-01")).cashGapChange())
					.isEqualTo("NONE");
		}
	}

	@Nested
	@DisplayName("payload — docs/event-contract.md 계약")
	class Payload {

		private Map<String, Object> payload() {
			ScenarioRiskChange change = new ScenarioRiskChange(
					Metrics.of("res_old", "SAFE", 3_200_000L, null),
					Metrics.of("res_new", "CASH_GAP", 900_000L, LocalDate.parse("2027-01-01")));
			return change.payload(42L, "scn_01", 5L, 19L, "SETTLEMENT_MATCHED");
		}

		@Test
		@DisplayName("계약의 필수 필드를 모두 담는다")
		void hasContractFields() {
			Map<String, Object> p = payload();

			assertThat(p).containsEntry("storeId", 42L)
					.containsEntry("scenarioId", "scn_01")
					.containsEntry("scenarioVersion", 5L)
					.containsEntry("twinVersion", 19L)
					.containsEntry("previousResultId", "res_old")
					.containsEntry("currentResultId", "res_new")
					.containsEntry("changeReason", "SETTLEMENT_MATCHED");
		}

		@Test
		@DisplayName("세 지표를 before/after 중첩 객체로 담고 cashGap 은 YYYY-MM 이다")
		void nestsMetrics() {
			Map<String, Object> p = payload();

			assertThat(p.get("verdict"))
					.as("risk_verdict 저장값을 그대로 싣는다 — 임의 매핑을 만들지 않는다")
					.isEqualTo(Map.of("before", "SAFE", "after", "CASH_GAP"));

			@SuppressWarnings("unchecked")
			Map<String, Object> balance = (Map<String, Object>) p.get("minimumMonthEndBalance");
			assertThat(balance).containsEntry("before", 3_200_000L)
					.containsEntry("after", 900_000L)
					.containsEntry("delta", -2_300_000L);

			@SuppressWarnings("unchecked")
			Map<String, Object> cashGap = (Map<String, Object>) p.get("cashGap");
			assertThat(cashGap).containsEntry("before", null)
					.as("DATE 를 월로 줄여 계약의 YYYY-MM 으로 낸다")
					.containsEntry("after", "2027-01")
					.containsEntry("change", "APPEARED");
		}

		@Test
		@DisplayName("severity 를 싣지 않는다 — 심각도 임계값은 Notification 소유다 (FR-ALERT-008/010)")
		void hasNoSeverity() {
			assertThat(payload()).doesNotContainKey("severity");
		}

		@Test
		@DisplayName("dedupKey 는 SCENARIO_RISK:{scenarioId}:twin{twinVersion} 이다")
		void dedupKeyFormat() {
			assertThat(payload()).containsEntry("dedupKey", "SCENARIO_RISK:scn_01:twin19");
			assertThat(ScenarioRiskChange.dedupKey("scn_99", 7L)).isEqualTo("SCENARIO_RISK:scn_99:twin7");
		}

		@Test
		@DisplayName("changeReason 은 선택 필드라 null 이어도 키는 남는다")
		void nullChangeReasonKeepsKey() {
			Map<String, Object> p = new ScenarioRiskChange(
					Metrics.of("res_old", "SAFE", 1L, null),
					Metrics.of("res_new", "CASH_GAP", 1L, null))
					.payload(42L, "scn_01", 5L, 19L, null);

			assertThat(p).containsKey("changeReason");
			assertThat(p.get("changeReason")).isNull();
		}
	}
}
