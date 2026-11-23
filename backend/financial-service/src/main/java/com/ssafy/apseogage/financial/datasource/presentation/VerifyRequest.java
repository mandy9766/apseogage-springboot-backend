package com.ssafy.apseogage.financial.datasource.presentation;

import jakarta.validation.constraints.NotBlank;

/**
 * DS-08 요청 본문 — 인증값 하나뿐이다.
 *
 * <p><b>{@code provider} 를 받지 않는다.</b> 검증행에 이미 저장돼 있고, 요청에서 받으면
 * 클라이언트가 다른 provider 를 보내 엉뚱한 Adapter 로 계좌를 조회하게 만들 수 있다.
 * 계약({@code ds.md} DS-08)도 본문에 {@code verificationCode} 하나만 정의한다.
 *
 * <p>자릿수를 여기서 검증하지 않는다. 제공자마다 다르고(SSAFY 는 4자리) 우리가 기대값을
 * 모르기 때문이다. 형식으로 걸러 내면 "몇 자리인지" 가 응답으로 새어 나가기도 한다 —
 * 불일치는 {@code 422} 하나로 답한다.
 *
 * @param verificationCode 사용자가 거래내역에서 읽어 입력한 값. <b>로그에 남기지 않는다</b>
 */
public record VerifyRequest(@NotBlank String verificationCode) {

	/**
	 * 인증값을 가린다.
	 *
	 * <p>record 의 기본 {@code toString()} 은 필드를 전부 펼친다. 요청 본문이 디버그 로그나
	 * 예외 메시지에 실리는 경로가 실제로 있어서({@code MethodArgumentNotValidException} 등)
	 * 여기서 막는다 (NFR-008, {@code SecretText} 와 같은 이유).
	 */
	@Override
	public String toString() {
		return "VerifyRequest[verificationCode=****]";
	}
}
