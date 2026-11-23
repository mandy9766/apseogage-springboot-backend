package com.ssafy.apseogage.financial.pattern.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.pattern.domain.PatternStatus;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringBulkConfirmEntity;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringBulkConfirmItemEntity;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringBulkConfirmItemRepository;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringBulkConfirmRepository;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEntity;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternRepository;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringEvidenceChange;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code REC-03} 의 트랜잭션 단위 (BR-022).
 *
 * <h2>왜 {@link RecurringCandidateBulkConfirm} 과 나뉘어 있는가</h2>
 * 키 INSERT 가 경합에서 지면 그 트랜잭션은 롤백되고, 저장된 결과를 읽으려면 <b>새
 * 트랜잭션</b>이 필요하다. 두 단계를 한 클래스의 메서드로 두면 자기 호출이라 프록시를
 * 타지 않아 {@code @Transactional} 이 무시된다. 그래서 빈을 나눈다.
 */
@Component
public class BulkConfirmExecutor {

	static final String REASON_ALREADY_PROCESSED = "이미 처리된 후보입니다.";
	static final String REASON_NOT_FOUND = "반복 거래 후보를 찾을 수 없습니다.";

	private final RecurringPatternRepository patterns;
	private final RecurringBulkConfirmRepository confirms;
	private final RecurringBulkConfirmItemRepository items;
	private final Clock clock;
	private final RecurringEvidenceChange evidence;

	public BulkConfirmExecutor(
			RecurringPatternRepository patterns,
			RecurringBulkConfirmRepository confirms,
			RecurringBulkConfirmItemRepository items,
			Clock clock, RecurringEvidenceChange evidence) {

		this.patterns = patterns;
		this.confirms = confirms;
		this.items = items;
		this.clock = clock;
		this.evidence = evidence;
	}

	/**
	 * 접수 · 처리 · 결과 저장을 <b>한 트랜잭션</b>에서 한다.
	 *
	 * <p>후보 상태 변경과 결과 저장이 갈리면 "확정은 됐는데 재요청이 실패로 답하는"
	 * 상태가 생긴다.
	 *
	 * <p>같은 키가 이미 있으면 처리하지 않고 저장된 결과를 준다.
	 *
	 * @param candidateIds 중복 제거·정렬된 목록. 잠금 순서가 고정돼 교착이 생기지 않는다
	 * @throws org.springframework.dao.DataIntegrityViolationException 같은 키의 동시 요청에서 졌다
	 */
	@Transactional
	public BulkConfirmResult execute(
			long businessId, long storeId, String idempotencyKey, String hash,
			PatternStatus decision, List<String> candidateIds) {

		Optional<RecurringBulkConfirmEntity> existing =
				confirms.findByBusinessIdAndStoreIdAndIdempotencyKey(businessId, storeId, idempotencyKey);
		if (existing.isPresent()) {
			return storedResultOf(existing.get(), hash);
		}

		Instant now = Instant.now(clock);
		evidence.lockBusiness(businessId);
		RecurringBulkConfirmEntity accepted = confirms.saveAndFlush(
				RecurringBulkConfirmEntity.accept(businessId, storeId, idempotencyKey, hash, now));

		List<RecurringBulkConfirmItemEntity> outcomes = new ArrayList<>(candidateIds.size());
		for (String candidateId : candidateIds) {
			outcomes.add(processOne(accepted.getRecurringBulkConfirmId(),
					businessId, storeId, candidateId, decision, now));
		}
		items.saveAll(outcomes);

		return BulkConfirmResult.from(outcomes);
	}

	/**
	 * 이미 접수된 키의 결과를 새 트랜잭션에서 읽는다.
	 *
	 * <p>경합에서 진 뒤 부르는 경로다 — 진 트랜잭션은 롤백된 상태라 거기서는 읽을 수 없다.
	 *
	 * @return 이긴 쪽의 결과. 아직 커밋 전이면 비어 있다
	 */
	@Transactional(readOnly = true)
	public Optional<BulkConfirmResult> replay(
			long businessId, long storeId, String idempotencyKey, String hash) {

		return confirms.findByBusinessIdAndStoreIdAndIdempotencyKey(businessId, storeId, idempotencyKey)
				.map(accepted -> storedResultOf(accepted, hash));
	}

	/**
	 * 후보 하나. <b>예외를 던지지 않는다</b> — 실패도 결과값이다.
	 *
	 * <p>예외로 던지면 성공한 확정까지 롤백된다. 계약은 부분 실패를 {@code 200} +
	 * {@code failures} 로 돌려주라고 정했다.
	 *
	 * <p>소유 판정은 {@code REC-02} 와 같다 — 사업장은 쿼리가 거르고(남의 행을 잠그지
	 * 않는다), 매장은 같거나 사업자 공용({@code null})이면 된다.
	 */
	private RecurringBulkConfirmItemEntity processOne(
			long bulkConfirmId, long businessId, long storeId,
			String candidateId, PatternStatus decision, Instant now) {

		Optional<RecurringPatternEntity> found = patterns.findByPublicIdForUpdate(candidateId, businessId)
				.filter(row -> visibleFromStore(row, storeId));
		if (found.isEmpty()) {
			return RecurringBulkConfirmItemEntity.failed(bulkConfirmId, candidateId, REASON_NOT_FOUND);
		}

		RecurringPatternEntity pattern = found.get();
		if (pattern.isProcessed()) {
			return RecurringBulkConfirmItemEntity.failed(
					bulkConfirmId, candidateId, REASON_ALREADY_PROCESSED);
		}

		// 일괄에는 분류·금액·명칭이 없다. 상태만 바꾼다.
		if (decision == PatternStatus.CONFIRMED && pattern.isEvidenceChanged()) {
			return RecurringBulkConfirmItemEntity.failed(bulkConfirmId, candidateId,
					"근거 거래가 변경되었습니다. 후보별로 다시 확인해 주세요.");
		}
		pattern.applyDecision(decision, null, null, null, null, now);
		return RecurringBulkConfirmItemEntity.succeeded(bulkConfirmId, candidateId);
	}

	/** 저장된 결과. 같은 키에 다른 내용이 왔으면 주지 않는다 — 그 키는 다른 요청의 것이다. */
	private BulkConfirmResult storedResultOf(RecurringBulkConfirmEntity accepted, String hash) {
		if (!accepted.matches(hash)) {
			throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
		}
		return BulkConfirmResult.from(
				items.findByRecurringBulkConfirmIdOrderByCandidatePublicIdAsc(
						accepted.getRecurringBulkConfirmId()));
	}

	private static boolean visibleFromStore(RecurringPatternEntity pattern, long storeId) {
		return pattern.getStoreId() == null || pattern.getStoreId() == storeId;
	}
}
