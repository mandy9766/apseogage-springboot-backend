package com.ssafy.apseogage.financial.settlement.application;

import com.ssafy.apseogage.financial.ai.summary.application.SafetyPolicyGuard;
import com.ssafy.apseogage.financial.ai.summary.application.SummaryVerifier;
import com.ssafy.apseogage.financial.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.financial.ai.summary.domain.MetricUnit;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.financial.settlement.domain.SettlementEstimator;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/** BE-008 / FIN-I10: Financial의 추정 수치를 기존 AI-I02로 설명한다. 승인 권한은 없다. */
@Service
public class SettlementExplanationService {

	private static final String NOTICE = "현재 계산한 추정안에 대한 설명입니다. 저장된 사용자 결정과는 별개이며, "
			+ "실제 입금이나 금융기관의 수수료·입금일 확정이 아닙니다. 일수는 달력일 기준입니다. "
			+ "AI 설명 제공 여부와 관계없이 추정안을 직접 확인·수정·보류할 수 있습니다.";
	// 완료/승인 관련 안내는 서버 notice가 담당한다. AI는 부정문을 포함해 이 어휘를 사용하지 않는다.
	private static final Pattern COMPLETED = Pattern.compile(
			"영업\\s*일|승인|확정|완료|반영|적용|보장|입금[^.!?\\r\\n]*(?:되|됐|했|하였|받|들어왔|들어옵|들어올)");
	private static final Pattern WRITTEN_NUMBER = Pattern.compile(
			"하루|이틀|사흘|나흘|닷새|엿새|이레|여드레|아흐레|열흘|보름|반나절"
			+ "|(?<![가-힣])(?:[영공일이삼사오육칠팔구십백천만억][영공일이삼사오육칠팔구십백천만억조]*|한|두|세|네|다섯|여섯|일곱|여덟|아홉|열|스물|서른|반)\\s*"
			+ "(?:퍼센트|프로|할|푼|원|일|주|개월|달|년|건|회|번|시간|분|초)"
			+ "|(?i:\\b(?:zero|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|hundred|thousand)\\b)");
	private final SettlementAssumptionService assumptions;
	private final Optional<Generator> generator;
	private final SummaryVerifier verifier;
	private final SafetyPolicyGuard policy;

	public SettlementExplanationService(SettlementAssumptionService assumptions, Optional<Generator> generator,
			SummaryVerifier verifier, SafetyPolicyGuard policy) {
		this.assumptions = assumptions;
		this.generator = generator;
		this.verifier = verifier;
		this.policy = policy;
	}

	// 이 메서드에는 트랜잭션을 걸지 않는다. inspect의 읽기 트랜잭션이 끝난 뒤 네트워크를 호출한다.
	public Explanation explain(long businessId, long storeId, String posSourceId, String bankSourceId) {
		var view = assumptions.inspect(businessId, storeId, posSourceId, bankSourceId);
		if (view.estimate().status() != SettlementEstimator.Status.ESTIMATED) {
			return response(view, "NOT_APPLICABLE", null);
		}
		if (generator.isEmpty()) return response(view, "UNAVAILABLE", null);
		var context = context(view);
		Narrative narrative;
		try {
			narrative = generator.get().generate(context);
		} catch (RuntimeException unavailable) {
			// 공급자 오류 본문/프롬프트를 로그나 응답에 노출하지 않는다.
			return response(view, "UNAVAILABLE", null);
		}
		if (!acceptable(narrative, context.metrics())) return response(view, "DISCARDED", null);
		return response(view, "GENERATED", narrative);
	}

	private boolean acceptable(Narrative narrative, List<SummaryMetric> metrics) {
		if (narrative == null || !text(narrative.headline(), 500)
				|| !texts(narrative.body(), 1, 5, 1000) || !texts(narrative.limitations(), 0, 5, 1000)
				|| !texts(narrative.followUpQuestions(), 1, 3, 200)) return false;
		if (narrative.followUpQuestions().stream().anyMatch(q -> q.codePoints().anyMatch(Character::isDigit))) return false;
		// GeneratedSummary의 일반 후속 질문은 검증 대상에서 빠지므로 본문에 합쳐 모두 검사한다.
		var sentences = new ArrayList<>(narrative.body());
		sentences.addAll(narrative.followUpQuestions());
		var summary = new GeneratedSummary(narrative.headline(), sentences, narrative.limitations());
		var facts = metrics.stream().map(SettlementExplanationService::fact).toList();
		// 같은 단위의 최솟값을 대표값으로 바꿔 쓰는 것을 막는다. 숫자 문장은 지표별 원문만 허용한다.
		if (!narrative.headline().equals(facts.getFirst())) return false;
		for (String sentence : summary.allSentences()) {
			boolean numeric = sentence.codePoints().anyMatch(c -> Character.isDigit(c)
					|| Character.getType(c) == Character.LETTER_NUMBER || Character.getType(c) == Character.OTHER_NUMBER)
					|| WRITTEN_NUMBER.matcher(sentence).find()
					|| verifier.verify(new GeneratedSummary(sentence, List.of(), List.of()), metrics).checkedFigures() > 0;
			if (numeric && !facts.contains(sentence)) return false;
		}
		if (summary.allSentences().stream().anyMatch(s -> COMPLETED.matcher(s).find())
				|| !policy.inspect(summary.allSentences()).passed()) return false;
		var verification = verifier.verify(summary, metrics);
		return verification.checkedFigures() > 0 && verification.passed();
	}

	private static boolean text(String value, int limit) {
		return value != null && !value.isBlank() && value.length() <= limit;
	}

	private static boolean texts(List<String> values, int minimum, int maximum, int length) {
		return values != null && values.size() >= minimum && values.size() <= maximum
				&& values.stream().allMatch(s -> text(s, length));
	}

	private static Context context(SettlementAssumptionService.View view) {
		var estimate = view.estimate();
		// 비율을 백분율로 정확히 옮긴다. 일반 진단용 percent()의 소수 첫째 자리 반올림은 사용하지 않는다.
		var metrics = List.of(
				percent("EFFECTIVE_DEDUCTION_RATE", "추정 실효 공제율", estimate.effectiveDeductionRate(), view),
				percent("MIN_DEDUCTION_RATE", "관측 실효 공제율 최솟값", estimate.minimumRate(), view),
				percent("MAX_DEDUCTION_RATE", "관측 실효 공제율 최댓값", estimate.maximumRate(), view),
				SummaryMetric.days("SETTLEMENT_LAG", "추정 입금 지연 (달력일)", estimate.lagCalendarDays(), view.from(), view.salesThrough()),
				SummaryMetric.count("SAMPLE_COUNT", "일대일 대응 표본 수", estimate.evidence().size(), view.from(), view.salesThrough()));
		return new Context(metrics, estimate.status().name(), decisionStatus(view), view.dayBasis(), view.isMock());
	}

	private static SummaryMetric percent(String code, String label, BigDecimal ratio, SettlementAssumptionService.View view) {
		return new SummaryMetric(code, label, ratio.movePointRight(2), MetricUnit.PERCENT, view.from(), view.salesThrough());
	}

	private static String fact(SummaryMetric metric) {
		String value = metric.value().stripTrailingZeros().toPlainString();
		return switch (metric.code()) {
			case "EFFECTIVE_DEDUCTION_RATE" -> "추정 실효 공제율은 " + value + "%입니다.";
			case "MIN_DEDUCTION_RATE" -> "관측 실효 공제율 최솟값은 " + value + "%입니다.";
			case "MAX_DEDUCTION_RATE" -> "관측 실효 공제율 최댓값은 " + value + "%입니다.";
			case "SETTLEMENT_LAG" -> "추정 입금 지연은 달력일 기준 " + value + "일입니다.";
			case "SAMPLE_COUNT" -> "일대일 대응 표본 수는 " + value + "건입니다.";
			default -> throw new IllegalArgumentException("Unsupported settlement metric code");
		};
	}

	private static String decisionStatus(SettlementAssumptionService.View view) {
		return view.decision() == null ? "NONE" : view.decision().status();
	}

	private static Explanation response(SettlementAssumptionService.View view, String status, Narrative narrative) {
		return new Explanation(view.evidenceHash(), view.decision() == null ? 0 : view.decision().version(),
				view.estimate().status().name(), decisionStatus(view), view.dayBasis(), view.isMock(), status,
				narrative == null ? "" : narrative.headline(), narrative == null ? List.of() : List.copyOf(narrative.body()),
				narrative == null ? List.of() : List.copyOf(narrative.limitations()),
				narrative == null ? "" : narrative.followUpQuestions().getFirst(), NOTICE);
	}

	@FunctionalInterface
	public interface Generator { Narrative generate(Context context); }
	/** 원문 거래·계좌·매장·source 식별자는 AI 문맥에 넣을 자리가 없다. */
	public record Context(List<SummaryMetric> metrics, String estimateStatus, String decisionStatus, String dayBasis, boolean isMock) {
		public Context { metrics = List.copyOf(metrics); }
	}
	public record Narrative(String headline, List<String> body, List<String> limitations, List<String> followUpQuestions) {}
	public record Explanation(String evidenceHash, long expectedVersion, String estimateStatus, String decisionStatus,
			String dayBasis, boolean isMock, String status, String headline, List<String> body,
			List<String> limitations, String confirmationQuestion, String notice) {}
}
