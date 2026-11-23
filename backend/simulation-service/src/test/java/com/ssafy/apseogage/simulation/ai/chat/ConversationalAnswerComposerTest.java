package com.ssafy.apseogage.simulation.ai.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.chat.application.AnswerNarrator;
import com.ssafy.apseogage.simulation.ai.chat.application.CapabilityResolver;
import com.ssafy.apseogage.simulation.ai.chat.application.ConversationalAnswerComposer;
import com.ssafy.apseogage.simulation.ai.chat.application.ConversationalAnswerGuard;
import com.ssafy.apseogage.simulation.ai.chat.application.ConversationalNarrator;
import com.ssafy.apseogage.simulation.ai.chat.domain.AnswerStatus;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatAnswer;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatIntent;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatQuestion;
import com.ssafy.apseogage.simulation.ai.chat.domain.ConversationalContext;
import com.ssafy.apseogage.simulation.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.simulation.ai.summary.application.SafetyPolicyGuard;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolRegistry;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ReadOnlyTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 인사·능력 안내 ({@code S15P21A308-453}).
 *
 * <p>여기서 확인할 것은 <b>말하면 안 되는 것을 말하지 않는지</b>다. 이 경로는
 * 아무것도 조회하지 않으므로 문장에 나타난 금액·날짜는 전부 지어낸 것이고,
 * 수치 없는 판단("안전합니다")은 근거 없는 금융 판단이다 (CLAUDE.md §7).
 */
class ConversationalAnswerComposerTest {

	private static final long USER_ID = 10L;
	private static final long BUSINESS_ID = 20L;
	private static final long STORE_ID = 30L;
	private static final long TWIN_VERSION = 18L;

	// ── 픽스처 ──────────────────────────────────────────────────

	private static ToolRegistry registryWith(ToolCode... codes) {
		List<ReadOnlyTool> tools = Arrays.stream(codes)
				.map(code -> (ReadOnlyTool) new ReadOnlyTool() {
					@Override
					public ToolCode code() {
						return code;
					}

					@Override
					public Map<String, Object> read(
							AiRequestContext context, Map<String, String> params) {
						return Map.of();
					}
				})
				.toList();
		return new ToolRegistry(tools);
	}

	private static AiRequestContext context() {
		Map<CapabilityCode, CapabilityStatus> capabilities = new EnumMap<>(CapabilityCode.class);
		capabilities.put(CapabilityCode.STORE_FINANCIAL_READ, CapabilityStatus.AVAILABLE);
		capabilities.put(CapabilityCode.PLAN_RESULT_READ, CapabilityStatus.UNAVAILABLE);
		capabilities.put(CapabilityCode.COMMERCIAL_AREA_READ, CapabilityStatus.UNAVAILABLE);
		return new AiRequestContext(USER_ID, BUSINESS_ID, STORE_ID, null,
				ToolBasis.ofTwin(TWIN_VERSION), false, capabilities);
	}

	private static ChatQuestion question(String content) {
		return ChatQuestion.of(content, null, false, List.of());
	}

	/** 지정한 문장을 내는 Narrator. 무엇을 받았는지도 기록한다. */
	private static final class Scripted implements ConversationalNarrator {

		private final GeneratedSummary draft;
		private final RuntimeException failure;
		private final List<ConversationalContext> received = new ArrayList<>();

		private Scripted(GeneratedSummary draft, RuntimeException failure) {
			this.draft = draft;
			this.failure = failure;
		}

		static Scripted saying(String headline, String... body) {
			return new Scripted(new GeneratedSummary(headline, List.of(body), List.of()), null);
		}

		static Scripted failing() {
			return new Scripted(null, new AnswerNarrator.NarrationException("장애"));
		}

		@Override
		public GeneratedSummary narrate(ConversationalContext context) {
			received.add(context);
			if (failure != null) {
				throw failure;
			}
			return draft;
		}
	}

	private static ConversationalAnswerComposer composer(
			ConversationalNarrator narrator, ToolCode... registered) {

		return new ConversationalAnswerComposer(
				new CapabilityResolver(registryWith(registered)),
				Optional.ofNullable(narrator),
				new ConversationalAnswerGuard(new FigureExtractor()),
				new SafetyPolicyGuard());
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("인사")
	class SmallTalk {

		@Test
		@DisplayName("인사에 답한다 — 예전에는 '지금은 답변을 만들 수 없습니다' 였다")
		void greets() {
			ChatAnswer answer = composer(
					Scripted.saying("안녕하세요, 사장님.", "무엇을 도와드릴까요?"),
					ToolCode.STORE_FINANCIAL_READ)
					.compose(context(), question("안녕"), ChatIntent.GREETING);

			assertThat(answer.status()).isEqualTo(AnswerStatus.VERIFIED);
			assertThat(answer.answer()).contains("안녕하세요");
			assertThat(answer.notice()).isNull();
		}

		@Test
		@DisplayName("조회한 것이 없으므로 수치와 출처가 비어 있다 — 사실 그대로다")
		void carriesNoEvidence() {
			ChatAnswer answer = composer(
					Scripted.saying("안녕하세요, 사장님."), ToolCode.STORE_FINANCIAL_READ)
					.compose(context(), question("안녕"), ChatIntent.GREETING);

			assertThat(answer.metrics()).isEmpty();
			assertThat(answer.sources()).isEmpty();
		}
	}

	@Nested
	@DisplayName("말하면 안 되는 것")
	class Guarded {

		@Test
		@DisplayName("숫자가 섞이면 버리고 템플릿으로 답한다")
		void discardsFigures() {
			// 아무것도 조회하지 않았다. 여기 나온 금액은 전부 지어낸 것이다.
			ChatAnswer answer = composer(
					Scripted.saying("안녕하세요.", "현재 잔액은 18,400,000원입니다."),
					ToolCode.STORE_FINANCIAL_READ)
					.compose(context(), question("안녕"), ChatIntent.GREETING);

			assertThat(answer.answer()).doesNotContain("18,400,000");
			// 그래도 답은 나간다.
			assertThat(answer.status()).isEqualTo(AnswerStatus.VERIFIED);
			assertThat(answer.answer()).contains("안녕하세요");
		}

		@Test
		@DisplayName("날짜가 섞여도 버린다")
		void discardsDates() {
			ChatAnswer answer = composer(
					Scripted.saying("안녕하세요.", "2026년 8월 실적을 보고 계시네요."),
					ToolCode.STORE_FINANCIAL_READ)
					.compose(context(), question("안녕"), ChatIntent.GREETING);

			assertThat(answer.answer()).doesNotContain("2026");
		}

		@Test
		@DisplayName("수치 없는 판단도 버린다 — 분류 오류가 났을 때 가장 나쁜 문장이다")
		void discardsVerdicts() {
			// 숫자를 막아도 이 문장은 쓸 수 있다. 사장님은 이 말을 믿고 자금을
			// 준비하지 않는다.
			ChatAnswer answer = composer(
					Scripted.saying("안녕하세요.", "지금 가게는 안전한 편이에요."),
					ToolCode.STORE_FINANCIAL_READ)
					.compose(context(), question("안녕"), ChatIntent.GREETING);

			assertThat(answer.answer()).doesNotContain("안전한");
			assertThat(answer.answer()).contains("물어봐 주세요");
		}

		@Test
		@DisplayName("지표 이름의 '안전마진' 은 판단이 아니다 — 통과시킨다")
		void metricNameIsNotAVerdict() {
			ChatAnswer answer = composer(
					Scripted.saying("최저 잔액과 안전마진을 알려드릴 수 있어요."),
					ToolCode.STORE_FINANCIAL_READ)
					.compose(context(), question("뭘 도와줄 수 있어?"), ChatIntent.CAPABILITY);

			// 모델 문장이 그대로 살아 있으면 가드를 통과한 것이다.
			assertThat(answer.answer()).isEqualTo("최저 잔액과 안전마진을 알려드릴 수 있어요.");
		}
	}

	@Nested
	@DisplayName("능력 안내")
	class Capability {

		@Test
		@DisplayName("쓸 수 있는 근거만 모델에게 알려 준다 — 없는 기능을 지어낼 재료를 주지 않는다")
		void tellsOnlyWhatIsAvailable() {
			Scripted narrator = Scripted.saying("이런 것을 물어보실 수 있어요.");

			composer(narrator, ToolCode.STORE_FINANCIAL_READ)
					.compose(context(), question("뭘 도와줄 수 있어?"), ChatIntent.CAPABILITY);

			ConversationalContext sent = narrator.received.get(0);
			assertThat(sent.purpose()).isEqualTo("CHAT_CAPABILITY");
			assertThat(sent.answerable()).anyMatch(s -> s.contains("매출"));
			// 계획과 상권은 지금 쓸 수 없다. 할 수 있다고 말할 재료를 주지 않는다.
			assertThat(sent.answerable()).noneMatch(s -> s.contains("계획"));
			assertThat(sent.answerable()).noneMatch(s -> s.contains("동네"));
		}

		@Test
		@DisplayName("쓸 수 없는 근거는 이유와 함께 알려 준다")
		void explainsWhatIsBlocked() {
			Scripted narrator = Scripted.saying("이런 것을 물어보실 수 있어요.");

			composer(narrator, ToolCode.STORE_FINANCIAL_READ)
					.compose(context(), question("뭘 도와줄 수 있어?"), ChatIntent.CAPABILITY);

			// "쓸 수 없습니다" 만 말하면 사장님이 할 수 있는 것이 없다.
			assertThat(narrator.received.get(0).unavailable()).isNotEmpty();
			assertThat(narrator.received.get(0).unavailable())
					.allMatch(line -> line.contains("—"));
		}

		@Test
		@DisplayName("이미 물어본 질문은 다시 권하지 않는다 (S15P21A308-455)")
		void doesNotRepeatWhatWasAlreadyAsked() {
			// 인사를 다섯 번 하면 똑같은 네 개가 다섯 번 붙었다.
			Scripted narrator = Scripted.saying("이런 것을 물어보실 수 있어요.");
			ChatQuestion first = ChatQuestion.of(
					"뭘 도와줄 수 있어?", null, false, List.of());

			ChatAnswer answer = composer(narrator, ToolCode.STORE_FINANCIAL_READ)
					.compose(context(), first, ChatIntent.CAPABILITY);

			String repeated = answer.followUpQuestions().get(0);
			ChatQuestion second = ChatQuestion.of(repeated, null, false,
					List.of(new ChatQuestion.Turn(ChatQuestion.Role.USER, repeated)));

			ChatAnswer again = composer(narrator, ToolCode.STORE_FINANCIAL_READ)
					.compose(context(), second, ChatIntent.CAPABILITY);

			assertThat(again.followUpQuestions()).doesNotContain(repeated);
		}

		@Test
		@DisplayName("후속 질문은 서버가 만든 것으로 고정한다")
		void followUpsComeFromServer() {
			// 모델이 지어낸 질문은 조회할 수 없는 것일 수 있다.
			Scripted narrator = Scripted.saying("이런 것을 물어보실 수 있어요.");

			ChatAnswer answer = composer(narrator, ToolCode.STORE_FINANCIAL_READ)
					.compose(context(), question("뭘 도와줄 수 있어?"), ChatIntent.CAPABILITY);

			assertThat(answer.followUpQuestions())
					.isEqualTo(narrator.received.get(0).suggested());
			assertThat(answer.followUpQuestions()).isNotEmpty();
		}
	}

	@Nested
	@DisplayName("LLM 없이도 답한다")
	class Fallback {

		@Test
		@DisplayName("문장 생성이 실패해도 인사는 나간다")
		void narratorFailure() {
			ChatAnswer answer = composer(Scripted.failing(), ToolCode.STORE_FINANCIAL_READ)
					.compose(context(), question("안녕"), ChatIntent.GREETING);

			assertThat(answer.status()).isEqualTo(AnswerStatus.VERIFIED);
			assertThat(answer.answer()).contains("안녕하세요");
			// 인사에 기능 목록을 쏟지 않는다. 한 줄로 안내한다.
			assertThat(answer.answer()).contains("물어봐 주세요");
		}

		@Test
		@DisplayName("AI Service 미연동이어도 답한다")
		void noNarratorAtAll() {
			ChatAnswer answer = composer(null, ToolCode.STORE_FINANCIAL_READ)
					.compose(context(), question("뭘 도와줄 수 있어?"), ChatIntent.CAPABILITY);

			assertThat(answer.answer()).contains("매출");
			// 능력 안내에는 인사말을 붙이지 않는다 — 묻지 않은 말이다.
			assertThat(answer.answer()).doesNotContain("안녕하세요");
		}

		@Test
		@DisplayName("템플릿 답변에도 숫자가 없다")
		void templateHasNoFigures() {
			ChatAnswer answer = composer(null, ToolCode.STORE_FINANCIAL_READ)
					.compose(context(), question("안녕"), ChatIntent.GREETING);

			assertThat(new ConversationalAnswerGuard(new FigureExtractor())
					.passes(new GeneratedSummary(answer.answer(), List.of(), List.of())))
					.isTrue();
		}
	}
}
