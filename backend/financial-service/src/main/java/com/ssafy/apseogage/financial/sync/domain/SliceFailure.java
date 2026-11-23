package com.ssafy.apseogage.financial.sync.domain;

import com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType;
import java.util.Objects;

/**
 * 슬라이스 하나가 실패한 이유와 <b>재시도해도 되는지</b>.
 *
 * <h2>왜 성공/실패 두 값으로는 부족한가</h2>
 * 인증 만료와 {@code 429} 가 같은 "실패" 로 떨어지면 둘을 같게 다루게 된다. 그런데
 * <b>인증 만료는 몇 번을 다시 해도 안 되고 사용자가 재연결해야 한다.</b> 그걸 재시도하면
 * 워커가 소스 하나를 붙들고 {@code max_retries} 를 소진한 뒤에야 실패를 확정한다 —
 * 사용자는 그동안 아무 안내도 못 받는다.
 *
 * <h2>분류 체계를 새로 만들지 않았다</h2>
 * {@link IntegrationErrorType} 이 이미 제공자 오류를 우리 쪽 분기로 바꿔 두었다.
 * 여기서는 그 값을 "재시도 가능한가" 한 축으로 접기만 한다.
 *
 * @param errorCode {@code sync_job.error_code} 에 남을 값. 제공자 원본 코드가 아니다
 * @param retryable 같은 요청을 다시 보내면 성공할 여지가 있는가
 */
public record SliceFailure(String errorCode, boolean retryable) {

	public SliceFailure {
		Objects.requireNonNull(errorCode, "errorCode");
	}

	/**
	 * 제공자 오류를 분류한다.
	 *
	 * <ul>
	 *   <li>{@link IntegrationErrorType#CREDENTIAL_INVALID} — <b>재시도 불가.</b>
	 *       사용자가 DS-04 로 재연결해야 한다</li>
	 *   <li>{@link IntegrationErrorType#RATE_LIMITED}·{@link IntegrationErrorType#TRANSPORT}·
	 *       {@link IntegrationErrorType#UNKNOWN} — <b>재시도 가능.</b> 잠시 뒤 같은 요청이
	 *       성공할 수 있다</li>
	 *   <li>나머지 — <b>재시도 불가.</b> 요청이 잘못됐거나 계정 상태 문제라
	 *       같은 요청을 다시 보내도 같은 답이 온다. 대부분 우리 코드 버그다</li>
	 * </ul>
	 *
	 * <p>{@link IntegrationErrorType#DUPLICATE_TRANSACTION_NO} 를 재시도 가능으로 두지 않았다 —
	 * 그건 <b>채번을 다시 해서</b> 재시도할 오류이고, 그 재시도는 어댑터 안에서 끝난다
	 * ({@code IntegrationException.retryableWithNewTransactionNo()}). 여기까지 올라왔다면
	 * 어댑터가 이미 포기한 것이다.
	 */
	public static SliceFailure of(IntegrationErrorType type) {
		Objects.requireNonNull(type, "type");
		return switch (type) {
			case CREDENTIAL_INVALID -> new SliceFailure("EXTERNAL_AUTH_FAILED", false);
			case RATE_LIMITED -> new SliceFailure("RATE_LIMITED", true);
			case TRANSPORT -> new SliceFailure("EXTERNAL_PROVIDER_UNAVAILABLE", true);
			case UNKNOWN -> new SliceFailure("EXTERNAL_PROVIDER_UNAVAILABLE", true);
			default -> new SliceFailure("INTERNAL_ERROR", false);
		};
	}

	/**
	 * 저장된 계좌가 제공자 목록에 더 이상 없다.
	 *
	 * <p>재시도 불가다 — 다시 물어봐도 없다. 계좌가 해지됐거나 제공자 쪽에서 빠진 것이고
	 * 사용자 행동이 필요하다.
	 */
	public static SliceFailure accountNoLongerAvailable() {
		return new SliceFailure("BANK_ACCOUNT_NO_LONGER_AVAILABLE", false);
	}
}
