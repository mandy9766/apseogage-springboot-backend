package com.ssafy.apseogage.simulation.optimization.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link SearchSpaceTrimmer} — 결정론적 Backend 탐색공간 축소
 * (Spec 2026-09-18-optimization-search-capacity §6, V2: Spec 2026-09-24-search-v2-reduction-and-top10-ranking §4).
 *
 * <p>2026-09-24 요구사항 변경(FR-OPT-003)으로 쌍별 값이 "같이 놓은 미달 − 각자 단독 미달"(추가분)에서
 * "같이 놓은 해당 월 여유액"으로 바뀌었다. 예전 {@code conflict*} 테스트는 그 정의로 바꿨다.
 *
 * <p>점수는 {@link CardMonthScorer}가 실제 엔진으로 내므로, 여기서는 <b>카드 대신 현금흐름
 * entry 를 직접 만들어</b> 원하는 미달 구조를 세운다. 기준선은 매달 1,000만 매출 · 개시 잔액
 * 1,000만이고, 지키기형 목표선은 매출의 10%(=100만)다 — 지출을 그보다 크게 넣으면 그 달에
 * 목표 미달이 잡힌다.
 */
class SearchSpaceTrimmerTest {

	private static final LocalDate BASE = LocalDate.of(2026, 9, 1);
	private static final YearMonth BASE_MONTH = YearMonth.of(2026, 9);
	private static final YearMonth LATEST_COVERED = BASE_MONTH.plusMonths(11);

	private static final YearMonth AUG = YearMonth.of(2026, 8);
	private static final YearMonth SEP = YearMonth.of(2026, 9);
	private static final YearMonth OCT = YearMonth.of(2026, 10);
	private static final YearMonth NOV = YearMonth.of(2026, 11);
	private static final YearMonth DEC = YearMonth.of(2026, 12);

	// ── ② 쌍별 여유액 ───────────────────────────────────────────────────────

	@Test
	@DisplayName("같은 달 두 카드의 쌍별 값은 '둘을 함께 놓은 해당 월 여유액'이다")
	void pairIsMarginOfBothTogether() {
		Fixture f = new Fixture();
		f.card("card_a", Map.of(DEC, 6_000_000L));
		f.card("card_b", Map.of(DEC, 6_000_000L));

		var table = SearchSpaceTrimmer.pairTable(f.alive(), f.input(100));
		long pair = table.get(DEC).get("card_a").get("card_b");

		long together = f.marginOf(List.of(entry(DEC, 6_000_000L), entry(DEC, 6_000_000L)), DEC);
		assertThat(pair).isEqualTo(together);
		assertThat(pair)
				.as("혼자서는 감당되는 지출도 둘이 겹치면 목표 아래로 내려간다")
				.isNegative();
	}

	@Test
	@DisplayName("쌍별 표는 대칭이다 — 어느 쪽에서 조회해도 같은 값이다")
	void pairIsSymmetric() {
		Fixture f = new Fixture();
		f.card("card_a", Map.of(DEC, 6_000_000L));
		f.card("card_b", Map.of(DEC, 7_000_000L));

		var table = SearchSpaceTrimmer.pairTable(f.alive(), f.input(100));

		assertThat(table.get(DEC).get("card_a").get("card_b"))
				.isEqualTo(table.get(DEC).get("card_b").get("card_a"));
	}

	@Test
	@DisplayName("서로 다른 달에 있는 두 카드는 짝이 아니다")
	void differentMonthsAreNotPairs() {
		Fixture f = new Fixture();
		f.card("card_a", Map.of(OCT, 6_000_000L));
		f.card("card_b", Map.of(DEC, 6_000_000L));

		var table = SearchSpaceTrimmer.pairTable(f.alive(), f.input(100));

		assertThat(table)
				.as("한 달에 카드가 하나뿐이면 그 달에는 쌍 자체가 없다")
				.isEmpty();
	}

	// ── 설계 원문 골든 (2026-09-24 경우의 수 V2 문서 예시) ─────────────────────

	/**
	 * 설계 문서 예시를 그대로 세운다. 카드를 놓기 전 유보 목표 대비 여유액은 8월 +480만, 9월 +500만,
	 * 10월 +450만, 11월 +460만, 12월 +800만이다(V8, 비율 0.2 → 기준 순현금 600/625/562.5/575/1,000만).
	 * 카드 효과는 문서 ① 표의 단독 여유액이 나오도록 역산한 지출이다.
	 */
	private static GoldenFixture designExample() {
		GoldenFixture g = new GoldenFixture();
		g.card("인테리어", Map.of(OCT, 3_500_000L, NOV, 3_900_000L, DEC, 7_000_000L));
		g.card("아르바이트", Map.of(OCT, 1_800_000L, NOV, 1_150_000L, DEC, 4_500_000L));
		g.card("키오스크", Map.of(OCT, 900_000L, NOV, 800_000L, DEC, 4_000_000L));
		g.card("광고", Map.of(AUG, 1_000_000L, SEP, 1_000_000L));
		return g;
	}

	@Test
	@DisplayName("골든 — 단독 여유액이 설계 문서 ① 표와 원 단위로 일치한다")
	void goldenSoloMarginsMatchDesignTable() {
		GoldenFixture g = designExample();

		assertThat(g.solo("인테리어", OCT)).isEqualTo(1_000_000L);
		assertThat(g.solo("인테리어", NOV)).isEqualTo(700_000L);
		assertThat(g.solo("인테리어", DEC)).isEqualTo(1_000_000L);
		assertThat(g.solo("아르바이트", OCT)).isEqualTo(2_700_000L);
		assertThat(g.solo("아르바이트", NOV)).isEqualTo(3_450_000L);
		assertThat(g.solo("아르바이트", DEC)).isEqualTo(3_500_000L);
		assertThat(g.solo("키오스크", OCT)).isEqualTo(3_600_000L);
		assertThat(g.solo("키오스크", NOV)).isEqualTo(3_800_000L);
		assertThat(g.solo("키오스크", DEC)).isEqualTo(4_000_000L);
		assertThat(g.solo("광고", AUG)).isEqualTo(3_800_000L);
		assertThat(g.solo("광고", SEP)).isEqualTo(4_000_000L);
	}

	@Test
	@DisplayName("골든 — 쌍별 여유액 9칸이 설계 문서 ② 표와 원 단위로 일치하고, 광고는 짝이 없다")
	void goldenPairMarginsMatchDesignTable() {
		GoldenFixture g = designExample();

		var table = SearchSpaceTrimmer.pairTable(g.alive(), g.input(1_000_000));

		assertThat(table.get(OCT).get("인테리어").get("아르바이트")).isEqualTo(-800_000L);
		assertThat(table.get(NOV).get("인테리어").get("아르바이트")).isEqualTo(-450_000L);
		assertThat(table.get(DEC).get("인테리어").get("아르바이트")).isEqualTo(-3_500_000L);
		assertThat(table.get(OCT).get("인테리어").get("키오스크")).isEqualTo(100_000L);
		assertThat(table.get(NOV).get("인테리어").get("키오스크")).isEqualTo(-100_000L);
		assertThat(table.get(DEC).get("인테리어").get("키오스크")).isEqualTo(-3_000_000L);
		assertThat(table.get(OCT).get("아르바이트").get("키오스크")).isEqualTo(1_800_000L);
		assertThat(table.get(NOV).get("아르바이트").get("키오스크")).isEqualTo(2_650_000L);
		assertThat(table.get(DEC).get("아르바이트").get("키오스크")).isEqualTo(-500_000L);
		assertThat(table)
				.as("광고의 8·9월 후보는 같은 달 짝이 없다")
				.doesNotContainKeys(AUG, SEP);
	}

	@Test
	@DisplayName("골든 — 첫 제거는 인테리어@12월이다 (점수 하위 3개 중 대체 감소액 0원)")
	void goldenFirstRemovalIsInterior12() {
		GoldenFixture g = designExample();

		// 3×3×3×2 = 54 → 한 번 빼면 목표(53) 이하가 된다.
		var result = SearchSpaceTrimmer.trim(g.input(53));

		assertThat(result.removedSlots()).isEqualTo(1);
		assertThat(result.monthsByCard().get("인테리어")).containsExactlyInAnyOrder(OCT, NOV);
		assertThat(result.monthsByCard().get("아르바이트")).containsExactlyInAnyOrder(OCT, NOV, DEC);
		assertThat(result.monthsByCard().get("키오스크")).containsExactlyInAnyOrder(OCT, NOV, DEC);
		assertThat(result.monthsByCard().get("광고")).containsExactlyInAnyOrder(AUG, SEP);
	}

	@Test
	@DisplayName("골든 — 후보 점수 11개가 설계 문서 ② 점수표와 원 단위로 일치한다 (음수 합 / 최솟값 / 단독)")
	void goldenCandidateScoresMatchDesignTable() {
		GoldenFixture g = designExample();
		var alive = g.alive();
		var input = g.input(53);
		var pairs = SearchSpaceTrimmer.pairTable(alive, input);

		assertThat(SearchSpaceTrimmer.candidateScore("인테리어", OCT, alive, pairs, input)).isEqualTo(-800_000L);
		assertThat(SearchSpaceTrimmer.candidateScore("인테리어", NOV, alive, pairs, input)).isEqualTo(-550_000L);
		assertThat(SearchSpaceTrimmer.candidateScore("인테리어", DEC, alive, pairs, input)).isEqualTo(-6_500_000L);
		assertThat(SearchSpaceTrimmer.candidateScore("아르바이트", OCT, alive, pairs, input)).isEqualTo(-800_000L);
		assertThat(SearchSpaceTrimmer.candidateScore("아르바이트", NOV, alive, pairs, input)).isEqualTo(-450_000L);
		assertThat(SearchSpaceTrimmer.candidateScore("아르바이트", DEC, alive, pairs, input)).isEqualTo(-4_000_000L);
		assertThat(SearchSpaceTrimmer.candidateScore("키오스크", OCT, alive, pairs, input))
				.as("짝이 모두 양수면 최솟값(+10만, +180만 중 +10만)")
				.isEqualTo(100_000L);
		assertThat(SearchSpaceTrimmer.candidateScore("키오스크", NOV, alive, pairs, input)).isEqualTo(-100_000L);
		assertThat(SearchSpaceTrimmer.candidateScore("키오스크", DEC, alive, pairs, input)).isEqualTo(-3_500_000L);
		assertThat(SearchSpaceTrimmer.candidateScore("광고", AUG, alive, pairs, input))
				.as("같은 달 짝이 없으면 단독 여유액")
				.isEqualTo(3_800_000L);
		assertThat(SearchSpaceTrimmer.candidateScore("광고", SEP, alive, pairs, input)).isEqualTo(4_000_000L);
	}

	@Test
	@DisplayName("골든 — 제거 후보 3개와 대체 감소액이 설계 문서 ③ 표와 일치한다 (0 / 5만 / 20만)")
	void goldenRemovalCandidatesMatchDesignTable() {
		GoldenFixture g = designExample();
		var alive = g.alive();
		var input = g.input(53);

		var candidates = SearchSpaceTrimmer.removalCandidates(alive, SearchSpaceTrimmer.pairTable(alive, input), input);

		assertThat(candidates).containsExactly(
				new SearchSpaceTrimmer.Scored(new SearchSpaceTrimmer.Slot("인테리어", DEC), -6_500_000L, 0L),
				new SearchSpaceTrimmer.Scored(new SearchSpaceTrimmer.Slot("아르바이트", DEC), -4_000_000L, 50_000L),
				new SearchSpaceTrimmer.Scored(new SearchSpaceTrimmer.Slot("키오스크", DEC), -3_500_000L, 200_000L));
	}

	/**
	 * A등급 월이 없는 카드에는 전개 불가 월이 남는다. 그 월의 점수는 자리표시자라 여유액을 모른다 —
	 * 0원으로 가장하지 않고(BR-007) 가장 먼저 지운다. 예전에는 자리표시자의 0원 때문에 전개 불가 월이
	 * "최선 월"이 되어 계산 가능한 월이 지워질 수 있었다(2026-09-24 리뷰 M-1).
	 */
	@Test
	@DisplayName("전개 불가 월은 여유액이 커 보여도 가장 먼저 지운다 — 0원으로 가장하지 않는다")
	void unresolvedMonthIsRemovedFirst() {
		Fixture f = new Fixture();
		f.card("card_a", Map.of(OCT, 90_000_000L, DEC, 100_000L)); // 10월 Cash Gap, 12월은 여유가 커 보인다
		f.unresolved("card_a", DEC); // 12월은 전개가 온전하지 않다 — A등급이 하나도 없어 둘 다 남는다

		var result = SearchSpaceTrimmer.trim(f.input(1));

		assertThat(result.monthsByCard().get("card_a")).containsExactly(OCT);
	}

	@Test
	@DisplayName("점수·감소액이 전부 같으면 카드 ID → 월 순으로 지우고, 두 번 돌려도 같다 (NFR-002)")
	void allTiesBreakByCardThenMonthDeterministically() {
		var first = SearchSpaceTrimmer.trim(symmetricPair().input(3));
		var second = SearchSpaceTrimmer.trim(symmetricPair().input(3));

		assertThat(first.removedSlots()).isEqualTo(1);
		assertThat(first.monthsByCard().get("card_a")).containsExactly(NOV);
		assertThat(first.monthsByCard().get("card_b")).containsExactlyInAnyOrder(OCT, NOV);
		assertThat(second.monthsByCard()).isEqualTo(first.monthsByCard());
	}

	private static Fixture symmetricPair() {
		Fixture f = new Fixture();
		f.card("card_a", Map.of(OCT, 1_000_000L, NOV, 1_000_000L));
		f.card("card_b", Map.of(OCT, 1_000_000L, NOV, 1_000_000L));
		return f;
	}

	@Test
	@DisplayName("미달이 전혀 없어도 여유액으로 구분해 지운다 — 카드 ID 순으로 아무 슬롯이나 지우지 않는다")
	void distinguishesSlotsWithoutAnyShortfall() {
		GoldenFixture g = new GoldenFixture();
		// 모든 단독·쌍별 여유액이 양수다(미달 0). 예전 규칙이면 전부 0점이라 card_a@10월을 지웠다.
		g.card("card_a", Map.of(OCT, 1_000_000L, NOV, 100_000L));   // 단독 3.5M / 4.5M → 최선 11월
		g.card("card_b", Map.of(OCT, 100_000L, NOV, 3_000_000L));   // 단독 4.4M / 1.6M → 최선 10월
		// 쌍별: 10월 3.4M, 11월 1.5M → 하위 3개 a@11(1.5M, 감소 1.0M), b@11(1.5M, 감소 0), a@10(3.4M, 감소 0)

		var result = SearchSpaceTrimmer.trim(g.input(3));

		assertThat(result.removedSlots()).isEqualTo(1);
		assertThat(result.monthsByCard().get("card_a")).containsExactlyInAnyOrder(OCT, NOV);
		assertThat(result.monthsByCard().get("card_b"))
				.as("감소 0원이면서 점수가 가장 낮은 b@11월이 지워진다")
				.containsExactly(OCT);
	}

	// ── ① 등급 ─────────────────────────────────────────────────────────────

	@Test
	@DisplayName("A등급이 있으면 B등급(Cash Gap 나는 달)을 뺀다")
	void dropsGradeBWhenGradeAExists() {
		Fixture f = new Fixture();
		// 12월에 개시 잔액(1,000만)을 훌쩍 넘는 지출 — 그 달 잔액이 음수가 되어 Cash Gap 이다.
		f.card("card_a", Map.of(OCT, 500_000L, DEC, 90_000_000L));

		var result = SearchSpaceTrimmer.trim(f.input(1));

		assertThat(result.monthsByCard().get("card_a")).containsExactly(OCT);
		assertThat(result.removedSlots()).isEqualTo(1);
	}

	/**
	 * <b>이 테스트가 "기간 넘치는 달을 막지 않는다"를 고정한다.</b> 지금이 1월이고 "광고 3개월
	 * 집행" 카드를 12월에 놓으면 효과가 계산 기간 밖으로 나간다. 그렇다고 12월을 후보에서
	 * 지우면 그 카드를 놓을 데가 없어진다 — 대안이 있을 때만 뺀다.
	 */
	@Test
	@DisplayName("A등급이 하나도 없으면 B등급을 그대로 둔다 — 놓을 데가 없어지면 안 된다")
	void keepsGradeBWhenNoGradeAExists() {
		Fixture f = new Fixture();
		f.card("card_a", Map.of(OCT, 90_000_000L, DEC, 95_000_000L)); // 둘 다 Cash Gap
		f.unresolved("card_a", DEC); // 게다가 12월은 전개도 온전하지 않다(기간 밖)

		var result = SearchSpaceTrimmer.trim(f.input(2));

		assertThat(result.monthsByCard().get("card_a"))
				.as("전부 나쁜 달이어도 후보를 통째로 비우지 않는다")
				.containsExactlyInAnyOrder(OCT, DEC);
		assertThat(result.removedSlots()).isZero();
	}

	// ── ③ 그리디 ───────────────────────────────────────────────────────────

	@Test
	@DisplayName("카드당 마지막 1개는 빼지 않는다 — 목표에 못 미쳐도 멈춘다")
	void neverRemovesTheLastMonthOfACard() {
		Fixture f = new Fixture();
		f.card("card_a", Map.of(OCT, 500_000L, DEC, 600_000L));
		f.card("card_b", Map.of(OCT, 500_000L, DEC, 600_000L));

		// 목표 0 — 아무리 빼도 닿을 수 없다. 카드당 1개씩 남고 N=1 에서 멈춰야 한다.
		var result = SearchSpaceTrimmer.trim(f.input(0));

		assertThat(result.monthsByCard().get("card_a")).hasSize(1);
		assertThat(result.monthsByCard().get("card_b")).hasSize(1);
		assertThat(result.removedSlots()).isEqualTo(2);
		assertThat(result.reachedTarget())
				.as("목표에 못 닿았음을 사실대로 알린다 — 호출자는 그래도 거절하지 않는다")
				.isFalse();
	}

	@Test
	@DisplayName("목표에 닿으면 즉시 멈춘다 — 필요 이상으로 자르지 않는다")
	void stopsAsSoonAsTargetIsReached() {
		Fixture f = new Fixture();
		f.card("card_a", Map.of(OCT, 500_000L, NOV, 550_000L, DEC, 600_000L));
		f.card("card_b", Map.of(OCT, 500_000L, NOV, 550_000L, DEC, 600_000L));

		var result = SearchSpaceTrimmer.trim(f.input(4)); // 3×3=9 → 목표 4 이하

		long n = (long) result.monthsByCard().get("card_a").size()
				* result.monthsByCard().get("card_b").size();
		assertThat(n).isLessThanOrEqualTo(4);
		assertThat(result.removedSlots())
				.as("9 → 6 → 3. 두 번 빼면 목표 아래라 세 번째는 안 뺀다")
				.isEqualTo(2);
		assertThat(result.reachedTarget()).isTrue();
	}

	@Test
	@DisplayName("n-floor 밑으로는 줄이지 않는다 — 목표가 그보다 낮아도")
	void neverTrimsBelowFloor() {
		Fixture f = new Fixture();
		f.card("card_a", Map.of(OCT, 500_000L, NOV, 550_000L, DEC, 600_000L));
		f.card("card_b", Map.of(OCT, 500_000L, NOV, 550_000L, DEC, 600_000L));

		var result = SearchSpaceTrimmer.trim(f.input(1, 9)); // 목표 1, 하한 9 — 9 에서 멈춘다

		assertThat(result.removedSlots()).isZero();
		assertThat(result.reachedTarget()).isFalse();
	}

	@Test
	@DisplayName("같은 입력을 두 번 줄이면 완전히 같은 결과가 나온다 (NFR-002)")
	void isDeterministic() {
		var first = SearchSpaceTrimmer.trim(crowdedDecember().input(8));
		var second = SearchSpaceTrimmer.trim(crowdedDecember().input(8));

		assertThat(second.monthsByCard()).isEqualTo(first.monthsByCard());
		assertThat(second.removedSlots()).isEqualTo(first.removedSlots());
	}

	@Test
	@DisplayName("줄인 뒤에도 카드 순서가 유지된다 — 열거 순서가 흔들리면 결정론이 깨진다")
	void preservesCardOrder() {
		var result = SearchSpaceTrimmer.trim(crowdedDecember().input(8));

		assertThat(result.monthsByCard().keySet())
				.as("입력 순서 그대로여야 한다 — 사전순이 아니다. Map.copyOf 를 쓰면 해시 순서가 되어 깨진다")
				.containsExactly("card_interior", "card_staff", "card_ad");
	}

	/**
	 * <b>"12월밖에 없는 인테리어" 시나리오.</b> 제일 큰 지출인데 놓을 데가 12월뿐이라 못 뺀다.
	 * 그러면 12월은 어떤 조합에서도 인테리어가 차지하므로, 다른 카드들의 12월 슬롯은 혼잡
	 * 기여가 커져 먼저 밀려나야 한다 — 움직일 수 없는 카드를 중심으로 나머지가 비켜 준다.
	 */
	@Test
	@DisplayName("못 움직이는 카드는 자리를 지키고 움직일 수 있는 카드가 그 달을 비운다")
	void immovableCardKeepsItsMonthAndOthersMoveAway() {
		Fixture f = new Fixture();
		f.card("card_interior", Map.of(DEC, 8_000_000L)); // 12월 고정, 덩치 제일 큼
		f.card("card_staff", Map.of(OCT, 3_000_000L, DEC, 3_000_000L));
		f.card("card_ad", Map.of(NOV, 2_000_000L, DEC, 2_000_000L));

		var result = SearchSpaceTrimmer.trim(f.input(1));

		assertThat(result.monthsByCard().get("card_interior")).containsExactly(DEC);
		assertThat(result.monthsByCard().get("card_staff")).containsExactly(OCT);
		assertThat(result.monthsByCard().get("card_ad")).containsExactly(NOV);
	}

	private static Fixture crowdedDecember() {
		Fixture f = new Fixture();
		f.card("card_interior", Map.of(OCT, 8_000_000L, DEC, 8_000_000L));
		f.card("card_staff", Map.of(OCT, 3_000_000L, NOV, 3_000_000L, DEC, 3_000_000L));
		f.card("card_ad", Map.of(NOV, 2_000_000L, DEC, 2_000_000L));
		return f;
	}

	// ── fixture ────────────────────────────────────────────────────────────

	private static CashflowEntry entry(YearMonth month, long outflow) {
		return new CashflowEntry(month.atDay(15), Money.of(-outflow), CashflowEntry.Origin.SCENARIO);
	}

	/**
	 * 카드마다 (월 → 그 달 지출액)을 주면 전개 결과·단독 점수를 실제 {@link CardMonthScorer}로
	 * 만들어 {@link SearchSpaceTrimmer.Input}을 조립한다. 카드 추가 순서가 그대로 열거 순서다.
	 */
	private static final class Fixture {

		private final Map<String, List<YearMonth>> months = new LinkedHashMap<>();
		private final Map<String, Map<YearMonth, List<CashflowEntry>>> entries = new LinkedHashMap<>();
		private final Map<String, Map<YearMonth, CardMonthScore>> scores = new LinkedHashMap<>();
		private final Map<String, Set<YearMonth>> unresolved = new LinkedHashMap<>();

		void card(String cardId, Map<YearMonth, Long> outflowByMonth) {
			List<YearMonth> ordered = new ArrayList<>(outflowByMonth.keySet());
			ordered.sort(null);
			Map<YearMonth, List<CashflowEntry>> byMonth = new LinkedHashMap<>();
			Map<YearMonth, CardMonthScore> scoreByMonth = new LinkedHashMap<>();
			List<YearMonth> ranked = new ArrayList<>();
			for (YearMonth month : ordered) {
				List<CashflowEntry> cashflows = List.of(entry(month, outflowByMonth.get(month)));
				byMonth.put(month, cashflows);
				scoreByMonth.put(month, score(cashflows, month));
				ranked.add(month);
			}
			// rankMonths 와 같은 순서로 정렬한다 — Cash Gap 없는 달 먼저, 그다음 미달 적은 순.
			ranked.sort((a, b) -> {
				CardMonthScore sa = scoreByMonth.get(a);
				CardMonthScore sb = scoreByMonth.get(b);
				int byGap = Boolean.compare(sa.hasCashGap(), sb.hasCashGap());
				if (byGap != 0) {
					return byGap;
				}
				int byRisk = Long.compare(risk(sa), risk(sb));
				return byRisk != 0 ? byRisk : a.compareTo(b);
			});
			months.put(cardId, ranked);
			entries.put(cardId, byMonth);
			scores.put(cardId, scoreByMonth);
			unresolved.put(cardId, new LinkedHashSet<>());
		}

		void unresolved(String cardId, YearMonth month) {
			unresolved.get(cardId).add(month);
		}

		Map<String, List<YearMonth>> alive() {
			Map<String, List<YearMonth>> copy = new LinkedHashMap<>();
			months.forEach((k, v) -> copy.put(k, new ArrayList<>(v)));
			return copy;
		}

		SearchSpaceTrimmer.Input input(long targetN) {
			return input(targetN, 0);
		}

		SearchSpaceTrimmer.Input input(long targetN, long floorN) {
			return new SearchSpaceTrimmer.Input(alive(), scores, unresolved, entries,
					baselineInput(), keepReserve(), flatRevenue(), null, Money.ZERO, targetN, floorN);
		}

		long marginOf(List<CashflowEntry> cashflows, YearMonth month) {
			return score(cashflows, month).placementMonthMargin().won();
		}

		private static CardMonthScore score(List<CashflowEntry> cashflows, YearMonth month) {
			return CardMonthScorer.score(baselineInput(), cashflows, keepReserve(), flatRevenue(), null, Money.ZERO,
					month);
		}

		/** 열거 순서용 정렬 기준 — {@code OptimizationJobExecutor.rankMonths} 처럼 12개월 미달 합계로 줄 세운다. */
		private static long risk(CardMonthScore score) {
			if (score.evaluable() && score.shortfallTotal() != null) {
				return score.shortfallTotal().won();
			}
			Money buffer = score.minimumCashBuffer();
			return buffer != null && buffer.isNegative() ? -buffer.won() : 0L;
		}
	}

	private static MonthlyProjectionInput baselineInput() {
		return new MonthlyProjectionInput(
				1L, 1L, BASE, BASE, Money.of(10_000_000L), Money.of(10_000_000L), Money.ZERO, Money.ZERO,
				Money.of(500_000L), null, LATEST_COVERED.atEndOfMonth(), "HIGH", List.of(), List.of());
	}

	private static OperatingPolicy keepReserve() {
		return new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE, new BigDecimal("0.10"),
				"BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");
	}

	private static List<Money> flatRevenue() {
		List<Money> revenue = new ArrayList<>(12);
		for (int i = 0; i < 12; i++) {
			revenue.add(Money.of(10_000_000L));
		}
		return revenue;
	}

	/**
	 * 설계 문서 예시용 V8 픽스처 — 기준월 2026-07, 월별 기준 순현금흐름을 직접 넣어 8~12월의 카드 전
	 * 여유액을 +480/+500/+450/+460/+800만으로 만든다. 개시 잔액이 커서 Cash Gap 은 없다(⓪ 등급 무관).
	 */
	private static final class GoldenFixture {

		private static final LocalDate GOLDEN_BASE = LocalDate.of(2026, 7, 1);
		private static final BigDecimal RATIO = new BigDecimal("0.20");
		private static final Map<YearMonth, Long> NET = Map.of(
				AUG, 6_000_000L, SEP, 6_250_000L, OCT, 5_625_000L, YearMonth.of(2026, 11), 5_750_000L,
				DEC, 10_000_000L);

		private final Map<String, List<YearMonth>> months = new LinkedHashMap<>();
		private final Map<String, Map<YearMonth, List<CashflowEntry>>> entries = new LinkedHashMap<>();
		private final Map<String, Map<YearMonth, CardMonthScore>> scores = new LinkedHashMap<>();
		private final Map<String, Set<YearMonth>> unresolved = new LinkedHashMap<>();

		void card(String cardId, Map<YearMonth, Long> outflowByMonth) {
			List<YearMonth> ordered = new ArrayList<>(outflowByMonth.keySet());
			ordered.sort(null);
			Map<YearMonth, List<CashflowEntry>> byMonth = new LinkedHashMap<>();
			Map<YearMonth, CardMonthScore> scoreByMonth = new LinkedHashMap<>();
			for (YearMonth month : ordered) {
				List<CashflowEntry> cashflows = List.of(entry(month, outflowByMonth.get(month)));
				byMonth.put(month, cashflows);
				scoreByMonth.put(month, CardMonthScorer.score(
						baseline(), cashflows, policy(), null, baselineNetCashflow(), Money.ZERO, month));
			}
			months.put(cardId, ordered);
			entries.put(cardId, byMonth);
			scores.put(cardId, scoreByMonth);
			unresolved.put(cardId, new LinkedHashSet<>());
		}

		long solo(String cardId, YearMonth month) {
			return scores.get(cardId).get(month).placementMonthMargin().won();
		}

		Map<String, List<YearMonth>> alive() {
			Map<String, List<YearMonth>> copy = new LinkedHashMap<>();
			months.forEach((k, v) -> copy.put(k, new ArrayList<>(v)));
			return copy;
		}

		SearchSpaceTrimmer.Input input(long targetN) {
			return new SearchSpaceTrimmer.Input(alive(), scores, unresolved, entries,
					baseline(), policy(), null, baselineNetCashflow(), Money.ZERO, targetN, 0);
		}

		private static OperatingPolicy policy() {
			return new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE, RATIO,
					"BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V8_20260924");
		}

		/** 기준월(7월)부터 12칸. 8~12월은 NET, 나머지는 500만. */
		private static List<Money> baselineNetCashflow() {
			List<Money> net = new ArrayList<>(12);
			for (int i = 0; i < 12; i++) {
				net.add(Money.of(NET.getOrDefault(YearMonth.from(GOLDEN_BASE).plusMonths(i), 5_000_000L)));
			}
			return net;
		}

		private static MonthlyProjectionInput baseline() {
			List<CashflowEntry> inflows = new ArrayList<>();
			for (int i = 0; i < 12; i++) {
				YearMonth month = YearMonth.from(GOLDEN_BASE).plusMonths(i);
				inflows.add(new CashflowEntry(month.atDay(10),
						Money.of(NET.getOrDefault(month, 5_000_000L)), CashflowEntry.Origin.PLANNED));
			}
			return new MonthlyProjectionInput(
					1L, 1L, GOLDEN_BASE, GOLDEN_BASE, Money.of(100_000_000L), Money.of(100_000_000L), Money.ZERO,
					Money.ZERO, Money.ZERO, null, YearMonth.from(GOLDEN_BASE).plusMonths(11).atEndOfMonth(), "HIGH",
					List.of(), inflows);
		}
	}
}
