package com.ssafy.apseogage.financial.transaction.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringEvidenceChange;
import com.ssafy.apseogage.financial.transaction.domain.ApplyScope;
import com.ssafy.apseogage.financial.transaction.domain.ChangeKind;
import com.ssafy.apseogage.financial.transaction.domain.ScopeToken;
import com.ssafy.apseogage.financial.transaction.infrastructure.ClassificationRuleStore;
import com.ssafy.apseogage.financial.transaction.infrastructure.ClassificationScopeReader;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter.Decision;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter.State;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 거래 분류 변경 · 분석 제외 ({@code TX-02} / {@code FIN-I16}).
 *
 * <h2>순서가 설계다 — 잠금 → 검증 → 변경</h2>
 *
 * <pre>
 * 1. 규칙 행 확보·잠금        (거래처 단위 직렬화)
 * 2. 대상 거래 조회 + FOR UPDATE     → 여기서 나온 ID 목록을 L 이라 한다
 * 3. scopeToken 재계산·비교    ← 잠근 뒤에 검증한다
 * 4. L 로만 갱신 · 규칙 갱신 · 이력 기록
 * </pre>
 *
 * <p>검증하고 나서 잠그면 그 사이에 대상이 바뀐다. 그리고 <b>4 는 조건이 아니라 {@code L} 로
 * 갱신한다</b> — 조건으로 다시 조회하면 검증 이후 커밋된 신규 거래까지 포함된다.
 *
 * <p>잠금이 보장하는 범위를 정확히 적는다. {@code FOR UPDATE} 는 <b>조회된 행의 변경</b>만
 * 막고 새 행 삽입은 막지 못한다. 커밋된 신규 유입을 잡는 것은 3 단계의 다이제스트 비교다.
 * 아직 커밋되지 않은 것은 둘 다 잡지 못한다 (Spec §미해결 2).
 */
@Service
public class TransactionClassificationChange {

	/**
	 * @param affectedTransactionCount 이번 호출이 <b>실제로 바꾼</b> 수. 같은 요청이라도 달라질 수 있다
	 */
	public record Result(
			String transactionId,
			String category,
			String classificationSource,
			boolean excluded,
			ApplyScope appliedScope,
			int affectedTransactionCount,
			ClassificationRuleStore.Rule createdRule,
			String memo,
			boolean twinRebuildRequired, boolean oneTime) {
	}

	private final ClassificationScopeReader scope;
	private final ClassificationRuleStore rules;
	private final TransactionClassificationWriter writer;
	private final Clock clock;
	private final RecurringEvidenceChange evidence;

	public TransactionClassificationChange(
			ClassificationScopeReader scope,
			ClassificationRuleStore rules,
			TransactionClassificationWriter writer,
			Clock clock, RecurringEvidenceChange evidence) {

		this.scope = scope;
		this.rules = rules;
		this.writer = writer;
		this.clock = clock;
		this.evidence = evidence;
	}

	@Transactional
	public Result apply(long businessId, long storeId, long actorUserId, String requestId,
			String transactionPublicId, ApplyScope requested, Decision decision, String scopeToken) {

		OffsetDateTime now = OffsetDateTime.now(clock);
		if (decision.oneTime() != null && requested != ApplyScope.THIS_ONLY) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "일회성 여부는 이번 거래에만 적용할 수 있습니다.");
		}
		if (decision.oneTime() != null) evidence.lockBusiness(businessId);

		var base = scope.findBase(businessId, storeId, transactionPublicId)
				.orElseThrow(() -> new BusinessException(ErrorCode.TRANSACTION_NOT_FOUND));
		ApplyScope effective = scope.effectiveScope(requested, base);

		// ① 거래처 단위 직렬화. 규칙이 필요한 범위일 때만 잡는다 — THIS_ONLY 까지 줄 세우면
		//    같은 거래처의 개별 수정이 전부 일괄 뒤로 밀린다.
		ClassificationRuleStore.Rule rule = null;
		boolean retiringRule = false;
		if (effective.isBulk()) {
			boolean excluding = Boolean.TRUE.equals(decision.excluded());

			// 규칙은 "앞으로 들어올 거래에 다시 적용할 내용" 이다. 분류도 제외도 담지 않은
			// 요청 — 이를테면 제외 해제만 하는 요청 — 은 재적용할 내용이 없으므로 규칙을
			// 만들지 않는다. 빈 결정을 저장하지 않는 것은 V8 의 decision CHECK 와 같은 판단이다.
			//
			// 이미 규칙이 있으면 그 규칙의 결정을 갱신한다 (아래 updateDecision).
			boolean carriesDecision = decision.category() != null || excluding;
			rule = carriesDecision
					? rules.acquire(businessId, storeId, actorUserId,
							base.counterparty(), base.direction(),
							decision.category(), excluding, decision.excludeReason(), now)
							// 상한 번 넘게 되돌리기가 끼어들었다면 사용자가 확인한 상태가 이미 아니다.
							// 500 이 아니라 재확인을 요구한다 (Spec §핵심 설계 8 — 만들고 잠그는 사이).
							.orElseThrow(() -> new BusinessException(ErrorCode.CLASSIFICATION_SCOPE_CHANGED))
					: rules.lockActive(storeId, base.counterparty(), base.direction()).orElse(null);

			// 기존 규칙이 제외만 하던 것인데 사용자가 제외를 풀면, 그 규칙은 할 일이 없어진다.
			// 빈 규칙을 남기지 않고 폐기한다 — 남겨 두면 앞으로 들어올 거래를 다시 제외한다.
			retiringRule = rule != null && !carriesDecision
					&& rule.category() == null && Boolean.FALSE.equals(decision.excluded());
		}

		// ② 잠근다. 삽입은 막지 못한다 — ③ 이 잡는다.
		List<ClassificationScopeReader.Target> targets =
				scope.findTargets(businessId, storeId, base, effective, true);
		if (Boolean.TRUE.equals(decision.oneTime()) && !evidence.isObservedExpenditure(base.cashFlowEventId())) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "발생한 현금 지출만 일회성으로 확인할 수 있습니다.");
		}

		// ③ 잠근 뒤에 검증한다. 기준은 effective 가 아니라 **요청** 범위다 — 확인한 일괄 대상이
		//    기준 거래의 거래처 소실로 THIS_ONLY 로 줄어들었어도 사용자가 확인한 것은 일괄이었다.
		//    처음부터 거래처가 없던 거래는 TX-05 가 THIS_ONLY 토큰을 내렸으므로 같은 토큰이
		//    재계산돼 그대로 적용된다 (3차 코드 리뷰).
		if (requested.isBulk()) {
			String actual = scope.tokenOf(effective, storeId, base, targets);
			if (!ScopeToken.matches(actual, scopeToken)) {
				// 아무것도 바꾸지 않는다. 부분 적용하지 않는다.
				throw new BusinessException(ErrorCode.CLASSIFICATION_SCOPE_CHANGED);
			}
		}

		// ④ 검증한 L 로만 갱신한다. 조건을 다시 평가해 대상을 넓히지 않는다.
		List<Long> ids = targets.stream().map(ClassificationScopeReader.Target::cashFlowEventId).toList();
		Map<Long, State> before = new HashMap<>();
		Map<Long, Long> owner = new HashMap<>();
		writer.statesOf(ids).forEach(s -> {
			before.put(s.cashFlowEventId(), s.state());
			owner.put(s.cashFlowEventId(), s.owningChangeId());
		});

		int changed = 0;
		for (long id : ids) {
			State current = before.get(id);
			State next = decision.applyTo(current);

			Long currentOwner = owner.get(id);
			// 이 규칙이 이미 소유 중인가. 소유 여부가 kind 와 복원 기준을 함께 정한다.
			boolean alreadyOwned = rule != null && writer.ownedBy(currentOwner, rule.id());
			// 개별 수정은 소유를 사용자에게 가져온다. 값이 같아도 소유는 달라질 수 있다.
			Long nextOwner = rule == null ? null : currentOwner;
			boolean ownershipMoves = rule == null
					? currentOwner != null
					: !alreadyOwned;

			if (current.equals(next) && !ownershipMoves) {
				// 값도 같고 소유도 그대로면 아무 일도 없었다. 버전을 올리면 아무것도 바꾸지
				// 않은 요청이 남의 토큰을 무효화한다 (Spec §핵심 설계 4).
				continue;
			}

			ChangeKind kind;
			if (rule == null) {
				kind = ChangeKind.INDIVIDUAL_EDIT;
			} else if (alreadyOwned) {
				// 규칙이 자기가 만든 값을 고치는 것이다. 새 RULE_APPLY 를 만들면 복원 기준이
				// 규칙 자신의 값으로 덮여, 되돌렸을 때 규칙의 이전 버전이 남는다
				// (Spec §핵심 설계 7).
				kind = ChangeKind.RULE_VALUE_CHANGE;
			} else {
				kind = ChangeKind.RULE_APPLY;
			}

			long changeId = writer.record(id, rule == null ? null : rule.id(), kind,
					current, next, actorUserId, requestId, now);

			if (kind == ChangeKind.RULE_APPLY) {
				// 소유를 새로 가져온다 — 이 행이 복원 기준이 된다.
				nextOwner = changeId;
			}
			if (retiringRule) {
				// 폐기될 규칙이 거래를 소유한 채 남으면 되돌리기 상태와 어긋난다.
				nextOwner = null;
			}
			// 개별 수정이면 null 이라 규칙 소유가 끊긴다. 값이 같아도 이 해제는 일어난다.
			writer.applyTo(id, next, nextOwner, now);
			if (current.oneTime() != next.oneTime()) {
				evidence.invalidate(businessId, storeId, id, changeId, now);
			}
			changed++;
		}

		if (retiringRule) {
			rules.markReverted(rule.id(), now);
		} else if (rule != null) {
			rules.updateDecision(rule.id(), decision.category(), decision.excluded(),
					decision.excludeReason(), now);
		}

		State appliedState = decision.applyTo(before.get(base.cashFlowEventId()));
		return new Result(
				base.publicId(),
				appliedState.category(),
				appliedState.classificationSource(),
				appliedState.excluded(),
				effective,
				changed,
				// 폐기한 규칙을 돌려주면 화면이 "되돌리기" 를 띄우고, 누르면 TX-04 가 409 다.
				// 계약대로 null 로 내린다 — 재적용할 내용이 없는 요청이었다 (tx.md TX-02 §2).
				retiringRule ? null : rule,
				appliedState.memo(),
				// 신호일 뿐이다. Twin 반영 완료를 뜻하지 않는다 (BE-019 · BE-020).
				changed > 0, appliedState.oneTime());
	}
}
