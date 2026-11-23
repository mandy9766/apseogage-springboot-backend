package com.ssafy.apseogage.financial.integration.domain;

import java.util.List;

/**
 * 정산 파일 파싱 결과 (FR-DATA-010 "오류 행과 오류 이유, 정상 행 수를 반환한다").
 *
 * <p>부분 실패를 전체 실패로 바꾸지 않는다. 정상 행은 적재하고 오류 행은 사유와 함께 남긴다.
 *
 * @param invalidRows {@code import_file.validation_errors} (JSONB) 로 그대로 간다
 */
public record SettlementImportResult(
		List<NormalizedSettlementExpectation> validRows,
		List<InvalidRow> invalidRows,
		int totalRowCount) {

	/**
	 * @param rowNumber 1부터. 헤더 행은 세지 않는다
	 * @param reason 사용자에게 그대로 보여줄 사유. 셀 값 원문을 넣지 않는다
	 */
	public record InvalidRow(int rowNumber, String column, String reason) {
	}
}
