package com.ssafy.apseogage.simulation.optimization.domain;

import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 탐색공간을 {@code targetN} 이하로 줄인다 — <b>결정론적 Backend 계산이다. AI 를 부르지 않는다</b>
 * (Spec 2026-09-18-optimization-search-capacity §6).
 *
 * <p><b>왜 AI 가 아닌가.</b> 2026-09-18 실측(gpt-4o-mini)에서 1.5조 조합이 2라운드 18.2초에
 * 20% 만 줄어 목표에 닿지 못했고, 같은 입력 재실행 편차가 약 1만 배였다. 조합 수는 카드별
 * 후보 수의 <b>곱</b>인데 모델이 곱셈 결과를 틀린다 — 카드당 개수를 Backend 가 지정해 주면
 * 맞히지만, 그러면 남는 일은 "그 개수만큼 점수 상위를 고르기" 뿐이라 정렬이다. 축소는
 * "어느 달을 남기면 조합 수가 목표 이하가 되는가"라는 숫자 판정이므로 제1원칙상 Backend 다.
 *
 * <p>세 단계다.
 *
 * <pre>
 * ⓪ 등급     A등급(기간 안에 온전히 들어가고 Cash Gap 없음)이 하나라도 있으면 B등급을 뺀다.
 *            하나도 없으면 B등급을 그대로 둔다 — 놓을 데가 없어지면 안 된다.
 * ① 단독     (카드, 월) 후보마다 그 카드만 그 달에 놓았을 때 <b>해당 월</b>의 유보 목표 대비 여유액.
 * ② 쌍별     같은 달 두 카드를 함께 놓은 해당 월 여유액. 후보 점수 = 짝 중 음수가 있으면 음수만 합,
 *            모두 0 이상이면 최솟값, 같은 달 짝이 없으면 ①의 단독 여유액.
 * ③ 대체     점수 하위 최대 3개 중, 같은 카드의 남은 최선 월로 옮길 때 단독 여유액 감소가 가장
 *            작은 후보 하나를 뺀다. N 이 목표 이하가 될 때까지 ②부터 반복한다.
 * </pre>
 *
 * <p>V2(2026-09-24, FR-OPT-003, Spec 2026-09-24-search-v2-reduction-and-top10-ranking §4) — 예전 ①②③은
 * 0원에서 자른 미달액을 썼다. 미달이 전혀 없는 가게에서는 모든 값이 0이 되어 카드 ID 순으로 아무
 * 슬롯이나 지웠다. 여유액은 부호가 있어 미달이 없어도 차이가 난다.
 *
 * <p><b>한계.</b> 배치 시작 월 한 달만 본다 — 반복 비용·지연 매출처럼 다른 달에 걸친 효과는 최종
 * 전수 탐색에서만 반영된다. 3장 이상이 같은 달에 겹치는 부담도 쌍으로는 잡지 않는다.
 *
 * <p><b>①이 "기간을 넘치는 달을 막는다"가 아니다.</b> 지금이 1월이고 "광고 3개월 집행 +
 * 2개월 뒤 매출 효과" 카드를 12월에 놓으면 효과가 계산 기간 밖으로 나간다
 * ({@link CardEffectExpander} 가 그 효과를 unresolved 로 뺀다). 그렇다고 12월을 후보에서
 * 지우면 안 된다 — 넣을 수 있어야 한다. 대안(A등급)이 있을 때만 뺀다.
 *
 * <p><b>왜 한 번 뺄 때마다 다시 고르나.</b> 인테리어를 12월에서 빼면 12월이 덜 붐빈다. 남은
 * 카드들의 짝이 그만큼 줄어 후보 점수가 바뀌고 다른 달이 1순위가 될 수 있다. 정적 배분(카드당 남길
 * 개수를 미리 역산)은 "모든 카드를 비슷하게 남긴다"는 근거 없는 균등 가정이 들어간다 —
 * 그리디에는 그 가정이 없고 데이터가 개수를 정한다.
 *
 * <p><b>쌍별 표는 한 번만 만든다.</b> {@code pair(A@m, B@m)} 은 그 두 슬롯만의 성질이라
 * 다른 슬롯을 빼도 값이 변하지 않는다. 변하는 것은 "그 달에 아직 누가 남아 있나"뿐이고,
 * 그건 매 반복 합을 다시 내며 반영한다.
 */
public final class SearchSpaceTrimmer {

	private SearchSpaceTrimmer() {
	}

	/**
	 * @param rankedMonthsByCard 카드별 후보월. <b>좋은 달이 앞</b>이어야 한다
	 *     ({@code OptimizationJobExecutor.rankMonths} 의 출력)
	 * @param scoresByCard {@code rankedMonthsByCard} 와 같은 키 집합의 (월 → 단독 점수)
	 * @param unresolvedMonthsByCard 전개가 온전하지 않은 월 — 기간 밖으로 나가거나 분모가 없다.
	 *     ①의 B등급 판정에 쓴다
	 * @param entriesByCardMonth (카드, 월) 단독 배치의 전개 결과. ②가 두 카드 것을 합쳐 다시 잰다
	 * @param baselineInput 잠금·{@code USER_SELECTED} 카드의 고정 효과가 이미 반영된 12개월 입력
	 * @param baselineNetCashflow V7 목표선의 분모(음수 가능). 없으면 {@code null}(BE-047)
	 * @param targetN 목표 조합 수({@code n-max}). 이 이하로 내려가면 멈춘다
	 * @param floorN 다양성 하한({@code n-floor}). 이 밑으로는 줄이지 않는다
	 */
	public record Input(
			Map<String, List<YearMonth>> rankedMonthsByCard,
			Map<String, Map<YearMonth, CardMonthScore>> scoresByCard,
			Map<String, Set<YearMonth>> unresolvedMonthsByCard,
			Map<String, Map<YearMonth, List<CashflowEntry>>> entriesByCardMonth,
			MonthlyProjectionInput baselineInput,
			OperatingPolicy policy,
			List<Money> baselineRevenue,
			List<Money> baselineNetCashflow,
			Money storeReserveWish,
			long targetN,
			long floorN) {
	}

	/**
	 * @param monthsByCard 줄인 탐색공간. 원본의 부분집합이고 카드별 순서(좋은 달 먼저)를 지킨다
	 * @param removedSlots 뺀 (카드, 월) 슬롯 수 — 등급 제거분과 그리디 제거분의 합.
	 *     {@code optimization_run.reduction_rounds} 에 그대로 들어가는 <b>감사값</b>이다.
	 *     화면 진행률로 쓰지 않는다(2026-09-21 결정 — 축소가 1초 미만이라 진행률 바가 뜰 시간이 없다)
	 * @param reachedTarget 목표 이하로 내렸는지. {@code false} 면 더 뺄 슬롯이 없어 멈춘 것이고,
	 *     호출자는 <b>거절하지 않고</b> 그대로 전수 탐색한다(FR-OPT-003, FR-AI-013)
	 */
	public record Result(Map<String, List<YearMonth>> monthsByCard, int removedSlots, boolean reachedTarget) {
	}

	public static Result trim(Input in) {
		Objects.requireNonNull(in, "in");

		Map<String, List<YearMonth>> alive = new LinkedHashMap<>();
		int removed = 0;
		for (Map.Entry<String, List<YearMonth>> e : in.rankedMonthsByCard().entrySet()) {
			List<YearMonth> kept = gradeA(e.getKey(), e.getValue(), in);
			removed += e.getValue().size() - kept.size();
			alive.put(e.getKey(), kept);
		}

		// 조합 수를 세지 않는다 — 최대 부하(카드 20장 × 12개월 = 12²⁰ ≈ 38해)에서는 long 을
		// 넘어 셀 수가 없다. 필요한 것은 "아직 목표보다 많나" 하나뿐이고, AutoPlacementSearch
		// .exceeds 가 곱하다 상한을 넘는 순간 멈춰 그 질문에만 답한다.
		long stopAt = Math.max(in.targetN(), in.floorN());
		if (!AutoPlacementSearch.exceeds(alive, stopAt)) {
			return new Result(freeze(alive), removed, !AutoPlacementSearch.exceeds(alive, in.targetN()));
		}

		Map<YearMonth, Map<String, Map<String, Long>>> pairs = pairTable(alive, in);

		while (AutoPlacementSearch.exceeds(alive, stopAt)) {
			Slot victim = pickVictim(alive, pairs, in);
			if (victim == null) {
				break; // 모든 카드가 후보 1개다 — 더 뺄 수 없다. 거절하지 않고 이대로 넘긴다
			}
			alive.get(victim.cardId()).remove(victim.month());
			removed++;
		}

		return new Result(freeze(alive), removed, !AutoPlacementSearch.exceeds(alive, in.targetN()));
	}

	// ── ① 등급 ─────────────────────────────────────────────────────────────

	/**
	 * A등급만 남긴다. <b>A등급이 하나도 없으면 원본을 그대로 돌려준다</b> — 카드를 놓을 데가
	 * 없어지면 안 된다. 그때는 이미 순위가 "덜 나쁜 것 먼저"라 뒤쪽부터 그리디가 가져간다.
	 *
	 * <p>판정에 {@code evaluable} 을 쓰지 않는다. {@code baselineRevenue} 가 없으면(OQ-031)
	 * 모든 월이 {@code evaluable=false} 라 A등급이 전멸해 등급 자체가 무의미해진다.
	 * {@code fullyResolved}·{@code hasCashGap} 은 분모 없이도 유효하다.
	 */
	private static List<YearMonth> gradeA(String cardId, List<YearMonth> months, Input in) {
		Set<YearMonth> unresolved = in.unresolvedMonthsByCard().getOrDefault(cardId, Set.of());
		Map<YearMonth, CardMonthScore> scores = in.scoresByCard().getOrDefault(cardId, Map.of());
		List<YearMonth> gradeA = new ArrayList<>(months.size());
		for (YearMonth month : months) {
			CardMonthScore score = scores.get(month);
			if (!unresolved.contains(month) && score != null && !score.hasCashGap()) {
				gradeA.add(month);
			}
		}
		return gradeA.isEmpty() ? new ArrayList<>(months) : gradeA;
	}

	// ── ① 단독 여유액 ────────────────────────────────────────────────────────

	/**
	 * (카드, 월) 단독 배치의 <b>해당 월</b> 유보 목표 대비 여유액(원).
	 * {@link CardMonthScore#placementMonthMargin()} 이 정본이다.
	 *
	 * <p>그 값이 없으면(V6 분모 부재 — 목표선을 못 그음) {@code minimumCashBuffer} 를 쓴다. 0원으로
	 * 가장하지 않는다(BR-007). <b>전개 불가 월은 여기에 오지 않는다</b> — 그 월의 점수는 자리표시자라
	 * 값이 없다. {@link #unresolved} 가 따로 가려 가장 먼저 지운다.
	 */
	private static long solo(String cardId, YearMonth month, Input in) {
		CardMonthScore score = in.scoresByCard().getOrDefault(cardId, Map.of()).get(month);
		if (score == null) {
			return 0L;
		}
		Money margin = score.placementMonthMargin();
		return margin != null ? margin.won() : score.minimumCashBuffer().won();
	}

	/**
	 * 효과가 계산 기간 밖으로 나가거나 분모가 없어 <b>전개가 온전하지 않은</b> (카드, 월)인가. 이 월은
	 * 여유액을 모른다 — 0원으로 가장하지 않고(BR-007) 축소에서 항상 가장 먼저 지운다. ⓪ 등급에서 대안이
	 * 있으면 이미 빠졌으므로, 여기 남는 것은 그 카드에 A등급 월이 하나도 없을 때뿐이다.
	 */
	private static boolean unresolved(String cardId, YearMonth month, Input in) {
		return in.unresolvedMonthsByCard().getOrDefault(cardId, Set.of()).contains(month);
	}

	// ── ② 쌍별 여유액 ───────────────────────────────────────────────────────

	/**
	 * {@code pair(A@m, B@m) = 두 카드를 같은 달 m 에 함께 놓았을 때 m 의 유보 목표 대비 여유액}
	 *
	 * <p><b>같은 달끼리만 잰다.</b> 배치 시작 월 한 달만 보는 근사다(클래스 문서 한계 참조).
	 * 여유액을 계산할 수 없는 짝(목표선이 없음)과 한쪽이 전개 불가 월인 짝은 표에 넣지 않는다 — 부분
	 * 전개로 잰 값은 여유액이 아니다. 점수 계산에서 빠진다.
	 *
	 * <p>키는 {@code month → cardA → cardB} 이고 두 방향 모두 채운다. 조회할 때 순서를
	 * 신경 쓰지 않기 위해서다.
	 */
	static Map<YearMonth, Map<String, Map<String, Long>>> pairTable(
			Map<String, List<YearMonth>> alive, Input in) {

		Map<YearMonth, List<String>> cardsByMonth = new LinkedHashMap<>();
		for (Map.Entry<String, List<YearMonth>> e : alive.entrySet()) {
			for (YearMonth month : e.getValue()) {
				cardsByMonth.computeIfAbsent(month, m -> new ArrayList<>()).add(e.getKey());
			}
		}

		Map<YearMonth, Map<String, Map<String, Long>>> table = new LinkedHashMap<>();
		for (Map.Entry<YearMonth, List<String>> e : cardsByMonth.entrySet()) {
			YearMonth month = e.getKey();
			List<String> cards = e.getValue();
			if (cards.size() < 2) {
				continue; // 혼자 있는 달에는 짝이 없다
			}
			cards.sort(Comparator.naturalOrder());
			for (int i = 0; i < cards.size(); i++) {
				for (int j = i + 1; j < cards.size(); j++) {
					String a = cards.get(i);
					String b = cards.get(j);
					if (unresolved(a, month, in) || unresolved(b, month, in)) {
						continue;
					}
					Money margin = pairMargin(a, b, month, in);
					if (margin == null) {
						continue;
					}
					table.computeIfAbsent(month, m -> new LinkedHashMap<>())
							.computeIfAbsent(a, c -> new LinkedHashMap<>()).put(b, margin.won());
					table.get(month).computeIfAbsent(b, c -> new LinkedHashMap<>()).put(a, margin.won());
				}
			}
		}
		return table;
	}

	/** 두 카드를 같은 달에 함께 놓고 다시 잰다 — 전개 결과를 합쳐 {@link CardMonthScorer} 를 한 번 더 돌린다. */
	private static Money pairMargin(String cardA, String cardB, YearMonth month, Input in) {
		List<CashflowEntry> merged = new ArrayList<>(entriesOf(cardA, month, in));
		merged.addAll(entriesOf(cardB, month, in));
		return CardMonthScorer.score(
				in.baselineInput(), merged, in.policy(), in.baselineRevenue(), in.baselineNetCashflow(),
				in.storeReserveWish(), month).placementMonthMargin();
	}

	private static List<CashflowEntry> entriesOf(String cardId, YearMonth month, Input in) {
		return in.entriesByCardMonth().getOrDefault(cardId, Map.of()).getOrDefault(month, List.of());
	}

	/**
	 * 후보 점수 — 같은 달에 <b>아직 살아 있는</b> 짝의 쌍별 여유액 중 음수가 있으면 음수만 합산,
	 * 모두 0 이상이면 최솟값, 짝이 없으면 ①의 단독 여유액. 낮을수록 먼저 지울 후보다. 전개 불가 월은
	 * {@link Long#MIN_VALUE} — 여유액을 모르므로 항상 가장 먼저 지운다.
	 */
	static long candidateScore(
			String cardId, YearMonth month,
			Map<String, List<YearMonth>> alive,
			Map<YearMonth, Map<String, Map<String, Long>>> pairs,
			Input in) {

		if (unresolved(cardId, month, in)) {
			return Long.MIN_VALUE;
		}
		Map<String, Long> row = pairs.getOrDefault(month, Map.of()).getOrDefault(cardId, Map.of());
		long negativeSum = 0;
		boolean anyNegative = false;
		Long minimum = null;
		for (Map.Entry<String, Long> e : row.entrySet()) {
			List<YearMonth> otherMonths = alive.get(e.getKey());
			if (otherMonths == null || !otherMonths.contains(month)) {
				continue; // 그 짝은 이 달 후보가 이미 지워졌다
			}
			long value = e.getValue();
			if (value < 0) {
				anyNegative = true;
				negativeSum += value;
			}
			if (minimum == null || value < minimum) {
				minimum = value;
			}
		}
		if (anyNegative) {
			return negativeSum;
		}
		return minimum != null ? minimum : solo(cardId, month, in);
	}

	// ── ③ 대체 비교 ─────────────────────────────────────────────────────────

	record Slot(String cardId, YearMonth month) {
	}

	/** 제거 후보 하나 — ②의 점수와 ③의 대체 감소액. */
	record Scored(Slot slot, long score, long loss) {
	}

	/** ② 하위 추림 순서: 후보 점수 asc → 카드 ID → 월. */
	private static final Comparator<Scored> BY_SCORE = Comparator.comparingLong(Scored::score)
			.thenComparing(s -> s.slot().cardId())
			.thenComparing(s -> s.slot().month());

	/** ③ 최종 선택 순서: 대체 감소액 asc → 후보 점수 asc → 카드 ID → 월. */
	private static final Comparator<Scored> BY_LOSS = Comparator.comparingLong(Scored::loss)
			.thenComparing(BY_SCORE);

	/** ②에서 추리는 제거 후보 수 (FR-OPT-003). */
	static final int REMOVAL_CANDIDATES = 3;

	/**
	 * ②의 점수 하위 {@value #REMOVAL_CANDIDATES}개를 추리고, 그중 같은 카드의 남은 최선 월로 옮길 때
	 * 단독 여유액이 가장 적게 줄어드는 후보를 고른다.
	 *
	 * <p><b>"함께 놓으면 부담이 크면서, 다른 달로 옮겨도 아쉽지 않은 후보부터"</b> 다. 점수만 보면
	 * 그 달에만 놓을 수 있는 큰 카드를 지울 수 있고, 감소액만 보면 부담 없는 달을 지울 수 있다.
	 *
	 * @return 뺄 슬롯. 모든 카드가 후보 1개면 {@code null}
	 */
	private static Slot pickVictim(
			Map<String, List<YearMonth>> alive,
			Map<YearMonth, Map<String, Map<String, Long>>> pairs,
			Input in) {
		return removalCandidates(alive, pairs, in).stream()
				.min(BY_LOSS)
				.map(Scored::slot)
				.orElse(null);
	}

	/**
	 * ②에서 추린 제거 후보(점수 하위 최대 {@value #REMOVAL_CANDIDATES}개, {@link #BY_SCORE} 순)와 각각의
	 * ③ 대체 감소액.
	 *
	 * <p><b>감소액은 그 후보가 카드의 최선 월일 때만 생긴다.</b> 최선이 아닌 월을 지우면 그 카드는
	 * 여전히 최선 월에 놓일 수 있어 잃는 것이 없다(감소 0). 최선 월은 전개가 온전한 월 중 단독 여유액이
	 * 가장 큰 월이다(동점은 이른 월) — 전개 불가 월은 최선이 될 수 없다.
	 */
	static List<Scored> removalCandidates(
			Map<String, List<YearMonth>> alive,
			Map<YearMonth, Map<String, Map<String, Long>>> pairs,
			Input in) {

		List<Scored> scored = new ArrayList<>();
		for (Map.Entry<String, List<YearMonth>> e : alive.entrySet()) {
			String cardId = e.getKey();
			List<YearMonth> months = e.getValue();
			if (months.size() <= 1) {
				continue; // 카드당 마지막 1개는 못 뺀다 — 놓을 데는 남겨둔다
			}
			// 이 카드의 최선·차선 월 — 전개 온전 먼저, 그다음 단독 여유액 desc, 동점은 이른 월 먼저
			List<YearMonth> byMargin = months.stream()
					.sorted(Comparator.comparing((YearMonth m) -> unresolved(cardId, m, in))
							.thenComparing(Comparator.comparingLong((YearMonth m) -> solo(cardId, m, in)).reversed())
							.thenComparing(Comparator.naturalOrder()))
					.toList();
			YearMonth best = byMargin.get(0);
			long lossIfBestRemoved = unresolved(cardId, best, in) || unresolved(cardId, byMargin.get(1), in)
					? 0L // 비교할 여유액이 없다 — 모르는 값으로 감소액을 지어내지 않는다
					: solo(cardId, best, in) - solo(cardId, byMargin.get(1), in);

			for (YearMonth month : months) {
				scored.add(new Scored(new Slot(cardId, month), candidateScore(cardId, month, alive, pairs, in),
						month.equals(best) ? lossIfBestRemoved : 0L));
			}
		}
		return scored.stream()
				.sorted(BY_SCORE)
				.limit(REMOVAL_CANDIDATES)
				.toList();
	}

	// ── 공통 ───────────────────────────────────────────────────────────────

	/**
	 * <b>{@code Map.copyOf} 를 쓰지 않는다.</b> 그쪽은 삽입 순서를 버려서 카드 순서가 해시에
	 * 따라 달라지고, {@link RankSumEnumerator} 의 열거 순서가 실행마다 바뀐다(NFR-002 위반).
	 */
	private static Map<String, List<YearMonth>> freeze(Map<String, List<YearMonth>> alive) {
		Map<String, List<YearMonth>> frozen = new LinkedHashMap<>();
		alive.forEach((cardId, months) -> frozen.put(cardId, List.copyOf(months)));
		return java.util.Collections.unmodifiableMap(frozen);
	}
}
