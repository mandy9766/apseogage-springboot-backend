package com.ssafy.apseogage.financial.datasource.presentation;

import com.ssafy.apseogage.financial.datasource.domain.AdapterExposure;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * DS-07 요청 본문.
 *
 * <h2>직접 입력 필드를 받지 않는다 (OI-037)</h2>
 * 계약은 {@code bankCode} + {@code accountNumber} 직접 입력을 <b>"계좌 목록을 제공하지
 * 않는 Adapter만"</b> 허용한다. SSAFY·MOCK 둘 다 목록을 주므로 이번 범위에 해당하는
 * Adapter 가 없다.
 *
 * <p>받아 두고 무시하는 대신 <b>아예 필드를 두지 않는다.</b> 알 수 없는 필드는 Jackson 이
 * 무시하므로 클라이언트가 보내도 오류가 되지 않는데, 그것이 오히려 낫다 —
 * 있는 필드를 조용히 버리면 "보냈는데 왜 안 먹지" 가 되고, 없는 필드는 계약 문서를 보게 한다.
 *
 * <p>근본 이유는 DS-08 이 계좌번호 원문을 <b>저장하지 않고</b> 제공자 목록에서 다시 찾기
 * 때문이다. 목록에 없는 계좌는 확인을 끝낼 방법이 없다.
 *
 * @param accountId DS-06 에서 고른 제공자 외부 계좌 식별자
 * @param adapterMode {@code REAL} 또는 {@code MOCK}. {@code FILE} 은 계좌 경로에 없다
 */
public record StartVerificationRequest(
		@NotNull ProviderCode provider,
		@NotBlank String accountId,
		@NotNull AdapterExposure adapterMode) {
}
