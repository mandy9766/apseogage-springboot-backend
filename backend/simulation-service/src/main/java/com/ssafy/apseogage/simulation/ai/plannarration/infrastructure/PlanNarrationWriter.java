package com.ssafy.apseogage.simulation.ai.plannarration.infrastructure;

import com.ssafy.apseogage.simulation.ai.plannarration.application.PlanNarrationService;
import com.ssafy.apseogage.simulation.ai.plannarration.domain.PlanFacts;
import com.ssafy.apseogage.simulation.ai.plannarration.domain.PlanNarration;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.optimization.application.PlanNarrationPort;
import com.ssafy.apseogage.simulation.optimization.domain.PlanChangeLabels;
import com.ssafy.apseogage.simulation.optimization.infrastructure.JdbcOptimizationRunRepository;
import com.ssafy.apseogage.simulation.optimization.infrastructure.JdbcOptimizationRunRepository.PersistedCandidate;
import com.ssafy.apseogage.simulation.optimization.infrastructure.JdbcOptimizationRunRepository.PersistedRun;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 저장된 탐색 결과를 읽어 설명을 만들고 되써 넣는다 ({@code AI-005}, {@code S15P21A308-296}).
 *
 * <p><b>탐색 결과가 커밋된 뒤에 부른다.</b> LLM 호출을 저장 트랜잭션 안에 두면 모델이 느린
 * 만큼 DB 커넥션과 lease 를 잡고 있게 되고, 생성이 실패하면 이미 확정된 탐색 결과까지
 * 되돌아간다. 설명은 부가 정보지 결과의 일부가 아니다 (Spec §예외상황 4).
 *
 * <p><b>저장된 행을 다시 읽는 이유.</b> 방금 계산한 값에서 바로 만들 수도 있지만, 그러면
 * {@code OPT-02} 가 화면에 내리는 것과 설명이 말하는 것이 갈라질 수 있다. 같은 자리를 읽고
 * 같은 문구({@link PlanChangeLabels})를 쓰면 저절로 어긋나지 않는다.
 */
@Component
public class PlanNarrationWriter implements PlanNarrationPort {

	private static final Logger log = LoggerFactory.getLogger(PlanNarrationWriter.class);

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	private final PlanNarrationService narrations;
	private final JdbcOptimizationRunRepository runs;
	private final JdbcCardSnapshotRepository cards;

	public PlanNarrationWriter(
			PlanNarrationService narrations,
			javax.sql.DataSource dataSource) {
		this.narrations = narrations;
		this.runs = new JdbcOptimizationRunRepository(dataSource);
		this.cards = new JdbcCardSnapshotRepository(dataSource);
	}

	/**
	 * 탐색 하나의 추천안들에 설명을 채운다.
	 *
	 * <p><b>어떤 예외도 밖으로 내보내지 않는다.</b> 호출자는 이미 성공한 Job 이다 — 설명
	 * 때문에 그 Job 을 실패로 뒤집으면, 사용자는 계산이 끝난 결과를 보지 못한다.
	 */
	@Override
	public void write(long businessId, String optimizationPublicId, LocalDate baseMonth) {
		try {
			PersistedRun run = runs.findByPublicId(businessId, optimizationPublicId).orElse(null);
			if (run == null) {
				return;
			}
			List<PlanFacts> plans = planFacts(run, baseMonth);
			if (plans.isEmpty()) {
				return;
			}
			Map<String, PlanNarration> made = narrations.narrate(plans, baseMonth);
			if (made.isEmpty()) {
				return;
			}
			Map<String, JdbcOptimizationRunRepository.PlanNarrationRow> rows = new LinkedHashMap<>();
			made.forEach((candidateId, n) -> rows.put(candidateId,
					new JdbcOptimizationRunRepository.PlanNarrationRow(n.tradeOff(), n.actions())));
			runs.updatePlanNarrations(rows);

		} catch (RuntimeException e) {
			// 값은 남기지 않는다 (NFR-034) — 형태만 알린다.
			log.warn("추천안 설명을 저장하지 못했다. 탐색 결과는 그대로 조회된다. optimizationId={} cause={}",
					optimizationPublicId, e.getClass().getSimpleName());
		}
	}

	/** {@code OPT-02} {@code plans[]} 와 같은 대상·같은 문구로 확정 사실을 만든다. */
	private List<PlanFacts> planFacts(PersistedRun run, LocalDate baseMonth) {
		Map<String, CardSnapshot> cardsById = new LinkedHashMap<>();
		for (CardSnapshot card : cards.findAll(run.scenarioVersionId())) {
			cardsById.put(card.cardId(), card);
		}

		List<PlanFacts> plans = new ArrayList<>();
		for (PersistedCandidate c : run.candidates()) {
			if (!c.selected() || c.minimumBalance() == null || c.safetyMargin() == null) {
				// metrics 가 없는 후보다. 인용할 확정 수치가 없으면 설명하지 않는다.
				continue;
			}
			List<String> changes = new ArrayList<>();
			for (Map.Entry<String, String> e : c.modifiedConditions().entrySet()) {
				CardSnapshot card = cardsById.get(e.getKey());
				changes.add(PlanChangeLabels.change(
						card != null ? card.title() : e.getKey(), e.getValue()));
			}
			List<String> kept = new ArrayList<>();
			for (CardSnapshot card : cardsById.values()) {
				if (!c.modifiedConditions().containsKey(card.cardId())) {
					kept.add(PlanChangeLabels.kept(card.title(), card.locked()));
				}
			}
			String title = "KEEP_RESERVE".equals(c.perspective()) ? "지키기형 추천" : "최고 매출형 추천";
			plans.add(new PlanFacts(
					c.candidateId(), c.perspective(), title, changes, kept,
					c.minimumBalance(), c.safetyMargin(),
					c.firstCashGapAt() == null ? null : c.firstCashGapAt().atZone(KST).toLocalDate()));
		}
		return plans;
	}
}
