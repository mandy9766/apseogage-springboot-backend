package com.ssafy.apseogage.financial.datasource.domain;

import com.ssafy.apseogage.financial.common.error.ErrorCode;
import java.util.Objects;

/**
 * DS-07 시작 · DS-08 검증의 진행 가능 판정. <b>순서가 계약이다.</b>
 *
 * <h2>왜 순서를 코드로 고정하는가</h2>
 * 하나의 요청이 여러 조건에 동시에 걸린다 — 만료됐고 시도도 다 쓴 검증은 410 과 429 에
 * 모두 해당한다. 어느 쪽을 주느냐에 따라 화면이 "다시 시작하세요" 와 "잠시 후" 로 갈리므로,
 * 순서가 흔들리면 <b>같은 상황에서 배포마다 다른 응답</b>이 나간다. {@code if} 를 흩어
 * 놓으면 조건을 추가하는 사람이 순서를 바꿨는지 알 수 없어서, 한 곳에 모으고 테스트로
 * 고정한다. {@code ReconnectDecision} 과 같은 형태다.
 *
 * <h2>여기 없는 것</h2>
 * 제공자 호출 결과(인증값 불일치 422 · 만료 410 · 장애 502)는 <b>판정을 통과한 뒤</b>
 * 일어나는 일이라 application 계층이 {@code IntegrationException} 을 번역한다.
 * 순수 함수 안에 넣을 수 없다.
 *
 * <p><b>이 클래스는 아무것도 쓰지 않는다.</b> 어느 단계에서 멈추든 상태를 바꾸지 않는다.
 * 만료된 {@code PENDING} 행을 {@code EXPIRED} 로 전이시키는 것은 호출부의 일이다 —
 * 판정과 쓰기를 한 함수에 두면 "판정만 해 보는" 경로가 상태를 바꾼다.
 */
public final class VerificationDecision {

	private VerificationDecision() {
	}

	/**
	 * 판정 결과.
	 *
	 * <p>{@code sealed} 로 두어 호출부가 세 경우를 모두 처리하게 만든다 —
	 * {@code null} 을 "통과" 로 쓰면 그 검사를 빠뜨린 코드가 그대로 컴파일된다.
	 */
	public sealed interface Outcome {

		/** 진행해도 된다. 남은 것은 제공자 호출뿐이다. */
		record Proceed() implements Outcome {
		}

		/**
		 * 이미 끝난 검증의 재요청. <b>시도 횟수를 차감하지 않고</b> 같은 결과를 200 으로 준다
		 * ({@code ds.md} DS-08 §2).
		 *
		 * <p>제공자를 부르지 않는다 — 부르면 1원 인증 기록이 또 소모되고, 이미 확정된
		 * 결과가 제공자 쪽 사정으로 뒤집힐 수 있다.
		 */
		record Replay() implements Outcome {
		}

		/**
		 * 거절. {@code errorCode} 가 그대로 응답이 된다.
		 *
		 * @param step 몇 번째 규칙에 걸렸는지. 로그·테스트용이며 응답에 나가지 않는다
		 * @param why 사람이 읽을 사유. 응답에 내지 않는다 — 내부 판정 근거가 새어 나간다
		 */
		record Reject(ErrorCode errorCode, int step, String why) implements Outcome {
		}
	}

	private static final Outcome.Proceed PROCEED = new Outcome.Proceed();
	private static final Outcome.Replay REPLAY = new Outcome.Replay();

	/**
	 * DS-07 시작 판정.
	 *
	 * <p>검사할 것이 사업장 상한 하나뿐이라 인자가 둘이다. 그래도 함수로 두는 이유는
	 * <b>호출 위치를 강제하기 위해서다</b> — 이 판정은 {@code startOwnershipVerification}
	 * <b>앞</b>에 와야 한다. 제공자를 부르고 나서 막으면 1원 입금이 이미 나가 있고,
	 * {@code openAccountAuth} 는 되돌릴 수단이 없다 ({@code capability-matrix} §2.9).
	 *
	 * <p>DS-08 의 429 와 <b>다른 코드</b>를 쓴다. {@code ds.md} 가 DS-07 의 429 를
	 * {@code RATE_LIMITED} 로, DS-08 의 429 를
	 * {@code BANK_ACCOUNT_VERIFICATION_ATTEMPTS_EXCEEDED} 로 따로 정의한다 —
	 * 전자는 "잠시 후 다시", 후자는 "다시 시작해야 풀린다" 라 화면 안내가 갈린다.
	 */
	public static Outcome evaluateStart(AttemptQuota quota, VerificationPolicy policy) {
		Objects.requireNonNull(quota, "quota");
		Objects.requireNonNull(policy, "policy");

		if (!quota.startAllowed(policy)) {
			return reject(ErrorCode.RATE_LIMITED, 1,
					"사업장 시작 상한 %d회를 넘었다 (창 %s)"
							.formatted(policy.maxStartsPerBusiness(), policy.businessWindow()));
		}
		return PROCEED;
	}

	/**
	 * DS-08 검증 판정. 1~7 단계를 순서대로 적용한다. 먼저 걸린 것이 이기고 뒤는 보지 않는다.
	 */
	public static Outcome evaluateVerify(VerificationContext ctx) {
		Objects.requireNonNull(ctx, "ctx");

		// ── 1. 검증행이 없거나 타 사업장·타 사용자 ──────────────────────
		// 가장 먼저 본다. 자원의 존재가 확인되지 않았는데 그 자원의 상태를 근거로 답하면
		// 응답 자체가 "그 ID 는 실재한다" 를 알려주는 신호가 된다 (규약 §2).
		// 403 도 쓰지 않는다 — 같은 이유다.
		if (!ctx.verificationVisible()) {
			return reject(ErrorCode.RESOURCE_NOT_FOUND, 1, "검증행이 없거나 타 사업장·타 사용자 자원");
		}

		// ── 2. 이미 성공한 검증 ────────────────────────────────────────
		// 상한 검사(6·7)보다 앞이다. 재요청은 시도를 소모하지 않으므로(계약 §2) 상한에
		// 걸릴 이유가 없다. 뒤에 두면 상한을 다 쓴 사용자가 자기 성공 결과조차 못 본다.
		if (ctx.state() == VerificationState.VERIFIED) {
			// 성공했어도 연결 사용 기한은 지날 수 있다. 410 은 "확인 또는 연결 사용 기한
			// 만료" 둘 다를 뜻한다 (ds.md DS-08 §3).
			if (ctx.expired()) {
				return reject(ErrorCode.BANK_ACCOUNT_VERIFICATION_EXPIRED, 2, "연결 사용 기한이 지났다");
			}
			return REPLAY;
		}

		// ── 3. 시도 초과로 확정된 검증 ─────────────────────────────────
		// FAILED 는 값 불일치 한 번이 아니라 상한을 다 쓴 결과다 — 불일치는 PENDING 을
		// 유지하고 카운터만 올린다. 그래서 422 가 아니라 429 다. 이 상태는 시간이 지나도
		// 풀리지 않고 새 소유 확인(DS-07)으로만 벗어난다.
		if (ctx.state() == VerificationState.FAILED) {
			return reject(ErrorCode.BANK_ACCOUNT_VERIFICATION_ATTEMPTS_EXCEEDED, 3,
					"시도 초과로 확정된 검증이다. 재발급이 유일한 출구다");
		}

		// ── 4. 이미 만료로 확정된 검증 ─────────────────────────────────
		if (ctx.state() == VerificationState.EXPIRED) {
			return reject(ErrorCode.BANK_ACCOUNT_VERIFICATION_EXPIRED, 4, "만료로 확정된 검증이다");
		}

		// ── 5. PENDING 인데 시한이 지났다 ──────────────────────────────
		// 상한 검사보다 앞이다. 만료된 검증은 시도가 남아 있어도 쓸 수 없고, 사용자가
		// 해야 할 일은 "재입력" 이 아니라 "다시 시작" 이다. 429 를 주면 기다리게 된다.
		// 행을 EXPIRED 로 전이시키는 것은 호출부의 일이다 (이 함수는 쓰지 않는다).
		if (ctx.expired()) {
			return reject(ErrorCode.BANK_ACCOUNT_VERIFICATION_EXPIRED, 5, "코드 입력 시한이 지났다");
		}

		// ── 6. 이 검증행의 시도 상한 ───────────────────────────────────
		// 사업장 상한(7)보다 앞이다. 더 좁은 근거가 먼저 답해야 사용자가 "이 계좌를 다
		// 썼다" 와 "사업장 전체가 잠겼다" 를 구분할 수 있다. 둘 다 같은 코드로 나가지만
		// 로그의 step 이 갈려 운영에서 원인을 가려낼 수 있다.
		if (ctx.attemptsExhausted()) {
			return reject(ErrorCode.BANK_ACCOUNT_VERIFICATION_ATTEMPTS_EXCEEDED, 6,
					"이 검증의 시도 %d/%d 를 다 썼다".formatted(ctx.attemptCount(), ctx.maxAttempts()));
		}

		// ── 7. 사업장 단위 상한 ────────────────────────────────────────
		// 계좌를 바꿔가며 시도하는 경로는 6단계에 걸리지 않는다. 매번 새 행이라
		// attempt_count 가 0부터 다시 세기 때문이다. 여기가 그것을 막는 자리다.
		if (!ctx.quota().attemptAllowed(ctx.policy())) {
			return reject(ErrorCode.BANK_ACCOUNT_VERIFICATION_ATTEMPTS_EXCEEDED, 7,
					"사업장 실패 상한 %d회를 넘었다 (창 %s)".formatted(
							ctx.policy().maxFailedAttemptsPerBusiness(), ctx.policy().businessWindow()));
		}

		return PROCEED;
	}

	private static Outcome reject(ErrorCode code, int step, String why) {
		return new Outcome.Reject(code, step, why);
	}
}
