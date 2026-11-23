package com.ssafy.apseogage.simulation.ai.explanation.domain;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 이 설명이 무엇을 근거로 만들어졌는가 ({@code FR-AI-014}).
 *
 * <p>설명은 시간이 지나면 틀린다 — 자료가 갱신되고 계획이 바뀌기 때문이다. 그래서
 * "언제 기준의, 어느 버전으로, 어떤 가정 아래 계산한 값인지"를 답과 함께 남긴다.
 * 나중에 같은 결과를 다시 설명했을 때 값이 다르면 여기를 보고 이유를 찾는다.
 *
 * @param twinVersion     계산에 쓴 Financial Twin 버전
 * @param scenarioVersion 계산에 쓴 계획 버전. 기본 예상이면 {@code null}
 * @param engineVersion   계산 엔진 버전. 같은 입력이라도 엔진이 다르면 값이 다를 수 있다
 * @param dataSyncedAt    원천 자료가 마지막으로 동기화된 시각. {@code null} 이면 알 수 없음
 * @param assumptions     적용된 가정.
 *                        <b>지금은 항상 비어 있다 — 이유가 둘이다</b> ({@code OQ-032}).
 *                        <ol>
 *                          <li>{@code simulation_result.assumption_snapshot} 에 쓰는 코드는
 *                              생겼으나 저장 형태가 {@code {"operatingPolicy": …}} 이고,
 *                              여기서 읽는 키는 {@code assumptions} 다
 *                          <li>더 근본적으로 계약의 가정(예: "매출 추세 FLAT")은 <b>Twin 가정</b>
 *                              인데 {@code TwinSnapshot} 에도 {@code FIN-I01} 계약에도 그
 *                              필드가 없다 — Simulation 까지 전달되지 않는다
 *                        </ol>
 *                        <b>키만 맞추지 않는다.</b> {@code operatingPolicy}(운영 목표 정책)를
 *                        가정으로 내보내면 다른 개념을 같은 이름으로 표시하게 된다
 *                        ({@code NFR-035} 용어 일관성).
 */
public record ExplanationBasis(
		long twinVersion,
		Long scenarioVersion,
		String engineVersion,
		OffsetDateTime dataSyncedAt,
		List<String> assumptions) {

	public ExplanationBasis {
		Objects.requireNonNull(engineVersion, "engineVersion");
		assumptions = List.copyOf(Objects.requireNonNullElse(assumptions, List.of()));
	}
}
