package com.ssafy.apseogage.financial.datasource.domain;

import java.util.Optional;

/**
 * {@code financial.data_source.source_type} 중 <b>공개 계약이 표현할 수 있는 값</b>.
 *
 * <p>{@code ds.md} DS-01 의 {@code type} enum 과 1:1 이다.
 *
 * <h2>DDL 의 {@code MANUAL} 이 여기 없는 이유</h2>
 * DDL 주석은 {@code BANK_ACCOUNT / POS / CARD_SETTLEMENT / DELIVERY_SETTLEMENT / LOAN /
 * MANUAL} 여섯 개를 허용하는데 {@code ds.md} 는 앞의 다섯 개만 정의한다. 즉
 * <b>{@code MANUAL} 행을 만들면 DS-01 이 그 {@code type} 을 표현할 방법이 없다.</b>
 * 현재 {@code MANUAL} 을 만드는 코드 경로는 없다.
 *
 * <p>그래서 {@link #fromStorage} 가 {@link Optional} 을 돌려준다 — 계약 밖 값이 들어와도
 * DS-01 이 500 을 내지 않게 하기 위해서다. 그런 행을 <b>어떻게 다룰지</b>는 계약 결정
 * 사항이라 도메인이 정하지 않는다 (open-issues 참조).
 *
 * <h2>DS-02·DS-04 는 계좌·대출 전용이다</h2>
 * POS 는 사업장 Snapshot 확인이 필요해 {@code POS-05~08} 을 쓰고, 정산 파일은 업로드
 * 경로({@code IMP})로 들어온다. 지금은 그 경로들이 아직 없어 POS·정산 소스를 만들 수
 * 없지만, <b>BE-007·BE-008 이 붙어 행이 생겼을 때 이 판정이 살아 있어야 한다.</b>
 * 그래서 "지금은 생기지 않는다" 를 이유로 판정을 빼지 않고 테스트로 고정한다.
 */
public enum SourceKind {

	/** 사업용 계좌. 연결에 소유 확인(DS-07·08)이 선행한다. */
	BANK_ACCOUNT("사업용 계좌"),
	HELD_CARD("보유 카드"),

	/** 대출·마이너스통장. 연결에 제공자 인가 코드가 필요하다 (REAL 일 때). */
	LOAN("대출"),

	/** POS. {@code POS-05~08} 로만 만들고 {@code POS-05} 로만 재연결한다. */
	POS("POS"),

	/** 카드 매출 정산. 파일 업로드 경로로 들어온다. */
	CARD_SETTLEMENT("카드 정산"),

	/** 배달 매출 정산. 파일 업로드 경로로 들어온다. */
	DELIVERY_SETTLEMENT("배달 정산");

	private final String label;

	SourceKind(String label) {
		this.label = label;
	}

	/**
	 * 화면에 그대로 쓸 수 있는 한국어 이름.
	 *
	 * <p>{@link SourceDisplayName} 이 유도할 값이 하나도 없을 때의 fallback 이다.
	 * 내부 용어({@code source_type} 원문·provider 코드)를 사용자에게 보이지 않는다.
	 */
	public String label() {
		return label;
	}

	/**
	 * {@code DS-02} 로 연결할 수 있는 유형인가.
	 *
	 * <p>{@code ds.md} DS-02 의 {@code type} enum 이 {@code BANK_ACCOUNT | LOAN} 이다.
	 * 그 외 값이 오면 {@code 400 VALIDATION_ERROR} 다 — 존재하지 않는 유형이 아니라
	 * <b>이 API 가 받지 않는 유형</b>이므로 404 가 아니다.
	 */
	public boolean connectableViaDs02() {
		return this == BANK_ACCOUNT || this == LOAN;
	}

	/**
	 * {@code DS-04} 로 재연결할 수 있는 유형인가.
	 *
	 * <p>POS 는 {@code false} 이고 {@code 409 POS_RECONNECT_REQUIRES_CONFIRMATION} 으로
	 * {@code POS-05} 의 {@code reconnectDataSourceId} 흐름을 안내한다 —
	 * 사업장 Snapshot 을 다시 확인해야 하기 때문이다.
	 *
	 * <p>정산 파일도 {@code false} 다. 재연결할 자격 증명이 없고 새 파일을 올리는 것이
	 * 그 자리의 동작이다.
	 */
	public boolean reconnectableViaDs04() {
		return this == BANK_ACCOUNT || this == LOAN;
	}

	/** POS 전용 재연결 안내가 필요한가. {@link #reconnectableViaDs04()} 가 false 인 이유를 구분한다. */
	public boolean requiresPosConfirmation() {
		return this == POS;
	}

	/** 연결·재연결에 계좌 소유 확인 ID 가 필요한가 (DS-02·DS-04 의 {@code ownershipVerificationId}). */
	public boolean requiresOwnershipVerification() {
		return this == BANK_ACCOUNT;
	}

	/** 연결·재연결에 제공자 인가 코드가 필요한가. {@code REAL} 일 때만 실제로 요구한다. */
	public boolean requiresAuthorizationCode() {
		return this == LOAN;
	}

	/**
	 * DB 문자열을 유형으로 바꾼다. 계약 밖 값({@code MANUAL} 등)이면 비어 있다.
	 *
	 * <p>{@link ConnectionStatus#fromStorage} 와 같은 이유로 {@link Optional} 이다 —
	 * DS-01 은 어떤 경우에도 500 을 내지 않는다.
	 */
	public static Optional<SourceKind> fromStorage(String stored) {
		if (stored == null || stored.isBlank()) {
			return Optional.empty();
		}
		for (SourceKind kind : values()) {
			if (kind.name().equals(stored)) {
				return Optional.of(kind);
			}
		}
		return Optional.empty();
	}
}
