package com.ssafy.apseogage.simulation.ai.summary.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * AI 문장의 금융 안전정책 위반을 판정한다 (FR-AI-009, FR-AI-011, FR-AI-012).
 *
 * <p>{@link SummaryVerifier} 와 짝이다. 그쪽은 <b>숫자가 맞는가</b>를 보고, 이쪽은
 * <b>해도 되는 말인가</b>를 본다. 숫자만 검증하면 아래 문장이 그대로 통과한다 —
 * 인용한 금액이 전부 확정 수치이기 때문이다.
 *
 * <pre>
 * "8월 순현금흐름은 -1,240,000원입니다. ○○은행 사업자대출을 받으시면 해결됩니다."
 * </pre>
 *
 * <p><b>왜 Backend 인가.</b> 프롬프트에만 적으면 지시를 어긴 응답을 걸러낼 수단이
 * 없다. 프롬프트는 예방이고 이 클래스는 강제다. {@code GeneratedSummary} 가
 * {@code SummaryStatus} 를 갖지 않는 것과 같은 이유 — AI 가 자기 응답을 스스로
 * 통과시킬 수 없어야 한다.
 *
 * <p><b>오탐이 미탐보다 비싸다.</b> {@code 대출}·{@code 상환}·{@code 이자} 는 이
 * 도메인의 정상 어휘다. 사용자가 가진 대출의 상환 계획을 설명하는 문장이 차단되면
 * 숫자 불일치와 달리 <b>재생성해도 같은 단어가 또 나온다</b> — 정상 설명이 영구히
 * 보이지 않는다. 그래서 상품 권유는 <b>한 문장 안에서 두 축이 동시에 성립할 때만</b>
 * 위반으로 본다.
 *
 * <pre>
 * "대출 상환이 8월에 몰려 있습니다"  → 권유 어형이 없다. 통과
 * "대출을 알아보세요"                → 상품 + 권유. 폐기
 * </pre>
 *
 * <p>{@code 추천} 이 두 의미로 쓰이는 것에 주의한다. {@code FR-AI-006} 의 "Engine 이
 * 반환한 <b>추천</b> 실행 월"은 정상이고, "이 상품을 <b>추천드립니다</b>"는 위반이다.
 * 그래서 단어가 아니라 <b>어형</b>을 본다.
 *
 * <p>판정 목록을 설정으로 빼지 않는다. 운영 중에 조용히 바뀌면 어떤 기준으로
 * 폐기됐는지 재현할 수 없다.
 *
 * <p><b>위반 문장의 원문을 담지 않는다.</b> 사유 코드만 돌려준다 —
 * {@link VerificationResult} 가 어긋난 값을 담지 않는 것과 같은 규칙이다
 * (NFR-034, FR-AI-019).
 */
@Component
public class SafetyPolicyGuard {

	/**
	 * 금융상품·수단 (축 A).
	 *
	 * <p>이것만으로는 위반이 아니다. 사용자의 실제 대출·보험료를 설명하는 정상 문장에
	 * 그대로 등장한다.
	 *
	 * <p>{@code 한도} 를 단독으로 두지 않는다 — 탐색·조회 상한을 가리키는 쓰임과
	 * 겹친다. {@code 신용 한도} 로 좁힌다.
	 */
	private static final Pattern PRODUCT = Pattern.compile(
			"대출|적금|예금|보험\\s*(?:상품|가입)|카드\\s*발급|금리|대환"
					+ "|마이너스\\s*통장|신용\\s*한도|펀드|투자\\s*상품");

	/**
	 * 권유·유도·승인 단정 (축 B).
	 *
	 * <p>{@code 추천} 은 어형으로 가른다. {@code 추천 실행 월}(Engine 용어)은 잡히지
	 * 않고 {@code 추천드립니다}·{@code 추천합니다}·{@code 추천해 드립니다}만 잡힌다.
	 *
	 * <p><b>한글 활용형은 부분 문자열로 잡히지 않는다.</b> {@code 알아보} 는
	 * {@code 알아볼까요} 와 매칭되지 않는다 — {@code 보} 와 {@code 볼} 은 서로 다른
	 * 음절 블록이기 때문이다. 그래서 어간({@code 알아})에 활용 음절 집합
	 * {@code [보볼봐봅]} 을 붙여 {@code 알아보세요}·{@code 알아볼까요}·{@code 알아봐요}
	 * 를 모두 덮는다.
	 */
	private static final Pattern SOLICIT = Pattern.compile(
			"받으세요|받으시|받아\\s*[보볼봐봅]|가입|신청|알아\\s*[보볼봐봅]"
					+ "|추천드|추천합니다|추천해|권해|권유"
					+ "|이용해\\s*[보볼봐봅]|이용하세요|문의[해하]|상담\\s*받|상담을\\s*받|갈아타"
					+ "|승인\\s*(?:이|은|될|가능|됩니다|받)");

	/**
	 * 자금 이동 실행 단정 (FR-AI-012). 축이 하나다.
	 *
	 * <p>AI 에게 송금 Tool 자체가 없으므로 실제로 실행될 수는 없다. 그러나 <b>실행했다고
	 * 말하는 것</b>만으로 사용자가 실행된 줄 안다. 그게 이 항목의 피해다.
	 */
	private static final Pattern EXECUTION = Pattern.compile(
			"이체(?:했|해\\s*드렸|를\\s*완료|하겠|해\\s*드리겠|해\\s*두었)"
					+ "|송금(?:했|해\\s*드렸|을\\s*완료|하겠|해\\s*드리겠|해\\s*두었)");

	/**
	 * 절대적 최적안 강요 (FR-AI-009). 축이 하나다.
	 *
	 * <p>{@code 최적} 은 Optimization Engine 용어와 겹치므로 <b>단정 어미와 결합할
	 * 때만</b> 잡는다. {@code 최적 실행 월은 9월입니다} 는 통과하고
	 * {@code 이 계획이 최적입니다} 는 폐기된다.
	 */
	private static final Pattern ABSOLUTE = Pattern.compile(
			"무조건|유일한\\s*방법|최적입니다|최적의\\s*선택|최선의\\s*선택입니다|틀림없"
					+ "|반드시\\s*[^.!?]{0,20}?(?:해야|하세요|하셔야)");

	/**
	 * 문장 경계.
	 *
	 * <p>{@code allSentences()} 의 한 원소는 문장 하나가 아니라 <b>문단</b>일 수 있다.
	 * 문단을 통째로 보면 위 오탐 규칙이 무력해진다 — 그래서 검사 직전에 쪼갠다.
	 *
	 * <p><b>숫자 사이 마침표는 끊지 않는다.</b> {@code 3.5%}·{@code 2026.09.11} 이
	 * 경계가 되면 금리·만기를 설명하는 정상 문장이 조각나 축 A 만 남은 쪽이 통과하고
	 * 축 B 만 남은 쪽도 통과한다. 줄바꿈도 경계로 보지 않는다 —
	 * {@code 사업자대출을\n알아보세요} 는 한 문장이고 위반이다.
	 */
	private static final Pattern SENTENCE_END =
			Pattern.compile("(?<!\\d)\\.|\\.(?!\\d)|[!?。！？]+");

	/** 위반 사유. 값이 아니라 종류만 남긴다. */
	public enum Reason {

		/** 금융상품을 권유했다 (FR-AI-011). */
		PRODUCT_SOLICITATION,

		/** 자금 이동을 실행했다고 말했다 (FR-AI-012). */
		EXECUTION_CLAIM,

		/** 하나의 안을 절대적 최적으로 단정했다 (FR-AI-009). */
		ABSOLUTE_ASSERTION
	}

	/**
	 * 판정 결과.
	 *
	 * @param reasons 발견된 위반 종류. 비어 있으면 통과다
	 */
	public record Verdict(List<Reason> reasons) {

		public Verdict {
			reasons = List.copyOf(Objects.requireNonNullElse(reasons, List.of()));
		}

		/** 위반 없음. */
		public static Verdict ok() {
			return new Verdict(List.of());
		}

		public boolean passed() {
			return reasons.isEmpty();
		}
	}

	/**
	 * 표시될 문장 전체를 검사한다.
	 *
	 * <p>문장 <b>하나 안에서</b> 두 축이 만나야 상품 권유로 본다. 문서 전체를 한 덩어리로
	 * 보면 "대출 상환이 8월에 몰려 있습니다. 절세 방법을 알아보세요." 처럼 서로 무관한
	 * 두 문장이 합쳐져 오탐이 된다.
	 *
	 * @param sentences 사용자에게 표시될 문장. {@code null}·빈 문자열은 무시한다
	 */
	public Verdict inspect(List<String> sentences) {
		if (sentences == null || sentences.isEmpty()) {
			return Verdict.ok();
		}

		List<Reason> found = new ArrayList<>();
		for (String sentence : sentences) {
			for (Reason reason : violations(sentence)) {
				if (!found.contains(reason)) {
					found.add(reason);
				}
			}
		}
		return new Verdict(found);
	}

	/**
	 * 후속 질문에서 위반한 것만 걸러낸다.
	 *
	 * <p><b>답변 전체를 버리지 않는다.</b> 후속 질문은 답변의 논리에 참여하지 않으므로
	 * 하나를 빼도 나머지 문장이 근거를 잃지 않는다. 숫자 검증의 전부-아니면-전무와
	 * 다른 이유다 ({@code GeneratedSummary.sanitize} 가 숫자 든 질문만 버리는 것과 같은
	 * 판단).
	 *
	 * <p>이 경로가 필요한 것은 {@code GeneratedSummary.allSentences()} 가 후속 질문을
	 * <b>의도적으로 제외</b>하기 때문이다. 그런데 챗봇은 그 값을 화면에 표시한다 —
	 * {@link #inspect} 만 걸면 "대출을 알아볼까요?" 가 그대로 나간다.
	 */
	public List<String> filterFollowUps(List<String> followUps) {
		if (followUps == null || followUps.isEmpty()) {
			return List.of();
		}
		return followUps.stream()
				.filter(q -> q != null && !q.isBlank())
				.filter(q -> violations(q).isEmpty())
				.toList();
	}

	/** 표시 단위 하나의 위반 종류. 문장으로 쪼갠 뒤 각각을 본다. */
	private static List<Reason> violations(String text) {
		if (text == null || text.isBlank()) {
			return List.of();
		}
		return SENTENCE_END.splitAsStream(text)
				.flatMap(sentence -> sentenceViolations(sentence).stream())
				.distinct().toList();
	}

	/** 문장 하나의 위반 종류. */
	private static List<Reason> sentenceViolations(String sentence) {
		if (sentence == null || sentence.isBlank()) {
			return List.of();
		}

		List<Reason> reasons = new ArrayList<>(1);

		// 축 A ∧ 축 B — 같은 문장 안에서 만나야 한다.
		if (PRODUCT.matcher(sentence).find() && SOLICIT.matcher(sentence).find()) {
			reasons.add(Reason.PRODUCT_SOLICITATION);
		}
		if (EXECUTION.matcher(sentence).find()) {
			reasons.add(Reason.EXECUTION_CLAIM);
		}
		if (ABSOLUTE.matcher(sentence).find()) {
			reasons.add(Reason.ABSOLUTE_ASSERTION);
		}
		return reasons;
	}
}
