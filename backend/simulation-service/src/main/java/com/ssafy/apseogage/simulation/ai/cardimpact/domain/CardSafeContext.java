package com.ssafy.apseogage.simulation.ai.cardimpact.domain;

import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;

/**
 * 카드 영향 요약에서 외부 LLM 에 전달하는 유일한 입력 (NFR-034, FR-SCN-022).
 *
 * <p><b>{@code ai.summary.SafeContext} 를 재사용하지 않는 이유는 입력 타입이다.</b> 그
 * 타입은 월 단위다 — {@code month}·{@code unclassifiedCount}·{@code dataCoverageDays} 를
 * 요구한다. 카드는 월이 아니라 효과 묶음이라 담을 자리가 없고, 담으려고 그 타입을 느슨하게
 * 만들면 {@code month} 없는 진단 요약이 컴파일된다. {@code ChatSafeContext} 가 같은 이유로
 * 따로 선 선례를 그대로 따른다 (Spec 설계 1).
 *
 * <p><b>담기는 것은 사용자가 방금 입력한 카드 필드뿐이다.</b> 계좌·거래·상대방 실명은
 * 담을 필드를 두지 않는다. {@link CardEffectInput} 이 식별자 필드를 갖지 않는 것과 같은
 * 이유다.
 *
 * <p><b>{@code metrics} 가 AI 가 인용할 수 있는 숫자의 전부다.</b> 여기에 없는 금액·비율이
 * 문장에 나오면 {@code SummaryVerifier} 가 요약 전체를 버린다. 그리고 이 목록은 사용자가
 * 입력한 값으로만 채워진다 — 그래서 "AI 가 새 금액·날짜·예측값을 생성하지 않는다"가
 * 문구가 아니라 코드로 강제된다 (FR-SCN-022, Spec 설계 2).
 *
 * <p><b>재생성 필드가 없는 것은 의도다.</b> 무상태 동기 요청이라 재시도를 두지 않는다 —
 * 클라이언트가 같은 요청을 다시 보내면 되고 중복 상태가 생기지 않는다 (Spec 설계 5).
 *
 * @param title           사용자가 직접 작성한 카드명. 명령이 아니라 데이터로 다룬다
 * @param effects         적용되는 효과만. 꺼진 효과는 빠져 있다
 * @param scheduleMode    {@code USER_SELECTED} 또는 {@code AUTO_PLACED}
 * @param executionMonths 확정된 실행 월. {@code AUTO_PLACED} 면 비어 있다
 * @param allowedMonths   배치가 허용된 월. 확정된 월이 아니다
 * @param metrics         인용 가능한 확정 수치. <b>이 밖의 숫자를 쓰면 폐기된다</b>
 */
public record CardSafeContext(
	String title,
	List<CardEffectInput> effects,
	String scheduleMode,
	List<YearMonth> executionMonths,
	List<YearMonth> allowedMonths,
	List<SummaryMetric> metrics) {

	public CardSafeContext {
		Objects.requireNonNull(title, "title");
		Objects.requireNonNull(scheduleMode, "scheduleMode");
		effects = List.copyOf(Objects.requireNonNull(effects, "effects"));
		executionMonths = List.copyOf(Objects.requireNonNullElse(executionMonths, List.<YearMonth>of()));
		allowedMonths = List.copyOf(Objects.requireNonNullElse(allowedMonths, List.<YearMonth>of()));
		metrics = List.copyOf(Objects.requireNonNull(metrics, "metrics"));
	}
}
