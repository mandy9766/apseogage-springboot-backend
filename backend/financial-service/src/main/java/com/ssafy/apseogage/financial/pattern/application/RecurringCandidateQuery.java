package com.ssafy.apseogage.financial.pattern.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.pattern.domain.NextOccurrence;
import com.ssafy.apseogage.financial.pattern.domain.PatternStatus;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEntity;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEvidenceReader;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEvidenceReader.EvidenceRow;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code REC-01} 후보 목록 유스케이스 (FR-NORM-005, FR-NORM-013).
 *
 * <p>하는 일은 조립이다. 필터·정렬·페이지는 {@link RecurringPatternRepository#findForReview}
 * 가 DB 에서 끝내고, 여기서는 그 한 페이지의 후보에 근거 거래·Twin 버전·다음 발생일을
 * 붙인다. <b>판정은 하지 않는다</b> — 무엇이 확인 대상인지는 저장 시점에 이미 정해져 있다.
 *
 * <h2>기준일은 여기서 읽는다</h2>
 * {@link NextOccurrence} 는 시계를 읽지 않는다 (FR-NORM-004). 기준일을 만드는 것은 이
 * 계층의 몫이고 {@link Clock} 빈을 받아 {@code LocalDate.now(clock)} 한 번으로 고정한다 —
 * 한 페이지 안의 후보들이 같은 기준일을 본다.
 */
@Service
public class RecurringCandidateQuery {

	/** 규약상 기본 20, 최대 100 (API 공통규약 §4). */
	public static final int DEFAULT_SIZE = 20;
	public static final int MAX_SIZE = 100;

	private final RecurringPatternRepository patterns;
	private final RecurringPatternEvidenceReader evidence;
	private final Clock clock;

	public RecurringCandidateQuery(
			RecurringPatternRepository patterns,
			RecurringPatternEvidenceReader evidence,
			Clock clock) {

		this.patterns = patterns;
		this.evidence = evidence;
		this.clock = clock;
	}

	/**
	 * 매장의 후보 한 페이지.
	 *
	 * @param businessId 사업장. 권한 경계 — Gateway 가 판정해 헤더로 넘긴 값이다
	 * @param storeId    매장. 분석 단위. 사업자 공용 후보({@code store_id IS NULL})도 포함된다
	 * @param status     상태 필터. {@code null} 이면 전체
	 * @param page       0 부터
	 * @param size       1~100. 벗어나면 잘라낸다 — 규약이 "최대 100" 이라고만 정했다
	 * @throws BusinessException {@code VALIDATION_ERROR} — 음수 페이지
	 */
	@Transactional(readOnly = true)
	public Page<RecurringCandidateView> list(
			long businessId, long storeId, PatternStatus status, int page, int size) {

		if (page < 0) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "페이지 번호는 0 이상이어야 합니다.");
		}
		int effectiveSize = Math.min(Math.max(size, 1), MAX_SIZE);

		// 정렬은 쿼리의 ORDER BY 가 한다. Pageable 에 Sort 를 넣으면 네이티브 쿼리와 충돌한다.
		Page<RecurringPatternEntity> rows = patterns.findForReview(
				businessId, storeId, status == null ? null : status.name(),
				PageRequest.of(page, effectiveSize));

		List<Long> ids = rows.getContent().stream().map(RecurringPatternEntity::getRecurringPatternId).toList();
		Map<Long, List<EvidenceRow>> evidenceById = evidence.evidenceByPattern(ids);
		Map<Long, Long> twinVersionById = evidence.reflectedTwinVersionByPattern(ids);
		LocalDate baseDate = LocalDate.now(clock);

		return rows.map(row -> new RecurringCandidateView(
				row,
				evidenceById.getOrDefault(row.getRecurringPatternId(), List.of()),
				twinVersionById.get(row.getRecurringPatternId()),
				NextOccurrence.forStored(
						row.getFrequency(), row.getExpectedDay(), row.getLastOccurredOn(),
						row.getEndsAt(), baseDate).orElse(null)));
	}
}
