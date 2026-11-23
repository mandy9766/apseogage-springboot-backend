package com.ssafy.apseogage.simulation.ai.chat.application;

import com.ssafy.apseogage.simulation.ai.chat.domain.ChatAnswer;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatIntent;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatQuestion;
import com.ssafy.apseogage.simulation.ai.chat.domain.ConversationalContext;
import com.ssafy.apseogage.simulation.ai.chat.domain.QueryCapability;
import com.ssafy.apseogage.simulation.ai.summary.application.SafetyPolicyGuard;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 인사와 능력 안내에 답한다 ({@code S15P21A308-453}).
 *
 * <p><b>무엇을 말할지와 어떻게 말할지를 나눈다.</b> 내용은 {@link CapabilityPhrases}
 * 가 정하고 — 그 답은 서버가 알고 모델이 지어내면 안 된다 — 모델은 그것을 사람 말로
 * 옮기기만 한다.
 *
 * <p><b>세 겹으로 막는다.</b>
 *
 * <ol>
 *   <li>{@link ConversationalAnswerGuard} — 숫자·날짜·판단이 있으면 폐기
 *   <li>{@link SafetyPolicyGuard} — 데이터 답변과 같은 금융 안전정책
 *   <li>템플릿 폴백 — 위 둘에 걸리거나 LLM 이 죽어도 답은 나간다
 * </ol>
 *
 * <p>세 번째가 중요하다. 인사에 실패하는 챗봇은 고장 난 것으로 보인다.
 */
@Service
public class ConversationalAnswerComposer {

	private static final Logger log =
			LoggerFactory.getLogger(ConversationalAnswerComposer.class);

	private final CapabilityResolver capabilityResolver;
	private final ConversationalNarrator narrator;
	private final ConversationalAnswerGuard guard;
	private final SafetyPolicyGuard safetyGuard;

	public ConversationalAnswerComposer(
			CapabilityResolver capabilityResolver,
			Optional<ConversationalNarrator> narrator,
			ConversationalAnswerGuard guard,
			SafetyPolicyGuard safetyGuard) {

		// Optional 로 받는다. AI Service 주소가 없으면 빈이 없고, 그때도 템플릿으로 답한다.
		this.capabilityResolver = capabilityResolver;
		this.narrator = narrator.orElse(null);
		this.guard = guard;
		this.safetyGuard = safetyGuard;
	}

	/**
	 * 답한다. <b>실패하지 않는다</b> — 최악의 경우 템플릿이다.
	 *
	 * @param intent {@code SMALL_TALK} 또는 {@code CAPABILITY}
	 */
	public ChatAnswer compose(
			AiRequestContext context, ChatQuestion question, ChatIntent intent) {

		List<QueryCapability> capabilities = capabilityResolver.describe(
				context.hasScenario(), question.allowExternalSources(), null, null);

		List<String> answerable = CapabilityPhrases.answerable(capabilities);
		List<String> unavailable = CapabilityPhrases.unavailable(capabilities);
		// 대화 답변에는 Twin 기준 시각이 없다 — 조회를 하지 않았기 때문이다.
		// 추천 질문은 보조 정보라 서버 날짜로 달을 잡아도 된다.
		List<String> suggested = withoutAlreadyAsked(
				SuggestedQuestions.of(capabilities, null, null), question);

		ConversationalContext safe = new ConversationalContext(
				question.content(), intent, answerable, unavailable, suggested);

		GeneratedSummary draft = generate(safe);
		if (draft == null) {
			return template(safe, context);
		}

		return ChatAnswer.conversational(
				text(draft), context.basis(),
				// 후속 질문은 서버가 만든 것으로 고정한다. 모델이 지어낸 질문은
				// 조회할 수 없는 것일 수 있다. 작별·감사에는 붙이지 않는다 —
				// 대화를 닫으려는 분께 질문 목록을 들이미는 것이 된다.
				intent.offersFollowUps() ? suggested : List.of());
	}

	/**
	 * 이미 물어본 질문을 뺀다 ({@code S15P21A308-455}).
	 *
	 * <p>인사를 다섯 번 하면 똑같은 네 개가 다섯 번 붙었다. 방금 물어본 것을 다시
	 * 권하는 것은 듣지 않는 것이다.
	 *
	 * <p>공백과 물음표를 무시하고 견준다 — 사용자가 칩을 눌렀는지 직접 쳤는지에
	 * 따라 표기가 조금씩 다르다.
	 */
	private static List<String> withoutAlreadyAsked(
			List<String> suggested, ChatQuestion question) {

		Set<String> asked = new LinkedHashSet<>();
		asked.add(normalize(question.content()));
		question.history().stream()
				.filter(turn -> turn.role() == ChatQuestion.Role.USER)
				.map(turn -> normalize(turn.content()))
				.forEach(asked::add);

		return suggested.stream()
				.filter(candidate -> !asked.contains(normalize(candidate)))
				.toList();
	}

	private static String normalize(String text) {
		// "\\s" 로 써야 정규식의 공백 클래스다. "\s" 는 Java 15 부터 공백 문자
		// 이스케이프라 컴파일은 되지만 탭·줄바꿈을 놓친다.
		return text == null ? "" : text.replaceAll("[\\s?？]", "");
	}

	/** 초안을 만든다. 쓸 수 없으면 {@code null} — 호출자가 템플릿으로 간다. */
	private GeneratedSummary generate(ConversationalContext safe) {
		if (narrator == null) {
			return null;
		}
		GeneratedSummary draft;
		try {
			draft = narrator.narrate(safe);
		} catch (AnswerNarrator.NarrationException e) {
			log.info("대화 문장 생성 실패. 템플릿으로 답한다. cause={}",
					e.getClass().getSimpleName());
			return null;
		}

		if (draft == null || draft.isBlank()) {
			return null;
		}
		if (!guard.passes(draft)) {
			// 값은 남기지 않는다 (NFR-034). 걸렸다는 사실만 남긴다.
			log.info("대화 답변에 숫자·날짜·판단이 섞였다. 템플릿으로 답한다. intent={}",
					safe.intent());
			return null;
		}
		SafetyPolicyGuard.Verdict safety = safetyGuard.inspect(draft.allSentences());
		if (!safety.passed()) {
			log.warn("대화 답변 안전정책 위반. 템플릿으로 답한다. reasons={}", safety.reasons());
			return null;
		}
		return draft;
	}

	/** 문장을 한 덩어리로 합친다. 계약의 {@code answer} 는 문자열 하나다. */
	private static String text(GeneratedSummary draft) {
		List<String> parts = new ArrayList<>();
		if (draft.headline() != null && !draft.headline().isBlank()) {
			parts.add(draft.headline().trim());
		}
		for (String line : draft.body()) {
			if (line != null && !line.isBlank()) {
				parts.add(line.trim());
			}
		}
		return String.join(" ", parts);
	}

	/**
	 * LLM 없이 만드는 답.
	 *
	 * <p>재료는 같다 — {@link ChatPhrases} 다. 문장이 덜 자연스러울 뿐 내용은
	 * 정확하고, 무엇보다 <b>실패하지 않는다</b>.
	 *
	 * <p>종류마다 문구가 다르다. 한 문구로 뭉치면 작별에 "안녕하세요" 가 나간다.
	 */
	private static ChatAnswer template(ConversationalContext safe, AiRequestContext context) {
		StringBuilder sb = new StringBuilder(ChatPhrases.opening(safe.intent()));

		// 작별과 감사는 여기서 끝낸다. 무엇을 물어보라고 권하지 않는다.
		if (!safe.intent().offersFollowUps()) {
			return ChatAnswer.conversational(sb.toString(), context.basis(), List.of());
		}

		if (safe.nothingAnswerable()) {
			sb.append(ChatPhrases.NOTHING_ANSWERABLE);
		} else if (safe.intent().wantsFullCapabilityList()) {
			sb.append(ChatPhrases.CAN_ASK).append(String.join(", ", safe.answerable())).append('.');
			if (!safe.unavailable().isEmpty()) {
				sb.append(ChatPhrases.CANNOT_USE)
						.append(String.join(", ", safe.unavailable())).append('.');
			}
		} else {
			// 인사에 기능 목록을 쏟으면 인사가 아니다. 한 줄로 줄인다.
			sb.append(ChatPhrases.SHORT_GUIDE);
		}

		return ChatAnswer.conversational(sb.toString(), context.basis(),
				safe.intent().offersFollowUps() ? safe.suggested() : List.of());
	}
}
