package com.ssafy.apseogage.simulation.ai.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.chat.application.ChatPhrases;
import com.ssafy.apseogage.simulation.ai.chat.application.SuggestedQuestions;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatIntent;
import com.ssafy.apseogage.simulation.ai.chat.domain.QueryCapability;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityReason;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 챗봇 정적 문구가 실제 상태를 따라가는지 ({@code S15P21A308-455}).
 *
 * <p>문구를 코드에 두는 대가로 얻는 것이 이 테스트다. 설정 파일로 뺐다면 새 기능을
 * 더했을 때 문구가 빠진 것을 아무도 잡지 못한다.
 */
class ChatPhrasesTest {

	private static final OffsetDateTime AS_OF =
			OffsetDateTime.of(2026, 9, 1, 9, 0, 0, 0, ZoneOffset.ofHours(9));

	private static QueryCapability available(CapabilityCode code) {
		return QueryCapability.available(code, AS_OF);
	}

	private static QueryCapability unavailable(CapabilityCode code) {
		return QueryCapability.unavailable(code, CapabilityReason.NO_DATA_AVAILABLE);
	}

	@Nested
	@DisplayName("전수 검사")
	class Exhaustive {

		@Test
		@DisplayName("모든 capability 에 사용자 문구가 있다")
		void everyCapabilityHasAPhrase() {
			// 빠지면 챗봇이 그 기능을 없는 것처럼 군다. 예전에는 조용히 건너뛰어
			// 컴파일도 테스트도 잡지 못했다.
			for (CapabilityCode code : CapabilityCode.values()) {
				assertThat(ChatPhrases.CAPABILITY)
						.as("%s 의 사용자 문구가 없다 — ChatPhrases 에 추가해야 한다", code)
						.containsKey(code);
			}
		}

		@Test
		@DisplayName("모든 비가용 사유에 안내 문구가 있다")
		void everyReasonHasAPhrase() {
			// 사유를 옮기지 못하면 그 항목을 통째로 빼 버리므로, 사장님은 무엇이
			// 막혔는지조차 모른다.
			for (CapabilityReason reason : CapabilityReason.values()) {
				assertThat(ChatPhrases.BLOCKED)
						.as("%s 의 안내 문구가 없다", reason)
						.containsKey(reason);
			}
		}

		@Test
		@DisplayName("모든 대화 종류에 첫 문장이 정해져 있다")
		void everyConversationalIntentHasAnOpening() {
			for (ChatIntent intent : ChatIntent.values()) {
				if (!intent.conversational() || intent == ChatIntent.CAPABILITY) {
					continue;
				}
				assertThat(ChatPhrases.opening(intent))
						.as("%s 의 첫 문장이 비어 있다", intent)
						.isNotBlank();
			}
		}

		@Test
		@DisplayName("능력 안내에는 인사를 붙이지 않는다 — 묻지 않은 말이다")
		void capabilityDoesNotGreet() {
			assertThat(ChatPhrases.opening(ChatIntent.CAPABILITY)).isEmpty();
		}
	}

	@Nested
	@DisplayName("추천 질문은 실적이 닫힌 달을 쓴다")
	class ClosedMonth {

		@Test
		@DisplayName("기준 시각이 속한 달은 권하지 않는다 — 아직 진행 중이다")
		void skipsTheRunningMonth() {
			// 2026-09-20 기준이면 9월은 아직 안 끝났다. 그 달을 권하면 사용자가
			// 눌렀을 때 "자료가 없습니다" 가 돌아온다.
			OffsetDateTime midMonth =
					OffsetDateTime.of(2026, 9, 20, 9, 0, 0, 0, ZoneOffset.ofHours(9));

			List<String> questions = SuggestedQuestions.of(
					List.of(available(CapabilityCode.STORE_FINANCIAL_READ)), midMonth, null);

			assertThat(questions).allMatch(q -> q.contains(YearMonth.of(2026, 8).toString()));
			assertThat(questions).noneMatch(q -> q.contains("2026-09"));
		}

		@Test
		@DisplayName("질문에 달이 드러난다 — '지난달' 같은 상대 표현을 쓰지 않는다")
		void questionsNameTheMonth() {
			List<String> questions = SuggestedQuestions.of(
					List.of(available(CapabilityCode.STORE_FINANCIAL_READ)), AS_OF, null);

			assertThat(questions).isNotEmpty();
			assertThat(questions).allMatch(q -> q.contains("2026-08"));
			// "지난달" 이 어느 달인지 모호해 모델이 엉뚱한 달로 조회했다.
			assertThat(questions).noneMatch(q -> q.contains("지난달"));
		}

		@Test
		@DisplayName("기준 시각이 없어도 질문을 만든다 — 추천은 보조 정보다")
		void survivesMissingAsOf() {
			assertThat(SuggestedQuestions.of(
					List.of(available(CapabilityCode.STORE_FINANCIAL_READ)), null, null))
					.isNotEmpty();
		}
	}

	@Nested
	@DisplayName("가용한 기능만 권한다")
	class OnlyAvailable {

		@Test
		@DisplayName("계획 질문에 고른 계획 이름이 들어간다")
		void planQuestionsNameThePlan() {
			// AI-14 가 계획을 자동으로 고르므로, 이름이 없으면 어느 계획인지 모른다.
			assertThat(SuggestedQuestions.of(
					List.of(available(CapabilityCode.PLAN_RESULT_READ)), AS_OF, "겨울 확장 계획"))
					.allMatch(q -> q.contains("겨울 확장 계획"));
		}

		@Test
		@DisplayName("쓸 수 없는 기능의 질문은 권하지 않는다")
		void neverSuggestsWhatCannotBeAnswered() {
			List<String> questions = SuggestedQuestions.of(
					List.of(available(CapabilityCode.STORE_FINANCIAL_READ),
							unavailable(CapabilityCode.COMMERCIAL_AREA_READ)),
					AS_OF, null);

			assertThat(questions).noneMatch(q -> q.contains("동네"));
		}

		@Test
		@DisplayName("쓸 수 있는 것이 없으면 아무것도 권하지 않는다")
		void nothingAvailable() {
			assertThat(SuggestedQuestions.of(
					List.of(unavailable(CapabilityCode.STORE_FINANCIAL_READ)), AS_OF, null))
					.isEmpty();
		}
	}
}
