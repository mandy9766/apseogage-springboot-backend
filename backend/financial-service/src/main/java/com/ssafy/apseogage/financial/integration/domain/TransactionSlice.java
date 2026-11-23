package com.ssafy.apseogage.financial.integration.domain;

import java.util.List;

/**
 * 한 번의 거래 조회 결과. 목록과 "실제로 무엇을 받았는지" 를 함께 반환한다.
 *
 * <p>{@code List<NormalizedTransaction>} 만 돌려주면 호출자가 실제 수집 구간을 다시
 * 계산해야 하고, 계산하지 않으면 FR-DATA-002 표기가 조용히 빠진다.
 *
 * <h2>왜 record 가 아닌가 — 불완전한 결과를 모르고 쓰지 못하게 한다</h2>
 * 거래내역 API 에는 페이징 파라미터가 없다 (capability-matrix §2.4). 제공자가 선언한
 * {@code totalCount} 보다 적게 오면 <b>잘렸다는 뜻일 수 있고</b>, 12개월 조회 상한은
 * 아직 확인하지 못했다.
 *
 * <p>예전에는 그 불일치를 로그로만 남기고 정상 결과를 돌려줬다. 그 코드가 리뷰를
 * 통과했다는 사실이, 이런 계약을 <b>규율에 맡기면 샌다</b>는 증거다. 그래서 정보를
 * 담기만 하지 않고 타입으로 막는다.
 *
 * <ul>
 *   <li>{@link #transactions()} — 완전한 슬라이스에서만 목록을 준다. 아니면 던진다</li>
 *   <li>{@link #transactionsAllowingPartial()} — 부분을 받겠다고 <b>명시한</b> 호출자만</li>
 * </ul>
 *
 * <h2>후속 계층 계약 (BE-005)</h2>
 * {@code complete() == false} 인 슬라이스를 저장할 때는 {@code sync_job} 을 PARTIAL 로
 * 남기고 <b>수집 완료 지점을 전진시키지 않는다.</b> 전진시키면 빠진 거래를 다시
 * 가져올 기회가 사라진다. 이 규칙을 잊고 {@code transactions()} 를 부르면 여기서 터진다.
 *
 * <p>부분 데이터를 버리지 않는 이유는 FR-DATA-002 다 — "실제 수집 기간·거래 건수·부족
 * 기간과 분석 신뢰 수준" 을 표시하려면 부분이라도 있어야 한다. 그 화면 경로가
 * {@link #transactionsAllowingPartial()} 이다.
 */
public final class TransactionSlice {

	private final List<NormalizedTransaction> transactions;
	private final CollectionWindow window;
	private final int declaredCount;
	private final boolean complete;

	private TransactionSlice(List<NormalizedTransaction> transactions, CollectionWindow window,
			int declaredCount, boolean complete) {
		this.transactions = List.copyOf(transactions);
		this.window = window;
		this.declaredCount = declaredCount;
		this.complete = complete;
	}

	/**
	 * 제공자가 준 것을 모두 받았다.
	 *
	 * <p>제공자가 건수를 선언하지 않는 경우(SSAFY 명세상 {@code totalCount} 는 필수가 아니다)도
	 * 여기로 온다 — 비교할 대상이 없으면 불완전하다고 단정할 근거도 없다.
	 */
	public static TransactionSlice complete(List<NormalizedTransaction> transactions, CollectionWindow window) {
		return new TransactionSlice(transactions, window, transactions.size(), true);
	}

	/**
	 * 제공자가 선언한 건수와 실제 받은 건수가 다르다.
	 *
	 * @param declaredCount 제공자가 선언한 건수. 실제 목록 길이와 다르다
	 */
	public static TransactionSlice partial(List<NormalizedTransaction> transactions, CollectionWindow window,
			int declaredCount) {
		return new TransactionSlice(transactions, window, declaredCount, false);
	}

	/** Known available history is narrower than the request; never invent a missing-row count. */
	public static TransactionSlice limitedHistory(List<NormalizedTransaction> transactions, CollectionWindow window) {
		return new TransactionSlice(transactions, window, transactions.size(), false);
	}

	/**
	 * 수집한 거래 목록.
	 *
	 * @throws IllegalStateException 불완전한 슬라이스일 때. 부분 데이터를 의도적으로
	 *     받으려면 {@link #transactionsAllowingPartial()} 을 쓴다
	 */
	public List<NormalizedTransaction> transactions() {
		requireComplete("거래 목록");
		return transactions;
	}

	/**
	 * 불완전할 수 있는 목록을 그대로 받는다.
	 *
	 * <p>이 메서드를 부르는 쪽은 {@link #complete()} 를 확인하고 부족 기간을 표시할
	 * 책임을 진다 (FR-DATA-002). 저장 경로에서 쓸 때는 수집 완료 지점을 전진시키지 않는다.
	 */
	public List<NormalizedTransaction> transactionsAllowingPartial() {
		return transactions;
	}

	/** 제공자가 준 것을 모두 받았는가. */
	public boolean complete() {
		return complete;
	}

	/** 제공자가 선언한 건수. 선언이 없었으면 실제 건수와 같다. */
	public int declaredCount() {
		return declaredCount;
	}

	/** 실제로 받은 건수. 완전 여부와 무관하게 언제나 알 수 있다. */
	public int receivedCount() {
		return transactions.size();
	}

	public CollectionWindow window() {
		return window;
	}

	/**
	 * 2회 실행 불변 검증(FR-DATA-011)에 쓰는 합계.
	 *
	 * @throws IllegalStateException 불완전한 슬라이스일 때. 부분 합계는 틀린 값이라
	 *     비교 근거로 쓸 수 없다
	 */
	public long totalAmount() {
		requireComplete("합계");
		return transactions.stream().mapToLong(NormalizedTransaction::amount).sum();
	}

	private void requireComplete(String what) {
		if (!complete) {
			throw new IllegalStateException(
					("%s 을(를) 꺼낼 수 없다 — 불완전한 수집 결과다. 제공자 선언 %d건, 실제 %d건. "
							+ "부분 데이터를 의도적으로 쓰려면 transactionsAllowingPartial() 을 부르고, "
							+ "저장한다면 sync_job 을 PARTIAL 로 남기고 수집 완료 지점을 전진시키지 않는다")
							.formatted(what, declaredCount, transactions.size()));
		}
	}
}
