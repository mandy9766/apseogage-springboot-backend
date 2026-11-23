package com.ssafy.apseogage.simulation.card.presentation;

import com.ssafy.apseogage.simulation.card.application.CardStorageService.TimelineMove;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * CARD-07 요청 본문 (docs/api-spec/endpoints/card.md [CARD-07]).
 *
 * <p>계약의 {@code YYYY-MM} 문자열을 {@link YearMonth} 로 바꾸는 것까지가 이 계층의 일이다 —
 * 형식이 틀리면 저장 계층에 닿기 전에 {@code 400} 이다. 실행 월 2개 이상 같은 <b>의미</b> 검증은
 * {@code CardStorageService} 가 한다(422).
 *
 * @param source CARD-06 후보의 기준 버전. {@code twinVersion} 만 대조한다 —
 *     {@code engineVersion}·{@code policyVersion} 은 비교 대상(CARD-06 후보)이 BE-033 이라 아직 없다.
 */
public record TimelineApprovalRequest(
		@Schema(description = """
				화면이 딛고 있는 시나리오 버전. 저장 시점의 실제 버전과 다르면 409 이고 아무것도 저장하지 않는다 —
				다른 탭이나 다른 사람이 먼저 바꾼 것을 덮어쓰지 않기 위해서다""",
				example = "3")
		@NotNull Long expectedScenarioVersion,

		@Schema(description = "이 승인이 근거로 삼은 CARD-06 후보의 기준 버전. 생략할 수 있다")
		@Valid Source source,

		@Schema(description = "함께 저장할 운영 유형. 생략하면 기존 정책을 그대로 둔다")
		@Valid OperatingPolicyPayload operatingPolicy,

		@Schema(description = "옮길 카드 목록. 한 트랜잭션으로 전부 저장하거나 전부 저장하지 않는다")
		@NotNull @Valid List<MovePayload> moves) {

	/** CARD-06 후보의 기준 버전. 대조는 {@code twinVersion} 만 한다. */
	public record Source(
			@Schema(description = "참고용. 대조에 쓰지 않는다", example = "3")
			Long scenarioVersion,

			@Schema(description = """
					이 승인이 근거로 삼은 Twin 버전. 주면 현재 확정 Twin 과 대조해 어긋나면 409 다 —
					사용자가 본 화면과 다른 현실 위에 일정을 확정하지 않기 위해서다""",
					example = "18")
			Long twinVersion,

			@Schema(description = "아직 대조하지 않는다. 비교 대상인 CARD-06 후보가 이 값을 갖지 않는다")
			String engineVersion,

			@Schema(description = "아직 대조하지 않는다")
			String policyVersion) {}

	public record MovePayload(
			@Schema(description = "옮길 카드의 공개 식별자", example = "card_01JG2M7XKPZ9WY2RTBCDEF")
			@NotBlank String cardId,

			@Schema(description = """
					이 카드의 일정을 누가 정하는지.
					USER_SELECTED — 사용자가 실행 월을 직접 찍는다 (executionMonths 를 쓴다)
					AUTO_PLACED — 허용 월 범위만 주고 배치는 탐색에 맡긴다 (allowedMonths 를 쓴다)""",
					allowableValues = {"USER_SELECTED", "AUTO_PLACED"}, example = "USER_SELECTED")
			@NotBlank String scheduleMode,

			@Schema(description = "확정할 실행 월. YYYY-MM 문자열이며 형식이 틀리면 400 이다",
					example = "[\"2026-11\"]")
			List<String> executionMonths,

			@Schema(description = "위임 카드가 배치될 수 있는 월의 범위. YYYY-MM 문자열",
					example = "[\"2026-10\", \"2026-11\", \"2026-12\"]")
			List<String> allowedMonths,

			@Schema(description = "한 번 실행하면 몇 달 이어지는지. 12개월 계산 기간 밖 부분은 계산하지 않는다", example = "1")
			@NotNull Integer runDurationMonths) {

		TimelineMove toDomain() {
			return new TimelineMove(cardId, scheduleMode,
					months(executionMonths), months(allowedMonths), runDurationMonths);
		}
	}

	public record OperatingPolicyPayload(
			@Schema(description = """
					무엇을 우선할지.
					KEEP_RESERVE — 여유 자금을 지키는 쪽
					MAX_REVENUE — 매출을 키우는 쪽""",
					allowableValues = {"KEEP_RESERVE", "MAX_REVENUE"}, example = "KEEP_RESERVE")
			@NotBlank String profileType,

			@Schema(description = "지키고 싶은 여유 자금의 비율", example = "0.20")
			BigDecimal reserveRatio,

			@Schema(description = "비율을 무엇에 대해 재는지", example = "MONTHLY_OUTFLOW")
			@NotBlank String basis,

			@Schema(description = "무엇을 목표로 평가할지", example = "ENDING_BALANCE")
			@NotBlank String targetMetric,

			@Schema(description = "정책 버전. 같은 입력에 같은 판정이 나오는지 추적하는 근거다", example = "v1")
			@NotBlank String policyVersion) {

		OperatingPolicy toDomain() {
			OperatingPolicy.ProfileType type;
			try {
				type = OperatingPolicy.ProfileType.valueOf(profileType);
			} catch (IllegalArgumentException unknown) {
				throw new BusinessException(ErrorCode.VALIDATION_ERROR);
			}
			// basis/targetMetric/policyVersion 위반은 canonical 생성자가 IllegalArgumentException 으로
			// 던지고 GlobalExceptionHandler 가 400 으로 옮긴다 (REVIEW HIGH-1).
			return new OperatingPolicy(type, reserveRatio, basis, targetMetric, policyVersion);
		}
	}

	public Long expectedTwinVersion() {
		return source == null ? null : source.twinVersion();
	}

	public OperatingPolicy operatingPolicyOrNull() {
		return operatingPolicy == null ? null : operatingPolicy.toDomain();
	}

	public List<TimelineMove> moveCommands() {
		return moves.stream().map(MovePayload::toDomain).toList();
	}

	private static List<YearMonth> months(List<String> raw) {
		if (raw == null) {
			return List.of();
		}
		return raw.stream().map(TimelineApprovalRequest::month).toList();
	}

	private static YearMonth month(String value) {
		try {
			return YearMonth.parse(value);
		} catch (DateTimeParseException | NullPointerException malformed) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
	}
}
