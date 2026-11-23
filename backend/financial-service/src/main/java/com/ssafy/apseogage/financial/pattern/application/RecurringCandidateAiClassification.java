package com.ssafy.apseogage.financial.pattern.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.pattern.domain.ClassificationSource;
import com.ssafy.apseogage.financial.pattern.domain.DetectedCandidate;
import com.ssafy.apseogage.financial.pattern.domain.RecurringCategory;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEntity;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternRepository;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEvidenceReader;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringEvidenceChange;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Rule 미분류 후보를 AI-I06으로 보강하고, 저장 직전 사용자 결정 경합을 다시 확인한다. */
@Service
public class RecurringCandidateAiClassification {

	private static final List<RecurringCategory> ALLOWED = List.of(
			RecurringCategory.RENT, RecurringCategory.PAYROLL, RecurringCategory.LOAN,
			RecurringCategory.LEASE, RecurringCategory.UTILITY,
			RecurringCategory.SUBSCRIPTION, RecurringCategory.SUPPLY);

	private final RecurringPatternRepository patterns;
	private final ObjectProvider<TransactionClassificationGateway> gateway;
	private final TransactionTemplate transactions;
	private final Clock clock;
	private final RecurringPatternEvidenceReader evidence;
	private final RecurringEvidenceChange evidenceChange;

	public RecurringCandidateAiClassification(RecurringPatternRepository patterns,
			ObjectProvider<TransactionClassificationGateway> gateway,
			TransactionTemplate transactions, Clock clock, RecurringPatternEvidenceReader evidence, RecurringEvidenceChange evidenceChange) {
		this.patterns = patterns;
		this.gateway = gateway;
		this.transactions = transactions;
		this.clock = clock;
		this.evidence = evidence;
		this.evidenceChange = evidenceChange;
	}

	public RecurringPatternEntity classify(long businessId, Long storeId, String candidateId) {
        return classify(businessId, storeId, candidateId, () -> {});
    }

    public RecurringPatternEntity classify(long businessId, Long storeId, String candidateId, Runnable checkpoint) {
        checkpoint.run();
		RecurringPatternEntity snapshot = findVisible(businessId, storeId, candidateId);
		if (snapshot.isEvidenceChanged()) throw new BusinessException(ErrorCode.CANDIDATE_ALREADY_PROCESSED);
		if (snapshot.getCategorySource() == ClassificationSource.AI_INTERPRETED) return snapshot;
		ensureEligible(snapshot);
		Instant revision = snapshot.getUpdatedAt();
		var evidenceState = transactions.execute(status -> evidence.classificationState(snapshot));
		if (evidenceState.blocked()) return snapshot;
		var context = contextOf(snapshot);
		if (!context.hasSemanticEvidence()) return snapshot;

		TransactionClassificationGateway client = gateway.getIfAvailable();
		if (client == null) throw new BusinessException(ErrorCode.AI_UNAVAILABLE);
		var suggestion = client.suggest(context);
		validate(suggestion);

		return transactions.execute(status -> {
			checkpoint.run();
			evidenceChange.lockBusiness(businessId);
			var currentEvidence = evidence.classificationState(snapshot);
			RecurringPatternEntity current = patterns.findByPublicIdForUpdate(candidateId, businessId)
					.filter(row -> visibleFromStore(row, storeId))
					.orElseThrow(() -> new BusinessException(ErrorCode.CANDIDATE_NOT_FOUND));
			ensureEligible(current);
			if (currentEvidence.blocked() || !evidenceState.equals(currentEvidence)
					|| !revision.equals(current.getUpdatedAt()) || !context.equals(contextOf(current))) return current;
			current.applyAiSuggestion(suggestion.category(), suggestion.confidenceBasisPoints(),
					suggestion.reason(), Instant.now(clock));
			return current;
		});
	}

	private RecurringPatternEntity findVisible(long businessId, Long storeId, String candidateId) {
		return patterns.findByPublicIdAndBusinessId(candidateId, businessId)
				.filter(row -> visibleFromStore(row, storeId))
				.orElseThrow(() -> new BusinessException(ErrorCode.CANDIDATE_NOT_FOUND));
	}

	private static void ensureEligible(RecurringPatternEntity row) {
		if (row.isProcessed() || row.isEvidenceChanged() || row.getConfirmedCategory() != null)
			throw new BusinessException(ErrorCode.CANDIDATE_ALREADY_PROCESSED);
		if (row.getCategorySource() != ClassificationSource.MERCHANT_RULE
				|| row.effectiveCategory() != RecurringCategory.UNCLASSIFIED)
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "AI 분류 대상이 아닙니다.");
	}

	private TransactionClassificationGateway.Context contextOf(RecurringPatternEntity row) {
		String countBand = row.getOccurrenceCount() >= 10 ? "MANY"
				: row.getOccurrenceCount() >= 3 ? "THREE_OR_MORE" : "TWO";
		String amountPattern = row.getAmountVariance() == null ? "UNKNOWN"
				: DetectedCandidate.amountsLookMixed(row.getAmountVariance(), row.getAverageAmount())
						? "MIXED" : "STABLE";
		return new TransactionClassificationGateway.Context(row.getDirection(), row.getFrequency(),
				countBand, amountPattern, row.alternativeCategories().stream().filter(ALLOWED::contains).distinct().toList(),
				com.ssafy.apseogage.financial.transaction.domain.ClassificationText.retain(evidence.classificationDescriptions(
						row.getRecurringPatternId(), row.getBusinessId(), row.getStoreId())), row.getMerchantNameNormalized());
	}

	private static void validate(TransactionClassificationGateway.Suggestion suggestion) {
		if (suggestion == null || suggestion.category() == null || suggestion.reason() == null
				|| suggestion.reason().isBlank() || suggestion.reason().length() > 500
				|| suggestion.confidenceBasisPoints() < 0 || suggestion.confidenceBasisPoints() > 10_000
				|| suggestion.category() == RecurringCategory.OTHER
				|| suggestion.category() == RecurringCategory.UNCLASSIFIED && suggestion.confidenceBasisPoints() >= 6000
				|| suggestion.category() != RecurringCategory.UNCLASSIFIED
					&& !ALLOWED.contains(suggestion.category())) {
			throw new BusinessException(ErrorCode.AI_SCHEMA_ERROR);
		}
	}

	private static boolean visibleFromStore(RecurringPatternEntity row, Long storeId) {
		return row.getStoreId() == null || java.util.Objects.equals(row.getStoreId(), storeId);
	}
}
