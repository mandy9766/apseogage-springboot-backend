package com.ssafy.apseogage.financial.transaction.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.transaction.domain.ApplyScope;
import com.ssafy.apseogage.financial.transaction.infrastructure.ClassificationScopeReader;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 적용 대상 조회 ({@code TX-05} / {@code FIN-I19}).
 *
 * <p>{@code FR-NORM-010} 의 <i>"적용 범위를 확인하고"</i> 를 충족하는 경로다. 적용 후 건수를
 * 알려주는 것으로 대신하지 않는다 — 이미 바뀐 뒤에 몇 건이 바뀌었다고 알려주는 것은 확인이
 * 아니라 통보다.
 *
 * <p>조건만이 아니라 <b>표본</b>도 내린다. 건수만으로는 무엇이 바뀔지 알 수 없다.
 */
@Service
public class ClassificationScopeQuery {

	/** 표본으로 내릴 거래 수. 화면이 판단할 만큼만 준다. */
	private static final int SAMPLE_SIZE = 5;

	public record MatchCondition(
			String counterparty, String direction, long storeId,
			OffsetDateTime periodFrom, OffsetDateTime periodTo) {
	}

	public record Sample(String transactionId, OffsetDateTime occurredAt, long amount, String category) {
	}

	public record Scope(
			ApplyScope appliedScope,
			MatchCondition matchCondition,
			int affectedTransactionCount,
			List<Sample> sample,
			String scopeToken) {
	}

	private final ClassificationScopeReader reader;

	public ClassificationScopeQuery(ClassificationScopeReader reader) {
		this.reader = reader;
	}

	@Transactional(readOnly = true)
	public Scope of(long businessId, long storeId, String transactionPublicId, ApplyScope requested) {
		var base = reader.findBase(businessId, storeId, transactionPublicId)
				.orElseThrow(() -> new BusinessException(ErrorCode.TRANSACTION_NOT_FOUND));

		// 거래처를 알 수 없으면 범위를 넓히지 않는다. 응답에 실제 범위를 밝힌다.
		ApplyScope effective = reader.effectiveScope(requested, base);
		List<ClassificationScopeReader.Target> targets =
				reader.findTargets(businessId, storeId, base, effective, false);

		OffsetDateTime from = targets.stream()
				.map(ClassificationScopeReader.Target::occurredAt)
				.filter(java.util.Objects::nonNull)
				.min(Comparator.naturalOrder()).orElse(null);
		OffsetDateTime to = targets.stream()
				.map(ClassificationScopeReader.Target::occurredAt)
				.filter(java.util.Objects::nonNull)
				.max(Comparator.naturalOrder()).orElse(null);

		List<Sample> sample = targets.stream()
				.sorted(Comparator.comparing(ClassificationScopeReader.Target::occurredAt,
						Comparator.nullsLast(Comparator.reverseOrder())))
				.limit(SAMPLE_SIZE)
				.map(t -> new Sample(t.publicId(), t.occurredAt(), t.amount(), t.category()))
				.toList();

		return new Scope(
				effective,
				new MatchCondition(base.counterparty(), base.direction(), storeId, from, to),
				targets.size(),
				sample,
				reader.tokenOf(effective, storeId, base, targets));
	}
}
