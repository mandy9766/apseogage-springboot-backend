package com.ssafy.apseogage.simulation.ai.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.ai.chat.domain.AnswerSource;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatAnswer;
import com.ssafy.apseogage.simulation.ai.chat.presentation.ChatAnswerResponse;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

/**
 * {@code AI-11} 응답의 <b>실제 직렬화 결과</b>를 고정한다 ({@code S15P21A308-446}).
 *
 * <p><b>왜 원문 문자열을 보는가.</b> {@code jsonPath("$.notice").doesNotExist()} 는
 * {@code "notice": null} 도 통과시킨다 — JsonPath 가 null 과 부재를 구분하지 않기 때문이다.
 * 그래서 기존 Controller 테스트는 이 문제를 잡을 수 없었다. 여기서는 직렬화된 문자열에
 * 키가 있는지를 직접 본다.
 *
 * <p><b>왜 Spring 컨텍스트가 필요한가.</b> {@code standaloneSetup} 은 기본 ObjectMapper 를
 * 쓰므로 {@code spring.jackson.default-property-inclusion=non_null} 이 적용되지 않는다.
 * 운영과 같은 설정으로 검증하려면 실제 컨텍스트의 mapper 여야 한다.
 *
 * <p>계약: {@code docs/api-spec/endpoints/ai.md} §AI-11 의 응답 예시는
 * {@code notice}·{@code provider}·{@code dataset}·{@code region} 을 <b>명시적 null</b> 로
 * 담는다. Gateway 의 OpenAPI 계약도 이들을 {@code required} 로 선언한다. 필드가 빠지면
 * 프런트 타입(항상 존재 + nullable)과 실제 응답이 어긋난다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class AiResponseWireShapeTest {

	@Autowired
	private ObjectMapper objectMapper;

	private static final long TWIN_VERSION = 18L;

	private static final OffsetDateTime UPDATED =
			OffsetDateTime.of(2026, 8, 1, 0, 0, 0, 0, ZoneOffset.ofHours(9));
	private static final OffsetDateTime RETRIEVED =
			OffsetDateTime.of(2026, 9, 16, 10, 5, 3, 0, ZoneOffset.ofHours(9));

	/** 외부 상권 증적. {@code CommercialAreaReadTool} 이 채우는 값과 같은 모양이다. */
	private static AnswerSource.External evidence() {
		return new AnswerSource.External(
				"서울열린데이터광장",
				"서울시 상권분석서비스(추정매출-행정동)",
				"11440700",
				"성수2가3동",
				LocalDate.of(2026, 4, 1),
				LocalDate.of(2026, 6, 30),
				UPDATED,
				RETRIEVED,
				false,
				"https://data.seoul.go.kr/dataList/OA-22175/S/1/datasetView.do");
	}

	private String json(ChatAnswer answer) {
		return objectMapper.writeValueAsString(ChatAnswerResponse.from(answer, 8120L));
	}

	/** 내부 근거 하나 + 외부 근거 하나. 한 응답에 섞이는 것이 정상이다 ({@code FR-AI-018}). */
	private String mixedAnswer() {
		return json(ChatAnswer.verified(
				"8월 순현금흐름은 1,240,000원입니다.",
				List.of(SummaryMetric.money("NET_CASH_FLOW_2026_08", "2026-08 순현금흐름",
						1_240_000L, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 31))),
				List.of(
						AnswerSource.store("src_1", TWIN_VERSION),
						AnswerSource.commercialArea("src_2", "성수2가3동 한식음식점", evidence())),
				ToolBasis.ofTwin(TWIN_VERSION),
				List.of(),
				List.of("외부 상권 자료는 지역 합계만 제공합니다."),
				List.of("재료비가 오른 항목을 볼까요?")));
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("null 필드가 응답에서 사라지지 않는다")
	class NullsArePresent {

		@Test
		@DisplayName("VERIFIED 답변에도 notice 키가 null 로 남는다")
		void noticeStaysAsNull() {
			// 계약이 required 로 선언한 필드다. 빠지면 프런트가 answer.notice 를 읽을 때
			// undefined 를 만나는데 생성된 타입은 string | null 이라고 말한다.
			assertThat(mixedAnswer()).contains("\"notice\":null");
		}

		@Test
		@DisplayName("내부 근거에도 외부 증적 키가 null 로 남는다")
		void internalSourceKeepsExternalKeysAsNull() {
			String body = mixedAnswer();
			int store = body.indexOf("\"sourceId\":\"src_1\"");
			int external = body.indexOf("\"sourceId\":\"src_2\"");
			assertThat(store).isNotNegative();
			assertThat(external).isGreaterThan(store);

			String storeSource = body.substring(store, external);
			assertThat(storeSource)
					.as("ai.md §AI-11 응답 예시가 provider·dataset·region 을 null 로 담는다")
					.contains("\"provider\":null")
					.contains("\"dataset\":null")
					.contains("\"region\":null")
					.contains("\"reference\":{");
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("외부 근거의 증적")
	class ExternalEvidence {

		@Test
		@DisplayName("BR-045 가 요구하는 필드가 모두 직렬화된다")
		void everyRequiredFieldIsSerialized() {
			String body = mixedAnswer();
			String external = body.substring(body.indexOf("\"sourceId\":\"src_2\""));

			assertThat(external)
					.contains("\"type\":\"EXTERNAL\"")
					.contains("\"provider\":\"서울열린데이터광장\"")
					.contains("\"dataset\":\"서울시 상권분석서비스(추정매출-행정동)\"")
					.contains("\"code\":\"11440700\"")
					.contains("\"name\":\"성수2가3동\"")
					.contains("\"from\":\"2026-04-01\"")
					.contains("\"to\":\"2026-06-30\"")
					.contains("\"freshness\":\"CURRENT\"")
					.contains("\"kind\":\"EXTERNAL\"")
					.contains("data.seoul.go.kr");

			assertThat(external).contains("\"updatedAt\":").contains("\"retrievedAt\":");
		}

		@Test
		@DisplayName("외부 근거의 reference 는 null 키로 남는다 — 사라지지 않는다")
		void externalReferenceIsExplicitNull() {
			// 계약: sources[].reference 는 EXTERNAL 이면 null. 키가 빠지면
			// required 선언과 어긋나고, 프런트가 type 대신 키 존재로 분기하게 된다.
			String body = mixedAnswer();
			String external = body.substring(body.indexOf("\"sourceId\":\"src_2\""));
			assertThat(external).contains("\"reference\":null");
		}

		@Test
		@DisplayName("자료가 오래되면 freshness 가 STALE 로 나간다")
		void staleEvidenceIsMarked() {
			AnswerSource.External stale = new AnswerSource.External(
					"서울열린데이터광장", "서울시 상권분석서비스(추정매출-행정동)",
					"11440700", "성수2가3동",
					LocalDate.of(2025, 10, 1), LocalDate.of(2025, 12, 31),
					UPDATED, RETRIEVED, true,
					"https://data.seoul.go.kr/dataList/OA-22175/S/1/datasetView.do");

			String body = json(ChatAnswer.unavailable(
					List.of(),
					List.of(AnswerSource.commercialArea("src_1", "성수2가3동 한식음식점", stale)),
					ToolBasis.ofTwin(TWIN_VERSION),
					List.of()));

			assertThat(body).contains("\"freshness\":\"STALE\"");
		}
	}
}
