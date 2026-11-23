package com.ssafy.apseogage.simulation.ai.chat.domain;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityReason;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.SourceType;
import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * 화면이 노출할 수 있는 질의 기능 하나 ({@code AI-14} 응답의 {@code capabilities[]}).
 *
 * <p><b>내부 {@link com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode} 가
 * 아니라 공개 {@link CapabilityCode} 를 담는다.</b> 두 열거형은 1:1 이 아니다 —
 * {@code PLAN_RESULT_READ} 하나가 내부 {@code SCENARIO_READ}·{@code SIMULATION_RESULT_READ}
 * 를 덮는다. 상수 이름이 일부 겹치는 것은 우연이며, 계약이 막으려는 것은 내부 Tool 의
 * <b>목록·개수·파라미터</b>가 드러나는 것이다 ({@code AI-11} §7 주석 참조).
 *
 * @param code       공개 기능 코드
 * @param status     현재 가용 상태
 * @param reasonCode 쓸 수 없는 이유. {@code AVAILABLE} 이면 {@code null}
 * @param asOf       그 근거의 데이터 기준 시각. 알 수 없으면 {@code null}
 */
public record QueryCapability(
		CapabilityCode code,
		CapabilityStatus status,
		CapabilityReason reasonCode,
		OffsetDateTime asOf) {

	public QueryCapability {
		Objects.requireNonNull(code, "code");
		Objects.requireNonNull(status, "status");

		// 쓸 수 있는데 사유가 붙어 있으면 화면이 "가능한데 왜 안 되지" 를 표시한다.
		if (status == CapabilityStatus.AVAILABLE && reasonCode != null) {
			throw new IllegalArgumentException("AVAILABLE 인 기능에는 사유가 없다");
		}
		// 반대로 사유 없는 비가용은 사용자가 할 수 있는 행동을 알 수 없게 만든다
		// (동의하면 되는지, 기다려야 하는지, 연결하러 가야 하는지).
		if (status != CapabilityStatus.AVAILABLE && reasonCode == null) {
			throw new IllegalArgumentException("쓸 수 없는 기능에는 사유가 있어야 한다");
		}
	}

	public static QueryCapability available(CapabilityCode code, OffsetDateTime asOf) {
		return new QueryCapability(code, CapabilityStatus.AVAILABLE, null, asOf);
	}

	public static QueryCapability unavailable(CapabilityCode code, CapabilityReason reason) {
		return new QueryCapability(code, CapabilityStatus.UNAVAILABLE, reason, null);
	}

	public SourceType sourceType() {
		return code.sourceType();
	}

	public boolean usable() {
		return status.callable();
	}
}
