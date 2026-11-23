package com.ssafy.apseogage.financial.pattern.application;

import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEntity;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEvidenceReader.EvidenceRow;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * 후보 한 건의 <b>조회 시점</b> 읽기 모델.
 *
 * <p>저장된 행({@link RecurringPatternEntity})에 조회할 때만 생기는 값을 얹는다 —
 * 근거 거래, 반영된 Twin 버전, 기준일로 계산한 다음 발생일. 응답 DTO 는 이것을 계약
 * 모양으로 옮긴다. 도메인·저장 모양과 계약 모양을 한 타입에 섞지 않는다.
 *
 * @param pattern                저장된 행
 * @param evidence               근거 거래. 발생일 내림차순. 없으면 빈 목록
 * @param reflectedTwinVersionNo 반영된 Twin 버전. 미반영이면 {@code null}
 * @param expectedNextAt         기준일 이후 다음 발생일. 계산 불가·종료면 {@code null}
 */
public record RecurringCandidateView(
		RecurringPatternEntity pattern,
		List<EvidenceRow> evidence,
		Long reflectedTwinVersionNo,
		LocalDate expectedNextAt) {

	public RecurringCandidateView {
		Objects.requireNonNull(pattern, "pattern");
		Objects.requireNonNull(evidence, "evidence");
		evidence = List.copyOf(evidence);
	}
}
