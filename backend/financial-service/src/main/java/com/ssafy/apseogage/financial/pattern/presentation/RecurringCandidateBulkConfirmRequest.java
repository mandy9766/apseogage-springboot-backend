package com.ssafy.apseogage.financial.pattern.presentation;

import com.ssafy.apseogage.financial.common.api.PublicId;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * {@code REC-03} 요청 본문 ({@code rec.md} §1).
 *
 * <h2>길이와 형식을 여기서 막는다</h2>
 * 컬럼이 {@code candidate_public_id VARCHAR(40)} 이라, 더 긴 값이 오면 PostgreSQL 이
 * {@code 22001} 로 거절하고 그것이 {@code DataIntegrityViolationException} 이 되어
 * <b>{@code 500}</b> 이 나간다. 게다가 {@code REC-03} 은 그 예외를 멱등성 키 경합으로
 * 오인해 재조회 경로로 들어가므로 진짜 원인이 가려진다.
 *
 * <p>{@link RecurringPatternEntity#fitReason} 이 시스템 생성값({@code category_reason})에
 * 대해 같은 실패 모드를 이미 다루고 있었는데, <b>훨씬 길어질 수 있는 사용자 입력에는
 * 없었다.</b> 2026-09-10 리뷰 지적이다.
 *
 * @param candidateIds 대상 후보 공개 식별자. 빈 배열은 {@code 400}
 * @param status       {@code CONFIRMED} 또는 {@code EXCLUDED}. {@code MODIFIED} 는
 *                     후보마다 분류가 달라 일괄로 할 수 없다
 */
public record RecurringCandidateBulkConfirmRequest(
		@Size(max = MAX_CANDIDATES, message = "한 번에 확정할 수 있는 후보는 " + MAX_CANDIDATES + "건까지입니다.")
		List<
				@NotBlank
				@Size(max = PublicId.MAX_LENGTH)
				@Pattern(regexp = CANDIDATE_ID_FORMAT, message = "후보 식별자 형식이 올바르지 않습니다.")
				String> candidateIds,
		String status) {

	/**
	 * 한 요청의 후보 상한.
	 *
	 * <p>{@code REC-01} 이 페이지를 100 으로 자르므로 화면이 한 번에 보여주는 것도 100 개다
	 * (API 공통규약 §4). "이 페이지 전체 선택" 이 상한을 넘지 않는다.
	 *
	 * <p>상한이 없으면 {@code BulkConfirmExecutor} 가 한 트랜잭션에서 원소마다
	 * {@code SELECT … FOR UPDATE} 를 돌며 행 잠금을 끝까지 쥔다.
	 */
	public static final int MAX_CANDIDATES = 100;

	/**
	 * 공개 식별자 형식. 접두어 {@code rp_} 뒤에 영숫자다.
	 *
	 * <p>길이만 막으면 개행이 들어올 수 있고, 그러면 {@code RecurringCandidateBulkConfirm.hashOf}
	 * 가 줄바꿈으로 목록을 잇는 전제가 깨져 서로 다른 요청이 같은 해시를 갖게 된다.
	 * 그 주석이 <i>"공개 식별자에 줄바꿈은 들어갈 수 없다"</i> 고 가정한 것을 여기서 강제한다.
	 */
	public static final String CANDIDATE_ID_FORMAT = "rp_[0-9A-Za-z]+";
}
