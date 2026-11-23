package com.ssafy.apseogage.financial.transaction.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.transaction.domain.ChangeKind;
import com.ssafy.apseogage.financial.transaction.infrastructure.ClassificationRuleStore;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter.State;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 분류 규칙 되돌리기 ({@code TX-04} / {@code FIN-I18}).
 *
 * <p><b>규칙 적용 이후 사용자가 개별로 고친 거래는 되돌리지 않는다.</b> 더 최신 사용자
 * 결정이기 때문이다 ({@code BR-004}). 판별은 소유 포인터가 한다 — 개별 수정이 포인터를
 * 끊었으므로 복원 조건에서 자동으로 빠진다.
 *
 * <p>복원 · 버전 증가 · {@code REVERT} 기록 · 규칙 상태 변경이 <b>같은 트랜잭션</b>이다.
 * 이력 저장이 실패하면 복원도 롤백된다 — 되돌아갔는데 기록이 없는 상태를 만들지 않는다.
 */
@Service
public class ClassificationRuleRevert {

	/**
	 * @param revertedCount 실제로 복원한 거래 수
	 * @param skippedCount  이후 개별 수정되어 건너뛴 거래 수. <b>거래 단위</b>로 센다 —
	 *                      이력 행 수로 세면 한 거래에 적용이 둘 쌓였을 때 정상 복원인데도
	 *                      건너뜀이 된다
	 */
	public record Result(String ruleId, int revertedCount, int skippedCount, boolean twinRebuildRequired) {
	}

	private final ClassificationRuleStore rules;
	private final TransactionClassificationWriter writer;
	private final Clock clock;

	public ClassificationRuleRevert(
			ClassificationRuleStore rules, TransactionClassificationWriter writer, Clock clock) {

		this.rules = rules;
		this.writer = writer;
		this.clock = clock;
	}

	@Transactional
	public Result revert(long businessId, long storeId, long actorUserId, String requestId, String rulePublicId) {
		OffsetDateTime now = OffsetDateTime.now(clock);

		// 규칙 행을 잠가 적용과 되돌리기를 직렬화한다.
		ClassificationRuleStore.Rule rule = rules.lockByPublicId(businessId, storeId, rulePublicId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RULE_NOT_FOUND));
		if (rule.businessWide()) {
			// V1 시절 규칙은 매장이 없어 사업장 전체에 걸린다. 매장 경로에서 되돌리면
			// 다른 매장 사용자가 예고 없이 규칙을 잃는다 — 영향 범위가 요청 범위를 넘는다.
			throw new BusinessException(ErrorCode.RULE_NOT_REVERTIBLE,
					"이 규칙은 사업장 전체에 적용된 규칙이라 매장에서 되돌릴 수 없습니다.");
		}
		if (!rule.revertible()) {
			// 비활성·시스템 규칙 또는 복원 근거가 보장되지 않는 V1 사용자 규칙이다.
			// 사용자 출처로 표시된다는 이유만으로 기존 규칙의 되돌리기를 열지 않는다.
			throw new BusinessException(ErrorCode.RULE_NOT_REVERTIBLE);
		}

		// 복원 직전 값. REVERT 이력의 before_* 는 최초 적용 값이 아니라 이 값이다 —
		// 감사는 "실제로 무엇에서 무엇으로 돌렸나" 에 답해야 한다.
		// 읽으면서 잠근다. 잠그지 않으면 이 조회와 복원 사이에 개별 수정이 커밋돼,
		// 복원되지 않은 거래에 REVERT 이력이 생긴다.
		Map<Long, State> beforeRevert = new HashMap<>();
		writer.ownedStates(rule.id()).forEach(s -> beforeRevert.put(s.cashFlowEventId(), s.state()));

		// 실제로 복원된 행만 돌려받는다. 감사 대상을 여기서 정한다.
		List<Long> restoredIds = writer.revert(rule.id(), now);

		Map<Long, State> afterRevert = new HashMap<>();
		writer.statesOfIds(restoredIds).forEach(s -> afterRevert.put(s.cashFlowEventId(), s.state()));

		// 복원된 거래에만 REVERT 를 남긴다. 건너뛴 거래는 아무것도 바꾸지 않았으므로
		// 남길 변경이 없다 — 그래서 REVERT 행 수 = revertedCount 다.
		for (long id : restoredIds) {
			writer.record(id, rule.id(), ChangeKind.REVERT,
					beforeRevert.get(id), afterRevert.get(id), actorUserId, requestId, now);
		}

		rules.markReverted(rule.id(), now);

		// 대상은 거래 단위 중복 제거 집합이다.
		int reverted = restoredIds.size();
		int everOwned = writer.everOwnedCount(rule.id());
		return new Result(rule.publicId(), reverted, Math.max(0, everOwned - reverted), reverted > 0);
	}
}
