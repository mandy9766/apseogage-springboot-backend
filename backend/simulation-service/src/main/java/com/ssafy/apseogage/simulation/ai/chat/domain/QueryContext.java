package com.ssafy.apseogage.simulation.ai.chat.domain;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityReason;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.SourceType;
import java.util.List;
import java.util.Objects;

/**
 * 질의 가능 범위 ({@code AI-14}).
 *
 * <p><b>서버 상태를 만들지 않는 순수 조회의 결과다.</b> 대화를 생성하지 않으므로
 * 이 타입에 대응하는 DB 행이 없고, 반복 조회해도 아무것도 남지 않는다
 * ({@code FR-AI-021}, {@code BR-044}).
 *
 * @param scenario           기준으로 삼은 계획. 지정하지 않았으면 {@code null}
 * @param basis              기준 버전·시각. {@code AI-11} 의 {@code expectedBasis} 가 된다
 * @param capabilities       기능별 가용 상태
 * @param suggestedQuestions {@code AVAILABLE} 인 기능만으로 만든 추천 질문
 */
public record QueryContext(
		Scenario scenario,
		QueryBasis basis,
		List<QueryCapability> capabilities,
		List<String> suggestedQuestions) {

	/** 대화 보관 정책. <b>상수다</b> — 설정으로 바꿀 수 없다. */
	public static final String RETENTION = "SESSION_ONLY";

	/**
	 * 화면이 질문 입력 <b>전에</b> 표시할 안내 ({@code AI-14} §4).
	 *
	 * <p>설정 가능하게 만들지 않는다. 그러면 {@code BR-044}("대화 내역을 서버에 저장하지
	 * 않는다")를 지키는지가 배포 설정에 달린 것이 된다.
	 */
	public static final String RETENTION_NOTICE = "대화는 이 화면을 벗어나면 사라집니다.";

	public QueryContext {
		Objects.requireNonNull(basis, "basis");
		capabilities = List.copyOf(capabilities);
		suggestedQuestions = List.copyOf(suggestedQuestions);
	}

	/**
	 * 기준으로 삼은 계획.
	 *
	 * @param scenarioId 공개 ID. <b>내부 PK 를 담지 않는다</b> (API 공통규약 §5)
	 */
	public record Scenario(String scenarioId, String name) {
	}

	/**
	 * 외부 상권 자료를 이 사업장에서 <b>허용할 수 있는</b> 상태인지.
	 *
	 * <p>실제 허용은 요청 단위이며 {@code AI-11} 의 {@code allowExternalSources} 로
	 * 전달한다 ({@code FR-AI-017}). 여기서는 화면이 토글을 활성화해도 되는지만 알린다 —
	 * 연동 자체가 없으면 토글을 켜 봐야 아무 일도 일어나지 않는다.
	 */
	public boolean externalSourcesAvailable() {
		return capabilities.stream()
				.filter(c -> c.sourceType() == SourceType.EXTERNAL)
				// "지금 쓰고 있는가" 가 아니라 "허용할 수 있는가" 다. 동의가 없어서
				// 비가용인 것은 화면에서 토글을 켜면 해결되므로 여기서는 true 다.
				// 연동 자체가 없으면 토글을 켜 봐야 아무 일도 일어나지 않는다.
				.anyMatch(c -> c.usable()
						|| c.reasonCode() == CapabilityReason.EXTERNAL_SOURCE_CONSENT_REQUIRED);
	}
}
