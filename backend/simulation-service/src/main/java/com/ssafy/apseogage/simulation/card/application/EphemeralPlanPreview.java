package com.ssafy.apseogage.simulation.card.application;

import com.ssafy.apseogage.simulation.baseline.application.BaselineCalculationService;
import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.card.domain.CardInputValidator;
import com.ssafy.apseogage.simulation.card.domain.CardPreset;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.card.domain.PresetActionType;
import com.ssafy.apseogage.simulation.card.infrastructure.StaticCardPresetCatalog;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjection;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyRisk;
import com.ssafy.apseogage.simulation.engine.domain.SimulationEngine;
import com.ssafy.apseogage.simulation.optimization.application.OptimizationJobExecutor;
import com.ssafy.apseogage.simulation.optimization.application.OptimizationJobExecutor.PlacementEvaluation;
import com.ssafy.apseogage.simulation.optimization.domain.CandidateEvaluator.ResolvedCard;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 저장하지 않은 카드 <b>한 장</b>(또는 함께 계산할 여러 장 — Spec 2026-09-27-chat-plan-basket)을 지금 Twin 에
 * 얹어 12개월을 계산한다 (Spec 2026-09-26-ai-chat-demo-upgrade §E — 챗봇의 "말로 하는 시뮬레이션").
 *
 * <p><b>계산은 CARD-08 미리보기와 같은 경로다.</b> {@link ScenarioPreviewService} 가 쓰는
 * {@link OptimizationJobExecutor#computePlacement} 를 그대로 부르고, 기준 미래도 같은 메서드에
 * 카드 0장을 넘겨 만든다. 다른 점은 카드가 DB 가 아니라 이 호출의 인자에서 온다는 것뿐이다.
 *
 * <p><b>아무것도 저장하지 않는다.</b> 시나리오·카드·결과·Job 행을 만들지 않고 트랜잭션도 열지 않는다
 * (FR-AI-020 — 챗봇은 계획을 저장·활성화하지 않는다). 카드는 메모리에서 만들어 저장 검증
 * ({@link CardInputValidator#prepare})만 거친다 — 화면에서 저장했을 때와 같은 카드여야 같은 숫자가 나온다.
 *
 * <p><b>1 질문 = 1 Twin Snapshot</b> (CLAUDE.md §6). 기준 미래와 계획이 같은 Snapshot 을 본다.
 *
 * <p>금액·시작 월은 <b>사용자가 말한 값</b>이어야 한다. 이 클래스는 그것을 확인하지 않는다 —
 * 호출자(챗봇)가 질문 원문과 대조한 뒤에만 부른다 (FR-SIM-014, FR-AI-002).
 */
@Service
public class EphemeralPlanPreview {

	private static final Logger log = LoggerFactory.getLogger(EphemeralPlanPreview.class);

	private static final int HORIZON_MONTHS = 12;

	private final StaticCardPresetCatalog presets;
	private final TwinSnapshotPort twins;
	private final BaselineCalculationService baselines;

	public EphemeralPlanPreview(StaticCardPresetCatalog presets, TwinSnapshotPort twins,
			BaselineCalculationService baselines) {
		this.presets = presets;
		this.twins = twins;
		this.baselines = baselines;
	}

	/**
	 * 돈이 어느 쪽으로 어떻게 움직이는가. 저장 어휘 그대로다 ({@code CardEffectPayload} 결정 ⑥ 표).
	 *
	 * @param recurring 매달 반복이면 {@code true}, 한 번이면 {@code false}
	 * @param income    들어오는 돈이면 {@code true}
	 * @param decrease  기존 비용이 줄어드는 카드(임대료 재계약 등)면 {@code true}
	 */
	public record Shape(boolean recurring, boolean income, boolean decrease) {
	}

	/**
	 * 프리셋 하나.
	 *
	 * @param shape 금액(원)으로 계산할 수 없는 카드(비율·일수)면 {@code null} — 챗봇이 계산하지 않는다
	 */
	public record PresetShape(String presetId, String title, Shape shape) {
	}

	/** 알려진 프리셋이면 제목과 모양. 모르는 ID 는 비어 있다. */
	public Optional<PresetShape> preset(String presetId) {
		return presets.find(presetId).map(p -> new PresetShape(p.presetId(), p.title(), shapeOf(p)));
	}

	/** 금액으로 계산할 수 있는 프리셋 목록. 플래너에게 고를 수 있는 값으로 보여 준다. */
	public static List<PresetShape> amountPresets() {
		return new StaticCardPresetCatalog().all().stream()
				.map(p -> new PresetShape(p.presetId(), p.title(), shapeOf(p)))
				.filter(p -> p.shape() != null)
				.toList();
	}

	private static Shape shapeOf(CardPreset preset) {
		CardPreset.InputDefinition direct = preset.directInputDefinition();
		if (direct.unit() != CardPreset.ValueUnit.KRW) {
			return null;
		}
		boolean decrease = direct.direction() == CardPreset.Direction.DECREASE;
		return switch (direct.effectMeaning()) {
			case RECURRING_EXPENSE -> new Shape(true, false, decrease);
			case ONE_TIME_EXPENSE -> new Shape(false, false, decrease);
			case RECURRING_INCOME -> new Shape(true, true, decrease);
			case ONE_TIME_INCOME -> new Shape(false, true, decrease);
			default -> null;
		};
	}

	/** 계산 결과의 종류. */
	public enum Status {
		COMPUTED,
		/** 시작 월이 기준 12개월 밖이다. {@code baseMonth} 만 채워진다 */
		OUT_OF_RANGE,
		/** 확정 Twin 이 없다 */
		TWIN_NOT_READY,
		/** 카드를 계산에 넣지 못했다 (저장 검증 실패·효과 전개 실패) */
		NOT_COMPUTABLE
	}

	/**
	 * 월말 잔액 기준 위험 지표. 전부 Engine 의 {@link MonthlyRisk} 에서 온다.
	 *
	 * @param firstReserveBreachMonth 최소 유지 잔액을 모르면 {@code null}
	 */
	public record Risk(long minimumBalance, YearMonth minimumMonth, YearMonth firstCashGapMonth,
			YearMonth firstReserveBreachMonth, int reserveBreachMonthCount, long endingBalance) {
	}

	/**
	 * @param reserve        그 Twin 의 기준 미래가 고정한 최소 유지 잔액. 모르면 {@code null}
	 * @param durationMonths 계산에 쓴 기간 (여러 장이면 첫 카드)
	 * @param durationAssumed 사용자가 기간을 말하지 않아 12개월 범위 끝까지로 계산했는가 (여러 장이면 첫 카드)
	 * @param cards          카드마다 계산에 쓴 기간. 넘긴 카드 순서와 같다. 계산하지 못했으면 빈 목록
	 */
	public record Result(Status status, YearMonth baseMonth, List<YearMonth> months, List<Long> baseline,
			List<Long> plan, Long reserve, Risk baselineRisk, Risk planRisk, int durationMonths,
			boolean durationAssumed, long twinVersion, String engineVersion, List<Placed> cards) {

		public Result {
			months = months == null ? List.of() : List.copyOf(months);
			baseline = baseline == null ? List.of() : List.copyOf(baseline);
			plan = plan == null ? List.of() : List.copyOf(plan);
			cards = cards == null ? List.of() : List.copyOf(cards);
		}

		static Result of(Status status, YearMonth baseMonth, long twinVersion) {
			return new Result(status, baseMonth, null, null, null, null, null, null, 0, false, twinVersion, null, null);
		}
	}

	/** 카드 한 장이 계산에 쓴 기간 (Spec 2026-09-27-chat-plan-basket). */
	public record Placed(int durationMonths, boolean durationAssumed) {
	}

	/**
	 * 저장하지 않은 카드 한 장의 입력 (Spec 2026-09-27-chat-plan-basket — 여러 장을 함께 계산할 때).
	 *
	 * @param amount         사용자가 말한 금액(원). 반복이면 한 달, 한 번이면 전체 금액
	 * @param durationMonths 사용자가 말한 기간. 없으면 반복 카드는 12개월 범위 끝까지다
	 */
	public record PlanCard(String presetId, String title, Shape shape, long amount, YearMonth startMonth,
			Integer durationMonths) {
	}

	/**
	 * 카드 한 장을 얹은 12개월과 카드 없는 12개월을 계산한다.
	 *
	 * @param amount         사용자가 말한 금액(원). 반복이면 한 달, 한 번이면 전체 금액
	 * @param durationMonths 사용자가 말한 기간. 없으면 반복 카드는 12개월 범위 끝까지다
	 * @throws TwinSnapshotPort.TwinUnavailableException Financial 연결 불가 — 재시도 가능
	 */
	public Result compute(CardStorageService.Scope scope, long twinVersion, String presetId, String title,
			Shape shape, long amount, YearMonth startMonth, Integer durationMonths, String requestId) {
		return compute(snapshot(scope, twinVersion, requestId), presetId, title, shape, amount, startMonth,
				durationMonths);
	}

	/**
	 * 한 질문이 여러 번 계산할 때 공유하는 Twin 입력 (Spec 2026-09-26-chat-explore-tools §A·§B).
	 * 한 번 읽어 두고 {@link #compute(Snapshot, String, String, Shape, long, YearMonth, Integer)} 에 넘긴다 —
	 * 후보마다 Twin 을 다시 읽지 않는다 (CLAUDE.md §6).
	 *
	 * @param failure 읽지 못했으면 그 사유({@code TWIN_NOT_READY}/{@code NOT_COMPUTABLE}), 읽었으면 {@code null}
	 */
	public record Snapshot(Status failure, long twinVersion, Long reserve,
			TwinSnapshotPort.ProjectionInputs projections) {

		/** 계산 기간 첫 달. 읽지 못했으면 {@code null}. */
		public YearMonth baseMonth() {
			return projections == null ? null : YearMonth.from(projections.monthly().baseDate());
		}
	}

	/**
	 * Twin 입력과 최소 유지 잔액을 한 번 읽는다.
	 *
	 * @throws TwinSnapshotPort.TwinUnavailableException Financial 연결 불가 — 재시도 가능
	 */
	public Snapshot snapshot(CardStorageService.Scope scope, long twinVersion, String requestId) {
		Long reserve = frozenReserve(scope, twinVersion);
		try {
			return new Snapshot(null, twinVersion, reserve, twins.fetchProjectionInputs(scope.businessId(),
					scope.storeId(), twinVersion, Money.of(reserve == null ? 0L : reserve), requestId, scope.userId()));
		} catch (TwinSnapshotPort.TwinNotFoundException notFound) {
			return new Snapshot(Status.TWIN_NOT_READY, twinVersion, reserve, null);
		} catch (IllegalArgumentException malformed) {
			log.warn("Twin 입력을 가정 계산에 쓸 수 없다 twinVersion={} message={}", twinVersion, malformed.getMessage());
			return new Snapshot(Status.NOT_COMPUTABLE, twinVersion, reserve, null);
		}
	}

	/** 이미 읽은 Snapshot 위에서 카드 한 장을 계산한다. Twin 을 읽지 않는다. */
	public Result compute(Snapshot snapshot, String presetId, String title, Shape shape, long amount,
			YearMonth startMonth, Integer durationMonths) {
		return compute(snapshot, List.of(new PlanCard(presetId, title, shape, amount, startMonth, durationMonths)));
	}

	/**
	 * 이미 읽은 Snapshot 위에서 카드 여러 장을 <b>함께</b> 계산한다 (Spec 2026-09-27-chat-plan-basket).
	 * 시뮬레이션 화면처럼 카드 전부를 {@code computePlacement} 한 번에 넘긴다. Twin 을 읽지 않는다.
	 * 한 장이라도 기간 밖이거나 계산에 넣지 못하면 전체를 계산하지 않는다 — 일부만 뺀 숫자를 보여 주지 않는다.
	 */
	public Result compute(Snapshot snapshot, List<PlanCard> plans) {

		long twinVersion = snapshot.twinVersion();
		if (snapshot.failure() != null) {
			return Result.of(snapshot.failure(), null, twinVersion);
		}
		Long reserve = snapshot.reserve();
		TwinSnapshotPort.ProjectionInputs projections = snapshot.projections();

		YearMonth baseMonth = snapshot.baseMonth();
		YearMonth lastMonth = baseMonth.plusMonths(HORIZON_MONTHS - 1);
		List<Placed> placed = new ArrayList<>();
		List<CardSnapshot> prepared = new ArrayList<>();
		for (int i = 0; i < plans.size(); i++) {
			PlanCard plan = plans.get(i);
			YearMonth startMonth = plan.startMonth();
			if (startMonth.isBefore(baseMonth) || startMonth.isAfter(lastMonth)) {
				return Result.of(Status.OUT_OF_RANGE, baseMonth, twinVersion);
			}

			int remaining = (int) ChronoUnit.MONTHS.between(startMonth, lastMonth) + 1;
			Shape shape = plan.shape();
			boolean assumed = plan.durationMonths() == null && shape.recurring();
			int duration = plan.durationMonths() != null ? Math.max(1, Math.min(HORIZON_MONTHS, plan.durationMonths()))
					: shape.recurring() ? remaining : 1;
			placed.add(new Placed(duration, assumed));
			try {
				prepared.add(CardInputValidator.prepare(card(cardId(i), plan.presetId(), plan.title(), shape,
						plan.amount(), startMonth, duration)));
			} catch (BusinessException invalid) {
				return Result.of(Status.NOT_COMPUTABLE, baseMonth, twinVersion);
			}
		}
		List<ResolvedCard> cards = ResolvedCard.executableFrom(prepared);
		if (cards.isEmpty() || cards.size() != prepared.size()) {
			return Result.of(Status.NOT_COMPUTABLE, baseMonth, twinVersion);
		}

		// ScenarioPreviewService 와 같은 두 호출이다 — 기준 미래는 카드 0장, 같은 Snapshot·같은 분모.
		// 운영 유형은 고르지 않았으므로 정책 없음(null)이다 (미리보기가 편집 중에 그리는 것과 같다).
		List<Money> baselineNetCashflow = OptimizationJobExecutor.computeBaselineNetCashflow(projections.monthly());
		PlacementEvaluation baseline = OptimizationJobExecutor.computePlacement(List.of(), projections.monthly(),
				null, projections.baselineRevenue(), baselineNetCashflow, projections.baselineOperatingExpense());
		PlacementEvaluation plan = OptimizationJobExecutor.computePlacement(cards, projections.monthly(),
				null, projections.baselineRevenue(), baselineNetCashflow, projections.baselineOperatingExpense());
		if (!plan.unresolvedEffectIds().isEmpty()) {
			// 효과 하나라도 전개하지 못했으면 그 카드가 빠진 숫자다. 0원으로 대체해 보여 주지 않는다 (BR-007).
			return Result.of(Status.NOT_COMPUTABLE, baseMonth, twinVersion);
		}

		MonthlyProjection b = baseline.projection();
		MonthlyProjection p = plan.projection();
		return new Result(Status.COMPUTED, baseMonth,
				p.months().stream().map(MonthlyProjection.Month::month).toList(),
				endings(b), endings(p), reserve, risk(b, reserve != null), risk(p, reserve != null),
				placed.get(0).durationMonths(), placed.get(0).durationAssumed(), twinVersion,
				SimulationEngine.ENGINE_VERSION, placed);
	}

	/** 첫 카드는 예전 ID 그대로 — 한 장 계산이 예전과 같은 카드를 만든다. */
	private static String cardId(int index) {
		return index == 0 ? "chat-what-if" : "chat-what-if-" + (index + 1);
	}

	/**
	 * 그 Twin 버전의 기준 미래(TWIN-05)가 고정한 최소 유지 잔액 — 대시보드의 "지금 그대로"가 쓰는 값이다.
	 * 이 서비스가 소유한 {@code simulation} 스키마에서 읽는다. 없으면 {@code null} 이며 0원으로 채우지 않는다.
	 */
	private Long frozenReserve(CardStorageService.Scope scope, long twinVersion) {
		try {
			Map<String, Object> result = baselines.result(scope.businessId(), scope.storeId(), twinVersion);
			return result.get("minimumReserveAmount") instanceof Number n ? n.longValue() : null;
		} catch (RuntimeException unreadable) {
			log.info("기준 미래의 최소 유지 잔액을 읽지 못했다 cause={}", unreadable.getClass().getSimpleName());
			return null;
		}
	}

	/**
	 * 화면에서 프리셋 카드를 추가하고 일정을 확정했을 때 저장되는 모양과 같다
	 * ({@code editorInput.cardCreateInput} + 타임라인 승인 시 {@code durationMonths} 확정).
	 */
	private static CardSnapshot card(String cardId, String presetId, String title, Shape shape, long amount,
			YearMonth startMonth, int duration) {
		String effectType = shape.recurring() ? "RECURRING" : "ONE_TIME";
		String direction = shape.income() ? "IN" : "OUT";
		CardEffectSnapshot effect = CardEffectSnapshot.builder()
				.name((shape.recurring() ? "RECURRING_" : "ONE_TIME_") + (shape.income() ? "INCOME" : "EXPENSE"))
				.effectType(effectType)
				.direction(direction)
				.inputMode("DIRECT")
				.valueType("AMOUNT")
				.unit("AMOUNT")
				.amount(amount)
				.recurrence(shape.recurring() ? "MONTHLY" : "NONE")
				.paymentTerms(!shape.recurring() && !shape.income()
						? "{\"mode\":\"LUMP_SUM\",\"installmentMonths\":1,\"upfrontRate\":0}" : null)
				.startOffsetMonth(0)
				.durationMonths(duration)
				.displayOrder(0)
				.effectSource("USER")
				.userConfirmed(true)
				.periodAnchor("EACH_EXECUTION")
				.effectRole("DIRECT")
				.enabled(true)
				.valueDirection(shape.decrease() ? "DECREASE" : "INCREASE")
				.valueOperation("DELTA")
				.scopeType("STORE")
				.changeCause("USER_ESTIMATE")
				.build();
		String actionType = presetId == null ? null : PresetActionType.of(presetId);
		return CardSnapshot.builder()
				.cardId(cardId)
				.presetId(presetId)
				.kind("DECISION")
				.actionType(actionType == null ? "CUSTOM" : actionType)
				.title(title)
				.source("USER_INPUT")
				.creationMethod("DIRECT")
				.enabled(true)
				.userConfirmed(true)
				.scheduleMode("USER_SELECTED")
				.runDurationMonths(duration)
				.effects(List.of(effect))
				.executionMonths(List.of(new CardSnapshot.ExecutionMonth(
						startMonth, "USER_SELECTED", true, null, null, 0, null)))
				.build();
	}

	private static List<Long> endings(MonthlyProjection projection) {
		return projection.months().stream().map(m -> m.endingBalance().won()).toList();
	}

	private static Risk risk(MonthlyProjection projection, boolean reserveKnown) {
		MonthlyRisk r = projection.risk();
		List<MonthlyProjection.Month> months = projection.months();
		return new Risk(r.minimumMonthEndBalance().won(), r.minimumMonthEndBalanceMonth(), r.firstCashGapMonth(),
				reserveKnown ? r.firstReserveBreachMonth() : null,
				reserveKnown ? r.reserveBreachMonthCount() : 0,
				months.get(months.size() - 1).endingBalance().won());
	}
}
