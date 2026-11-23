package com.ssafy.apseogage.financial.integration.domain;

import java.io.InputStream;
import java.util.List;

/**
 * 카드·배달 정산 파일 Import 포트 (FR-DATA-008~010).
 *
 * <p>real 은 업로드된 엑셀을 파싱하고, mock 은 12개월 Seed 픽스처를 돌려준다.
 * 실제 정산 엑셀 샘플을 아직 확보하지 못했으므로 (open-issues OI-002, OI-003)
 * real 구현의 <b>헤더 대응표(Mapping Profile)만</b> 비어 있고 나머지 계약은 여기서 확정된다.
 *
 * <p>파싱 결과의 정합성 판정은 {@link NormalizedSettlementExpectation#amountsConsistent()} 다.
 * 어긋난 행을 보정하지 않고 {@link SettlementImportResult#invalidRows()} 로 돌려준다.
 */
public interface SettlementImportPort {

	ProviderCode provider();

	boolean real();

	/** 이 구현이 다루는 정산 채널. 카드와 배달은 파일 형태가 다르므로 구현도 다르다. */
	PaymentChannel channel();

	/**
	 * 정산 파일 1개를 정규화한다.
	 *
	 * @param originalFileName 확장자·헤더 판별에 쓴다
	 * @param content 원본 스트림. 호출자가 닫는다
	 */
	SettlementImportResult parse(Long businessId, String originalFileName, InputStream content);

	/**
	 * 이 구현이 인식하는 필수 열 목록 (FR-DATA-010 사전 검증 메시지에 쓴다).
	 *
	 * <p>실제 샘플 확보 전이면 비어 있을 수 있다. 비어 있다는 것 자체가
	 * "아직 이 채널의 파일을 파싱할 수 없다" 는 뜻이며, 화면은 그렇게 안내한다.
	 */
	List<String> requiredColumns();
}
