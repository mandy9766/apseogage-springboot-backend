package com.ssafy.apseogage.financial.sync.domain;

import java.time.LocalDate;
import java.util.Objects;

/**
 * 거래 조회 한 번의 결과 기록. {@code sync_job.stage_progress} 에 실린다.
 *
 * <p>{@code TransactionSlice} 는 조회 직후의 <b>메모리 상 값</b>이라 Job 이 끝나면 사라진다.
 * 이 record 는 그중 "나중에 왜 부분 수집이었는지 설명할 수 있는 최소한" 만 남긴 것이다.
 *
 * <h2>계좌를 무엇으로 지목하는가</h2>
 * {@code externalAccountId} — {@code financial_account.external_account_id} 에 저장하는
 * <b>결정적 토큰</b>이다. 계좌번호 원문이 아니다 (field-mapping §1.1 G4).
 * {@code stage_progress} 는 JSONB 이고 로그·덤프·에러 리포트를 타고 나갈 수 있으므로
 * 여기에 원문이 들어가면 "계좌번호 원문을 저장·응답·로그에 남기지 않는다" 가 깨진다.
 *
 * <h2>{@code declaredCount} 와 {@code receivedCount} 를 둘 다 남기는 이유</h2>
 * {@code complete} 한 값만 남기면 "얼마나 잘렸는지" 를 잃는다. 제공자가 10건을 선언하고
 * 8건을 줬다는 사실이 있어야 나중에 제공자에게 물어볼 근거가 된다.
 *
 * <p>제공자가 건수를 선언하지 않으면 {@code TransactionSlice} 가 실제 건수를
 * {@code declaredCount} 로 채워 {@code complete} 로 돌려준다 — 비교할 대상이 없으면
 * 불완전하다고 단정할 근거도 없기 때문이다. 그 경우 두 값이 같다.
 *
 * <h2>실패도 여기 담는다</h2>
 * 실패를 목록에서 빼면 "받은 게 없다" 와 "물어보지도 못했다" 가 같아진다. 앞쪽은 정상이고
 * 뒤쪽은 사용자에게 알려야 하는 상태다. {@link #failure()} 가 {@code null} 이 아니면 후자다.
 *
 * @param externalAccountId 계좌 결정적 토큰. 계좌번호 원문이 아니다
 * @param requestedFrom 이 조회로 달라고 한 구간의 시작(포함)
 * @param requestedTo 이 조회로 달라고 한 구간의 끝(포함)
 * @param declaredCount 제공자가 선언한 건수. 선언이 없었으면 실제 건수와 같다
 * @param receivedCount 실제로 받은 건수
 * @param complete 제공자가 준 것을 모두 받았는가 ({@code TransactionSlice.complete()}).
 *     실패한 슬라이스는 언제나 {@code false} 다
 * @param failure 실패 사유. 성공했으면 {@code null}
 */
public record SliceOutcome(
		String externalAccountId,
		LocalDate requestedFrom,
		LocalDate requestedTo,
		int declaredCount,
		int receivedCount,
		boolean complete,
		SliceFailure failure) {

	public SliceOutcome {
		Objects.requireNonNull(externalAccountId, "externalAccountId");
		Objects.requireNonNull(requestedFrom, "requestedFrom");
		Objects.requireNonNull(requestedTo, "requestedTo");
		if (declaredCount < 0 || receivedCount < 0) {
			throw new IllegalArgumentException(
					"건수는 음수가 될 수 없다: declared=%d, received=%d".formatted(declaredCount, receivedCount));
		}
		if (failure != null && complete) {
			// 실패했는데 완전하다고 하면 호출자가 이 슬라이스를 성공으로 집계한다.
			throw new IllegalArgumentException("실패한 슬라이스는 complete 일 수 없다: " + failure);
		}
		if (complete && declaredCount != receivedCount) {
			// 완전하다면서 건수가 다르면 둘 중 하나가 틀렸다. 그대로 저장하면
			// 나중에 이 기록을 읽는 사람이 어느 쪽을 믿어야 할지 알 수 없다.
			throw new IllegalArgumentException(
					"complete 인데 선언 건수와 실제 건수가 다르다: declared=%d, received=%d"
							.formatted(declaredCount, receivedCount));
		}
	}

	/** 제공자에게 물어보고 받아온 슬라이스. */
	public static SliceOutcome collected(String externalAccountId, LocalDate requestedFrom,
			LocalDate requestedTo, int declaredCount, int receivedCount, boolean complete) {
		return new SliceOutcome(externalAccountId, requestedFrom, requestedTo,
				declaredCount, receivedCount, complete, null);
	}

	/**
	 * 물어보지 못했거나 제공자가 거절한 슬라이스.
	 *
	 * <p>건수는 0 이다 — 실패한 조회에서 "몇 건이었을지" 는 알 수 없고, 추측한 값을 넣으면
	 * {@code processed_count} 집계가 거짓이 된다.
	 */
	public static SliceOutcome failed(String externalAccountId, LocalDate requestedFrom,
			LocalDate requestedTo, SliceFailure failure) {
		return new SliceOutcome(externalAccountId, requestedFrom, requestedTo, 0, 0, false,
				Objects.requireNonNull(failure, "failure"));
	}

	public boolean succeeded() {
		return failure == null;
	}
}
