package com.ssafy.apseogage.financial.datasource.domain;

import com.ssafy.apseogage.financial.common.error.ErrorCode;
import java.util.Objects;

/**
 * DS-04 재연결 가능 판정. <b>순서가 계약이다.</b>
 *
 * <h2>왜 순서를 코드로 고정하는가</h2>
 * 같은 요청이 여러 조건에 동시에 걸릴 수 있다 — 예를 들어 {@code CONNECTED} 인 POS 소스에
 * 만료된 검증 ID 를 보내면 2·3·7단계에 모두 해당한다. 어떤 코드를 돌려주느냐에 따라
 * 화면이 완전히 다른 안내를 하므로, 순서가 흔들리면 <b>같은 상황에서 배포마다 다른
 * 응답</b>이 나간다. {@code if} 를 흩어 놓으면 나중에 조건 하나를 추가하는 사람이
 * 순서를 바꿨는지 알 수 없어서, 규칙을 배열 하나로 모아 두고 테스트로 고정한다.
 *
 * <h2>13단계</h2>
 * 이 클래스는 1~12단계를 판정한다. <b>13단계(제공자 인증 실패 401 · 장애 502)는 여기
 * 없다</b> — 판정을 통과한 뒤 실제 외부 호출에서 일어나는 일이라 application 계층이
 * {@code IntegrationException} 을 번역한다. 순수 함수 안에 넣을 수 없다.
 *
 * <p><b>어느 단계에서 멈추든 기존 상태를 바꾸지 않는다.</b> 이 함수는 아무것도 쓰지 않는다.
 */
public final class ReconnectDecision {

	private ReconnectDecision() {
	}

	/**
	 * 판정 결과.
	 *
	 * <p>{@code sealed} 로 두어 호출부가 두 경우를 모두 처리하게 만든다 —
	 * {@code null} 을 "통과" 로 쓰면 그 검사를 빠뜨린 코드가 컴파일된다.
	 */
	public sealed interface Outcome {

		/** 재연결을 진행해도 된다. 남은 것은 제공자 호출(13단계)뿐이다. */
		record Proceed() implements Outcome {
		}

		/**
		 * 거절. {@code errorCode} 가 그대로 응답이 된다.
		 *
		 * @param step 몇 번째 규칙에 걸렸는지. 로그·테스트용이며 응답에는 나가지 않는다
		 * @param why 사람이 읽을 사유. 응답에 내지 않는다 — 내부 판정 근거가 새어 나간다
		 */
		record Reject(ErrorCode errorCode, int step, String why) implements Outcome {
		}
	}

	private static final Outcome.Proceed PROCEED = new Outcome.Proceed();

	/**
	 * 1~12단계를 순서대로 적용한다. 먼저 걸린 것이 이기고 뒤는 평가하지 않는다.
	 */
	public static Outcome evaluate(ReconnectContext ctx) {
		Objects.requireNonNull(ctx, "ctx");

		// ── 1. 소스가 없거나 타 사업장 ────────────────────────────────
		// 가장 먼저 본다. 자원의 존재 자체가 확인되지 않았는데 그 자원의 상태·유형을
		// 근거로 답하면, 응답 내용이 "그 자원은 있다" 를 알려주는 신호가 된다.
		if (!ctx.sourceVisible()) {
			return reject(ErrorCode.DATA_SOURCE_NOT_FOUND, 1, "소스가 없거나 타 사업장 자원");
		}

		// ── 2. POS ─────────────────────────────────────────────────
		// 상태 검사(3)보다 앞이다. FAILED 인 POS 소스에 3단계를 먼저 적용하면 "재연결
		// 가능" 으로 통과해 버리고, 사업장 Snapshot 재확인 없이 POS 가 되살아난다.
		// POS 는 상태와 무관하게 이 API 를 쓰지 않는다는 것이 계약이다.
		if (ctx.kind().requiresPosConfirmation()) {
			return reject(ErrorCode.POS_RECONNECT_REQUIRES_CONFIRMATION, 2,
					"POS 는 POS-05 의 reconnectDataSourceId 흐름을 쓴다");
		}

		// ── 3. 재연결 불가 상태 ─────────────────────────────────────
		// 본문 검증(4)보다 앞이다. 상태가 재연결 불가면 본문을 고쳐도 결과가 같다.
		// 400 을 먼저 주면 사용자는 본문을 고쳐 다시 보내고, 그제서야 409 를 받는다 —
		// 고칠 수 없는 이유를 두 번에 나눠 알려주는 셈이다. 소스 가시성은 1단계에서
		// 이미 확인했으므로 상태를 먼저 알려도 새어 나가는 정보가 없다.
		if (!ctx.status().reconnectable()) {
			return reject(ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE, 3,
					"상태가 %s 다. FAILED·DISCONNECTED 만 재연결한다".formatted(ctx.status()));
		}

		// 정산 파일 등 DS-04 가 다루지 않는 유형. POS 는 2단계에서 이미 걸러졌다.
		if (!ctx.kind().reconnectableViaDs04()) {
			return reject(ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE, 3,
					"%s 는 DS-04 로 재연결하지 않는다".formatted(ctx.kind()));
		}

		// ── 4. 필수 본문 누락 ───────────────────────────────────────
		// 400 이지 409 가 아니다. 서버가 판단할 재료 자체가 오지 않은 것이므로
		// "재연결할 수 없다" 가 아니라 "요청이 불완전하다" 이고, 사용자가 고칠 수 있다.
		if (ctx.kind().requiresOwnershipVerification() && !ctx.ownershipVerificationIdPresent()) {
			return reject(ErrorCode.VALIDATION_ERROR, 4, "계좌 재연결에 ownershipVerificationId 가 없다");
		}
		if (ctx.kind().requiresAuthorizationCode()
				&& ctx.sourceAdapter() == AdapterExposure.REAL
				&& !ctx.authorizationCodePresent()) {
			return reject(ErrorCode.VALIDATION_ERROR, 4, "대출 REAL 재연결에 authorizationCode 가 없다");
		}

		if (ctx.kind().requiresOwnershipVerification()) {
			Outcome verificationOutcome = evaluateVerification(ctx);
			if (verificationOutcome != null) {
				return verificationOutcome;
			}
		}

		// ── 9. adapterMode 전환 시도 ────────────────────────────────
		// 값 검사(10~12)보다 앞이다. MOCK↔REAL 전환은 자격 증명이 맞는지와 무관하게
		// 거절이고, ds.md 가 "연결 해제 후 새 DataSource" 로 못박는다. 한 소스 안에
		// 시연 데이터와 실데이터가 섞이면 어느 구간이 어느 쪽인지 되짚을 수 없다.
		if (!ctx.sourceAdapter().matchesRequested(ctx.requestedAdapter())) {
			return reject(ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE, 9,
					"adapterMode 를 %s 에서 %s 로 바꿀 수 없다"
							.formatted(ctx.sourceAdapter(), ctx.requestedAdapter()));
		}

		// ── 10. provider 불일치 ─────────────────────────────────────
		// 계좌 fingerprint 비교(11)보다 앞이다. provider 가 다르면 fingerprint 를 비교할
		// 근거 자체가 없다 — 같은 해시라도 다른 기관의 다른 계좌일 수 있다.
		if (ctx.kind().requiresOwnershipVerification()
				&& ctx.verification().provider() != ctx.sourceProvider()) {
			return reject(ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE, 10,
					"검증행 provider 가 기존 소스와 다르다");
		}

		// ── 11. 계좌가 다르다 ───────────────────────────────────────
		// 계좌번호 원문이 아니라 account_identity_hash 로 비교한다 (NFR-008).
		// 여기서 막지 않으면 A 계좌 소스가 B 계좌를 가리키게 되고, 과거 A 의 거래와
		// 앞으로 들어올 B 의 거래가 한 소스에 섞인다.
		if (ctx.kind().requiresOwnershipVerification()
				&& !sameIdentity(ctx.sourceAccountIdentityHash(), ctx.verification().accountIdentityHash())) {
			return reject(ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE, 11,
					"검증행이 기존 소스와 다른 계좌를 가리킨다");
		}

		// ── 12. 대출이 다르다 ───────────────────────────────────────
		// 대출은 fingerprint 대신 provider 의 불변 외부 식별자로 동일 자원인지 본다.
		if (ctx.kind().requiresAuthorizationCode()
				&& ctx.sourceAdapter() == AdapterExposure.REAL
				&& !sameIdentity(ctx.sourceExternalLoanId(), ctx.exchangedExternalLoanId())) {
			return reject(ErrorCode.DATA_SOURCE_NOT_RECONNECTABLE, 12,
					"인가 결과가 기존 소스와 다른 외부 대출을 가리킨다");
		}

		return PROCEED;
	}

	/**
	 * 5~8단계 — 소유 확인 ID 자체의 상태. 통과하면 {@code null}.
	 *
	 * <p>순서는 <b>넓은 거절에서 좁은 거절로</b> 간다. 없음(404) → 미완료(422) →
	 * 만료(410) → 소비됨(409). 반대로 가면, 예를 들어 소비 여부를 먼저 보면
	 * {@code PENDING} 인 검증에 "이미 사용했다" 는 틀린 안내가 나간다.
	 */
	private static Outcome evaluateVerification(ReconnectContext ctx) {

		// ── 5. 검증행이 없거나 타 사업장·타 사용자 ───────────────────
		// 403 이 아니라 404 다. 403 은 "그 ID 는 존재한다" 를 알려주므로, 남의 검증 ID 를
		// 하나씩 찔러 보면 어떤 ID 가 실재하는지 알아낼 수 있다 (규약 §2).
		// 코드도 DATA_SOURCE_NOT_FOUND 를 그대로 쓴다 — 별도 코드를 만들면 "소스는
		// 있는데 검증이 없다" 가 구분돼 다시 존재가 새어 나간다.
		if (ctx.verificationMissing()) {
			return reject(ErrorCode.DATA_SOURCE_NOT_FOUND, 5, "검증행이 없거나 타 사업장·타 사용자 자원");
		}

		ReconnectContext.Verification verification = ctx.verification();

		// ── 6. 소유 확인 미완료 ─────────────────────────────────────
		// 만료 검사(7)보다 앞이다. PENDING 인 채로 만료된 검증에 410 을 주면 사용자는
		// "다시 인증하면 되겠다" 로 읽는데, 애초에 인증을 끝내지 않은 것이 원인이다.
		if (verification.state() != VerificationState.VERIFIED) {
			return reject(ErrorCode.BANK_ACCOUNT_NOT_VERIFIED, 6,
					"검증 상태가 %s 다".formatted(verification.state()));
		}

		// ── 7. 만료 ─────────────────────────────────────────────────
		// 소비 검사(8)보다 앞이다. DDL 의 account_verification_consumption_ck 가
		// used_at < expires_at 을 강제하므로 "만료됐는데 소비됨" 조합은 존재할 수 없다.
		// 순서를 뒤집을 이유가 없고, 만료가 사용자에게 더 흔한 원인이다.
		if (verification.expired()) {
			return reject(ErrorCode.BANK_ACCOUNT_VERIFICATION_EXPIRED, 7, "검증이 만료됐다");
		}

		// ── 8. 이미 사용됨 ──────────────────────────────────────────
		if (verification.used()) {
			return reject(ErrorCode.BANK_ACCOUNT_VERIFICATION_ALREADY_USED, 8, "검증이 이미 소비됐다");
		}

		return null;
	}

	/** 둘 다 값이 있고 같을 때만 같다. 한쪽이라도 비면 "같다" 고 하지 않는다. */
	private static boolean sameIdentity(String left, String right) {
		return left != null && !left.isBlank() && left.equals(right);
	}

	private static Outcome reject(ErrorCode code, int step, String why) {
		return new Outcome.Reject(code, step, why);
	}
}
