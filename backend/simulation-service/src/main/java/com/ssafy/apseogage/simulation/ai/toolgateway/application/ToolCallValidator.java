package com.ssafy.apseogage.simulation.ai.toolgateway.application;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.SanitizedToolCall;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 파라미터가 선언된 형태에 맞는지 검증한다 (AI 경계 가이드 §5).
 *
 * <p>범위 검증({@code OwnershipGuard})과 분리한 이유: 범위는 <b>신뢰 문제</b>이고
 * 파라미터 형태는 <b>계약 문제</b>다. 전자는 값을 버리고, 후자는 요청을 거절한다.
 *
 * <p>파라미터 사이의 의미 규칙(예: {@code from} 이 {@code to} 보다 앞인가)은 검증하지 않는다.
 * 그건 Tool 마다 다른 도메인 지식이고, 여기서 다루면 Tool 이 늘 때마다 이 클래스가 커진다.
 *
 * <p>오류 메시지에 <b>내부 Tool 이름과 파라미터 값을 넣지 않는다</b> —
 * 오류 응답은 사용자에게 그대로 노출되고, 값에는 사용자 질문 조각이 섞여 있을 수 있다.
 */
@Component
public class ToolCallValidator {

	public void validate(SanitizedToolCall call) {
		ToolCode toolCode = call.toolCode();
		Map<String, ToolCode.Param> declared = toolCode.parameterIndex();

		// 선언되지 않은 파라미터는 거절한다. 예약 이름은 이미 걷어냈으므로
		// 여기 남은 미선언 파라미터는 계약을 벗어난 요청이다.
		for (String name : call.parameters().keySet()) {
			if (!declared.containsKey(name)) {
				throw invalid();
			}
		}

		for (ToolCode.Param param : toolCode.parameters()) {
			String value = call.parameters().get(param.name());

			if (value == null) {
				if (param.required()) {
					throw invalid();
				}
				continue;
			}

			if (!param.rule().accepts(value)) {
				throw invalid();
			}
		}
	}

	/**
	 * 무엇이 왜 틀렸는지 밝히지 않는다.
	 *
	 * <p>선언된 파라미터 이름을 알려주면 내부 Tool 계약이 그대로 노출된다
	 * (AI-10 — "내부 Tool 이름을 노출하지 않음"). 이 오류는 사용자가 고칠 수 있는
	 * 종류가 아니다 — LLM 이 잘못 제안한 것이고, 상위 계층이 재생성으로 처리한다.
	 */
	private static BusinessException invalid() {
		return new BusinessException(ErrorCode.VALIDATION_ERROR, "요청한 조회 조건을 사용할 수 없습니다.");
	}
}
