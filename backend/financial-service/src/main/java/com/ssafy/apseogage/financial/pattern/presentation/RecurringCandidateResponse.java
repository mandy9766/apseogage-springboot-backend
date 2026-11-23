package com.ssafy.apseogage.financial.pattern.presentation;

import com.ssafy.apseogage.financial.pattern.application.RecurringCandidateView;
import com.ssafy.apseogage.financial.pattern.domain.ClassificationSource;
import com.ssafy.apseogage.financial.pattern.domain.Frequency;
import com.ssafy.apseogage.financial.pattern.domain.PatternStatus;
import com.ssafy.apseogage.financial.pattern.domain.RecurringCategory;
import com.ssafy.apseogage.financial.pattern.domain.ReviewReason;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEntity;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEvidenceReader.EvidenceRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * {@code REC-01} 응답의 후보 한 건 ({@code rec.md} §2).
 *
 * <p>저장 모양을 그대로 직렬화하지 않는다. 저장은 추정과 확정을 나눠 두고, 응답은 그 둘을
 * 계약이 정한 필드에 각각 담는다 — {@code suggestedCategory} · {@code averageAmount} 는
 * 탐지값 그대로, {@code confirmedCategory} · {@code confirmedAmount} · {@code label} 은 사용자
 * 수정값, {@code classificationSource} 는 둘에서 파생한다 (FR-NORM-008, FR-NORM-010).
 *
 * <p>{@code null} 필드는 직렬화되지 않는다 ({@code default-property-inclusion: non_null}).
 * 계약의 "필수 X" 필드가 그것이다.
 */
public record RecurringCandidateResponse(
		String candidateId,
		PatternStatus status,
		RecurringCategory suggestedCategory,
		RecurringCategory confirmedCategory,
		ClassificationSource classificationSource,
		BigDecimal categoryConfidence,
		String categoryReason,
		boolean needsReview,
		ReviewReason reviewReason,
		List<RecurringCategory> alternativeCategories,
		FrequencyInfo frequency,
		long averageAmount,
		Long confirmedAmount,
		Long amountVariance,
		String counterparty,
		String label,
		int occurrenceCount,
		Integer payeeCount,
		BigDecimal detectionConfidence,
		List<EvidenceTransaction> evidenceTransactions,
		LocalDate expectedNextAt,
		LocalDate endsAt,
		Long reflectedTwinVersionNo,
		String note) {

	/** 전 구간 KST 다 (컬럼 TIMESTAMPTZ · PostgreSQL · JVM · 컨테이너가 일치). */
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	/**
	 * 급여 후보에게 보여줄 분류 근거.
	 *
	 * <p>저장된 근거는 규칙 낱말을 품고 있어 그대로 내릴 수 없다. 아래 Javadoc 참조.
	 */
	private static final String PAYROLL_REASON = "급여성 반복 규칙과 일치합니다.";

	public record FrequencyInfo(Frequency type, Integer dayOfMonth) {
	}

	/** 근거 거래. 시각은 offset 포함 ({@code +09:00}) — 없으면 클라이언트가 자기 타임존으로 해석한다. */
	public record EvidenceTransaction(String transactionId, OffsetDateTime occurredAt, long amount) {
	}

	public static RecurringCandidateResponse from(RecurringCandidateView view) {
		RecurringPatternEntity p = view.pattern();
		return new RecurringCandidateResponse(
				p.getPublicId(),
				p.getPatternStatus(),
				suggestedCategoryOf(p),
				p.getConfirmedCategory(),
				p.effectiveSource(),
				p.getCategoryConfidence(),
				categoryReasonOf(p),
				p.isNeedsReview(),
				p.getReviewReason(),
				alternativeCategoriesOf(p),
				new FrequencyInfo(p.getFrequency(), p.getExpectedDay()),
				p.getAverageAmount(),
				p.getConfirmedAmount(),
				p.getAmountVariance(),
				counterpartyOf(p),
				p.getLabel(),
				p.getOccurrenceCount(),
				p.getPayeeCount(),
				p.getConfidence(),
				view.evidence().stream().map(RecurringCandidateResponse::evidenceOf).toList(),
				view.expectedNextAt(),
				p.getEndsAt(),
				view.reflectedTwinVersionNo(),
				noteOf(p));
	}

	/**
	 * {@code V1} 시절 행은 {@code suggested_category} 가 {@code NULL} 이다. 계약은 이 필드를
	 * 필수로 두고 미분류를 {@code UNCLASSIFIED} 로 내리라 하므로 그렇게 옮긴다 — 정렬 규칙의
	 * {@code COALESCE} 와 같은 해석이다 (FR-NORM-009).
	 */
	private static RecurringCategory suggestedCategoryOf(RecurringPatternEntity p) {
		return p.getSuggestedCategory() != null ? p.getSuggestedCategory() : RecurringCategory.UNCLASSIFIED;
	}

	/** 사용자 요청에 따라 거래처명을 원문으로 표시한다 (2026-09-22). */
	private static String counterpartyOf(RecurringPatternEntity p) {
		String name = p.getMerchantNameNormalized();
		return name;
	}

	/**
	 * 분류 근거. <b>AI 이외의 출처로 추정한 급여 후보는 일반 문장으로 가린다.</b>
	 *
	 * <h2>왜 가리는가</h2>
	 * {@code CategoryClassifier} 는 규칙이 걸리면 근거에 <b>규칙 낱말을 그대로 넣는다</b> —
	 * <i>"사용자 규칙 '김철수' 일치"</i>. 급여 규칙의 낱말은 사람 이름일 가능성이 높아,
	 * {@link #counterpartyOf} 가 상대방을 가려도 <b>같은 응답의 이 필드로 원문이 새어
	 * 나간다</b> (NFR-006).
	 *
	 * <h2>왜 문장을 갈아치우는가 — 파싱해서 가리지 않는다</h2>
	 * 처음에는 따옴표 안을 정규식으로 가렸는데 <b>두 가지로 깨졌다</b> (2026-09-11 리뷰).
	 * <ul>
	 *   <li>낱말에 따옴표가 있으면({@code '김철수}) 근거가 {@code 사용자 규칙 ''김철수' 일치}
	 *       가 되어 정규식이 <b>앞의 빈 쌍</b>만 잡고 이름은 그대로 나간다
	 *   <li>낱말이 {@code $} 로 시작하면 치환 문자열의 {@code $} 를 그룹 참조로 읽어
	 *       {@code IllegalArgumentException} 이 난다 — 목록 <b>한 페이지 전체</b>가 죽는다
	 * </ul>
	 * 표시용 문자열을 파싱해서 민감한 부분을 찾아내려 한 것이 잘못이었다. 낱말이 무엇이든
	 * 안전하려면 <b>그 문장을 쓰지 않는 것</b>이 유일하게 확실하다.
	 *
	 * <p>Rule의 {@code PAYROLL} 근거는 규칙 낱말을 인용할 수 있으므로 일반 문장으로
	 * 바꾼다. {@code AI_INTERPRETED} 근거는 허용 목록의 비식별 특징만으로 생성하므로
	 * 저장된 설명을 유지한다. 이를 Rule 일치 문장으로 바꾸면 AI 제안의 실제 근거가 왜곡된다.
	 *
	 * <p><b>내장 사전으로 잡힌 급여도 함께 일반 문장이 된다.</b> 낱말이 사람 이름인지
	 * 엔진이 알 수 없으므로 개인정보 쪽으로 기운다. 어떤 규칙이 걸렸는지는 {@code TX-03}
	 * 규칙 목록에서 볼 수 있다.
	 *
	 * <p><b>저장된 근거는 그대로 둔다.</b> 왜 그렇게 판정했는지는 감사에 필요하다 —
	 * 가리는 것은 화면으로 나가는 값이다.
	 */
	private static String categoryReasonOf(RecurringPatternEntity p) {
		if (p.effectiveCategory() == RecurringCategory.PAYROLL
				&& p.getCategorySource() != ClassificationSource.AI_INTERPRETED) {
			return PAYROLL_REASON;
		}
		return p.getCategoryReason();
	}

	/**
	 * 엔진이 함께 걸었던 분류. <b>사용자가 결정한 뒤에는 내리지 않는다.</b>
	 *
	 * <p>계약이 <i>"분류를 확정한 후보의 alternativeCategories 는 빈 배열"</i> 을
	 * 요구한다 ({@code rec.md} §6). 확정한 뒤에도 옛 후보를 내리면 화면이 아직 고를
	 * 것이 남은 것처럼 보인다.
	 *
	 * <p>저장은 지우지 않는다 — 엔진이 무엇을 의심했는지는 남겨 둔다.
	 */
	private static List<RecurringCategory> alternativeCategoriesOf(RecurringPatternEntity p) {
		return p.isProcessed() ? List.of() : p.alternativeCategories();
	}

	/**
	 * 사용자 확인 요청 문구 (FR-NORM-007). 수취인 수는 <b>직원 수가 아니라 추정</b>이므로
	 * 값이 있을 때 항상 확인을 청한다. 저장하지 않고 만든다 — 저장하면 표현을 고칠 때
	 * 기존 행이 옛 문구를 유지한다.
	 */
	private static String noteOf(RecurringPatternEntity p) {
		if (p.getPayeeCount() == null) {
			return null;
		}
		return "급여성 반복 수취인 " + p.getPayeeCount() + "명으로 추정됩니다.";
	}

	private static EvidenceTransaction evidenceOf(EvidenceRow row) {
		OffsetDateTime occurredAt = row.occurredAt() == null
				? null
				: row.occurredAt().atZoneSameInstant(KST).toOffsetDateTime();
		return new EvidenceTransaction(row.transactionId(), occurredAt, row.amount());
	}
}
