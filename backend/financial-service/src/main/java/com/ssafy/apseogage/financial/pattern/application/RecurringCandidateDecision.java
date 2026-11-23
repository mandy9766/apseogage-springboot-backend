package com.ssafy.apseogage.financial.pattern.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.pattern.domain.PatternStatus;
import com.ssafy.apseogage.financial.pattern.domain.RecurringCategory;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEntity;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternRepository;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringEvidenceChange;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code REC-02} 후보 확인·수정·제외 유스케이스 (FR-NORM-006, FR-NORM-008, FR-NORM-010).
 *
 * <h2>여기서 하는 판정 셋</h2>
 * <ol>
 *   <li><b>소유</b> — 다른 사업장의 후보는 {@code 404} 다. {@code 403} 을 쓰지 않는다
 *   <li><b>상태</b> — {@code DETECTED} 가 아니면 {@code 409}. 재확정을 허용하면 "이미 답한
 *       질문"과 "아직 답하지 않은 질문"의 구분이 사라진다
 *   <li><b>필수값</b> — {@code MODIFIED} 인데 확정 분류가 없으면 {@code 400}
 * </ol>
 *
 * <p>도메인({@link RecurringPatternEntity#applyDecision})도 같은 규칙을 막지만 거기서는
 * {@code IllegalStateException} 이 나온다 — 어느 오류 코드로 내릴지는 계약을 아는 이
 * 계층이 정한다. 도메인 쪽은 마지막 방어선이다.
 */
@Service
public class RecurringCandidateDecision {

	private final RecurringPatternRepository patterns;
	private final Clock clock;
	private final RecurringEvidenceChange evidence;

	public RecurringCandidateDecision(RecurringPatternRepository patterns, Clock clock, RecurringEvidenceChange evidence) {
		this.patterns = patterns;
		this.clock = clock;
		this.evidence = evidence;
	}

	/**
	 * 사용자의 결정을 적용한다.
	 *
	 * @param businessId 사업장. 권한 경계 — Gateway 가 판정해 헤더로 넘긴 값이다
	 * @param storeId    매장. 경로의 값이며 헤더와 이미 대조됐다
	 * @param candidateId 공개 식별자 ({@code rp_...})
	 * @param decision   {@code CONFIRMED} · {@code MODIFIED} · {@code EXCLUDED}
	 * @param category   확정 분류. {@code MODIFIED} 면 필수, 그 외 선택
	 * @param amount     확정 금액(원). {@code null} 이면 변경 없음
	 * @param label      사용자 지정 명칭. {@code null} 이면 변경 없음
	 * @param endsAt     반복 종료 예정일. {@code null} 이면 변경 없음
	 * @return 갱신된 행. 트랜잭션 안에서 반환하므로 호출자는 읽기만 한다
	 * @throws BusinessException {@code CANDIDATE_NOT_FOUND} · {@code CANDIDATE_ALREADY_PROCESSED}
	 *                           · {@code VALIDATION_ERROR}
	 */
	@Transactional
	public RecurringPatternEntity apply(
			long businessId, long storeId, String candidateId,
			PatternStatus decision, RecurringCategory category,
			Long amount, String label, LocalDate endsAt) {

		if (decision == null || decision == PatternStatus.DETECTED) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "처리 결과를 확인해 주세요.");
		}
		if (decision == PatternStatus.MODIFIED && category == null) {
			// 계약이 명시한 400 조건이다 — 무엇을 수정했는지 없이 MODIFIED 일 수 없다.
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "수정할 분류를 선택해 주세요.");
		}
		if (amount != null && amount < 0) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "금액은 0원 이상이어야 합니다.");
		}

		// 잠그고 읽는다. 더블클릭이면 진 쪽이 기다렸다가 갱신된 상태를 보고 409 를 만든다.
		// 사업장은 쿼리가 거른다 — 남의 행을 잠그지 않는다.
		evidence.lockBusiness(businessId);
		RecurringPatternEntity pattern = patterns.findByPublicIdForUpdate(candidateId, businessId)
				.filter(row -> visibleFromStore(row, storeId))
				.orElseThrow(() -> new BusinessException(ErrorCode.CANDIDATE_NOT_FOUND));

		if (pattern.isProcessed()) {
			throw new BusinessException(ErrorCode.CANDIDATE_ALREADY_PROCESSED);
		}
		if (decision != PatternStatus.EXCLUDED && pattern.isEvidenceChanged() && !evidence.hasEligibleEvidence(pattern, storeId)) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "반복 근거 거래가 없습니다. 일회성 지출을 복원하거나 후보를 제외해 주세요.");
		}

		pattern.applyDecision(decision, category, amount, label, endsAt, Instant.now(clock));
		return pattern;
	}

	/**
	 * 이 매장 경로에서 보이는 후보인가.
	 *
	 * <p>사업장은 쿼리가 이미 걸렀다. 매장은 <b>같거나 사업자 공용({@code null})</b> 이면
	 * 된다 — {@code REC-01} 이 공용 후보를 매장 목록에 포함하므로, 화면에 보이는 후보를
	 * 누를 수 없는 상태를 만들지 않는다.
	 */
	private static boolean visibleFromStore(RecurringPatternEntity pattern, long storeId) {
		return pattern.getStoreId() == null || pattern.getStoreId() == storeId;
	}
}
