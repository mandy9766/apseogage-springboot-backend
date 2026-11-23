package com.ssafy.apseogage.simulation.optimization.domain;

import com.ssafy.apseogage.simulation.engine.domain.Money;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 사전식 순위 (FR-OPT-007, FR-SCN-031, Spec 2026-09-24-search-v2-reduction-and-top10-ranking §5).
 *
 * <p>가중합이 아니다. 1단계 기준에서 승부가 나면 2단계를 보지 않는다(BR-040).
 *
 * <pre>
 * KEEP_RESERVE  : 유보 목표 미달 합계(작을수록 좋음) -&gt; 12개월 최저 월말 잔액(클수록 좋음)
 * MAX_REVENUE   : 12개월 계획 매출 합계(클수록 좋음) -&gt; 12개월 최저 월말 잔액(클수록 좋음)
 * 최종 동점      : 배치(실행 월 -&gt; 카드 ID) 오름차순
 * </pre>
 *
 * <p><b>2026-09-24 — 허용오차 밴딩을 폐기했다.</b> 예전(BE-033)에는 1등 값의 일정 비율 안을 동점으로
 * 묶어 2단계로 재정렬했다. 묶음에 누가 드는지는 전체 1등이 정해져야 알 수 있어 후보를 전부(상한 1만)
 * 들고 있어야 했고, 1등 미달이 0원이면 묶음이 "미달 0원 전부"가 되어 그마저 넘쳤다.
 *
 * <p><b>이 클래스의 두 Comparator가 순위의 단일 정의다.</b> 두 기준이 모두 같으면 배치 순서로 깨므로
 * 전순서(total order)다 — 어느 시점의 K등보다 나쁜 후보는 이후 어떤 후보가 와도 K등 안에 들 수 없다.
 * 그래서 {@link AutoPlacementSearch}가 이 순서의 역순 힙으로 상위 K개만 스트리밍 유지해도 전체를
 * 정렬해 자른 것과 결과가 같다. 힙 버림 순서와 최종 정렬이 다르면 순위권 후보가 먼저 버려진다.
 *
 * <p>지키기형 {@code shortfallMonthCount}, 최고 매출형 {@code operatingResult}는 순위 기준이 아니다
 * (2026-09-24 변경). 결과 표시용으로 레코드에 남는다.
 */
public final class LexicographicRanking {

	private LexicographicRanking() {
	}

	/** 이 후보가 배치한 (카드, 월) 하나. 동점 후보 사이의 최종 결정론적 순서를 만드는 데 쓴다. */
	public record PlacementAssignment(String cardId, YearMonth month) implements Comparable<PlacementAssignment> {

		public PlacementAssignment {
			Objects.requireNonNull(cardId, "cardId");
			Objects.requireNonNull(month, "month");
		}

		@Override
		public int compareTo(PlacementAssignment other) {
			int cmp = month.compareTo(other.month);
			return cmp != 0 ? cmp : cardId.compareTo(other.cardId);
		}
	}

	/**
	 * @param shortfallTotal 월별 목표 미달 합계(BR-046 {@code TARGET_SHORTFALL}의 합)
	 * @param shortfallMonthCount 미달이 발생한 월 수 — 표시용, 순위 기준 아님
	 * @param minimumCashBuffer 12개월 중 최저 현금 여유(음수 가능)
	 */
	public record KeepReserveCandidate(
			String candidateId,
			Money shortfallTotal,
			int shortfallMonthCount,
			Money minimumCashBuffer,
			List<PlacementAssignment> assignments) {

		public KeepReserveCandidate {
			assignments = List.copyOf(assignments);
		}
	}

	/**
	 * @param plannedRevenueTotal 12개월 계획 매출 합계(BR-040 — 잔액 합계로 대체하지 않는다)
	 * @param operatingResult 모델 포함 운영손익 — 표시용, 순위 기준 아님
	 * @param minimumCashBuffer 12개월 중 최저 현금 여유(음수 가능)
	 */
	public record MaxRevenueCandidate(
			String candidateId,
			Money plannedRevenueTotal,
			Money operatingResult,
			Money minimumCashBuffer,
			List<PlacementAssignment> assignments) {

		public MaxRevenueCandidate {
			assignments = List.copyOf(assignments);
		}
	}

	/** {@code KEEP_RESERVE} 순위: 미달 합계 asc -&gt; 최저 월말 잔액 desc -&gt; 배치 순서. 앞이 더 좋다. */
	public static final Comparator<KeepReserveCandidate> KEEP_RESERVE_ORDER =
			Comparator.comparing(KeepReserveCandidate::shortfallTotal)
					.thenComparing(Comparator.comparing(KeepReserveCandidate::minimumCashBuffer).reversed())
					.thenComparing((a, b) -> compareAssignments(a.assignments(), b.assignments()));

	/** {@code MAX_REVENUE} 순위: 계획 매출 desc -&gt; 최저 월말 잔액 desc -&gt; 배치 순서. 앞이 더 좋다. */
	public static final Comparator<MaxRevenueCandidate> MAX_REVENUE_ORDER =
			Comparator.comparing(MaxRevenueCandidate::plannedRevenueTotal).reversed()
					.thenComparing(Comparator.comparing(MaxRevenueCandidate::minimumCashBuffer).reversed())
					.thenComparing((a, b) -> compareAssignments(a.assignments(), b.assignments()));

	/** {@link #KEEP_RESERVE_ORDER}로 정렬한다. */
	public static List<KeepReserveCandidate> rankKeepReserve(List<KeepReserveCandidate> candidates) {
		Objects.requireNonNull(candidates, "candidates");
		return candidates.stream().sorted(KEEP_RESERVE_ORDER).toList();
	}

	/** {@link #MAX_REVENUE_ORDER}로 정렬한다. */
	public static List<MaxRevenueCandidate> rankMaxRevenue(List<MaxRevenueCandidate> candidates) {
		Objects.requireNonNull(candidates, "candidates");
		return candidates.stream().sorted(MAX_REVENUE_ORDER).toList();
	}

	/** 실행 월 오름차순 -&gt; 카드 ID 오름차순으로 정렬한 배정 목록을 원소별로 비교한다. */
	private static int compareAssignments(List<PlacementAssignment> a, List<PlacementAssignment> b) {
		List<PlacementAssignment> sortedA = a.stream().sorted().toList();
		List<PlacementAssignment> sortedB = b.stream().sorted().toList();
		int n = Math.min(sortedA.size(), sortedB.size());
		for (int i = 0; i < n; i++) {
			int cmp = sortedA.get(i).compareTo(sortedB.get(i));
			if (cmp != 0) {
				return cmp;
			}
		}
		return Integer.compare(sortedA.size(), sortedB.size());
	}
}
