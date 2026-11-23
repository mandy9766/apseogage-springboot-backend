package com.ssafy.apseogage.simulation.ai.cardimpact.application;

import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardEffectInput;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardSafeContext;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 카드 영향 요약 문장의 <b>기간 주장</b>을 입력값과 대조한다 (`FR-SCN-022`, `FR-AI-010`).
 *
 * <p><b>이 클래스가 메우는 구멍.</b> 공용 {@code SummaryVerifier} 는 금액·비율·건수·일수와
 * <b>일(日)까지 있는 날짜</b>만 대조한다. 그래서 이 기능이 만들도록 설계된 두 주장이
 * 검증 밖에 있었다.
 *
 * <ul>
 *   <li>"언제부터" — {@code 2026-12}, {@code 10월} 같은 연·월 표기. 공용 날짜 패턴이
 *       일(日)을 요구해 걸리지 않는다
 *   <li>"얼마 동안" — {@code 3개월}. 공용 추출기에 개월 패턴이 아예 없다
 * </ul>
 *
 * <p>그리고 프롬프트가 모델에게 바로 그 두 가지를 말하라고 지시한다. 무검증 주장을
 * 만들도록 설계된 상태였다.
 *
 * <p><b>공용 계층을 건드리지 않는 이유.</b> {@code FigureExtractor} 에 개월·연월 패턴을
 * 더하면 챗봇({@code ai/chat})과 결과 설명({@code ai/explanation})의 "지난 3개월 재료비
 * 추이" 같은 정상 문장이 확정 수치에 없는 값으로 잡혀 무더기로 폐기된다. 이 가드는
 * {@code ai/cardimpact} 안에만 살고 이 용도에서만 돈다.
 *
 * <p><b>기준은 "모델에게 준 것" 이다.</b> 허용 월은 프롬프트가 실제로 출력하는 목록과
 * 글자 그대로 같다 — {@code USER_SELECTED} 면 확정 실행 월, {@code AUTO_PLACED} 면 허용
 * 월이다. 지표의 기간({@code from}·{@code to})은 프롬프트에 렌더링되지 않으므로 허용
 * 집합에 넣지 않는다. 주지 않은 값을 허용하면 AI 가 기간을 계산하는 것을 합법화한다
 * (`CLAUDE.md` §7).
 *
 * <p>판정 결과를 공용 {@code VerificationResult} 에 합치지 않는다. 그 타입의
 * {@code mismatchCount} 는 "문장에서 뽑아 대조한 <b>숫자</b> 개수" 라는 계약이고
 * 챗봇·결과 설명·Financial 사본이 같은 뜻으로 읽는다.
 *
 * <p>어긋난 <b>값</b>을 담지 않는다. 사유 종류만 돌려준다 (`NFR-034`).
 */
@Component
public class CardPeriodGuard {

	/** 어긋난 주장의 종류. 값은 담지 않는다. */
	public enum Reason {

		/** 입력에 없는 연·월을 말했다 ({@code 2026-12}, {@code 2026년 12월}). */
		YEAR_MONTH,

		/** 입력에 없는 월을 말했다 ({@code 12월}). */
		MONTH,

		/** 입력에 없는 적용 개월을 말했다 ({@code 5개월}). */
		DURATION
	}

	/**
	 * 판정 결과.
	 *
	 * @param reasons 어긋난 종류. 비어 있으면 통과다
	 * @param checked 대조한 표기 개수. 0 이면 문장에 기간 주장이 없었다는 뜻이다
	 */
	public record Verdict(List<Reason> reasons, int checked) {

		public Verdict {
			reasons = List.copyOf(reasons);
		}

		public boolean passed() {
			return reasons.isEmpty();
		}
	}

	/**
	 * 완전 날짜. <b>뽑지 않고 지우기만 한다.</b>
	 *
	 * <p>이 표기는 공용 {@code FigureExtractor}·{@code SummaryVerifier} 의 영역이다.
	 * 확정 시점을 주지 않으므로 거기서 이미 전량 불일치로 폐기된다. 여기서 지우는 것은
	 * 아래 패턴들이 그 구간을 건드려 엉뚱한 연·월을 뽑지 않게 하기 위해서다.
	 */
	private static final Pattern ISO_DATE = Pattern.compile("(\\d{4})-(\\d{1,2})-(\\d{1,2})");

	private static final Pattern KOREAN_DATE =
		Pattern.compile("(?:(\\d{4})\\s*년\\s*)?(\\d{1,2})\\s*월\\s*(\\d{1,2})\\s*일");

	/**
	 * 적용 개월.
	 *
	 * <p>{@code 개} 를 선택적으로 두지 않는다 — 그러면 {@code 10월} 이 {@code 10개월} 로
	 * 삼켜진다. {@code 달} 은 앞에 숫자가 붙을 때만 잡는다. {@code 매달}·{@code 각 달} 은
	 * 반복 주기 문구라 숫자가 없어 자동으로 빠진다.
	 *
	 * <p>앞의 {@code (?<![\\d.,])} 가 {@code 3.5개월} 에서 {@code 5} 만 떼어 가는 것과
	 * {@code 1,200개월} 에서 {@code 200} 만 떼어 가는 것을 막는다.
	 *
	 * <p><b>콤마 없는 정수도 잡는다.</b> 이전 패턴은 {@code \\d{1,3}(?:,\\d{3})*} 라
	 * {@code 1,000개월} 은 잡고 {@code 1000개월} 은 놓쳤다 — 앞의 lookbehind 때문에 뒤쪽
	 * 자리에서 다시 잡히지도 않아 네 자리 이상 주장이 통째로 무검증 통과했다. 공유
	 * 검증기는 개월을 아예 보지 않으므로 그 주장을 볼 곳이 여기뿐이다.
	 *
	 * <p>소수부는 <b>캡처 그룹 안에</b> 둔다. 밖에 두면 {@code 3.5개월} 이 {@code 3} 으로
	 * 잡혀 정수 계약을 어긴 값이 오히려 통과한다.
	 */
	private static final Pattern DURATION =
		Pattern.compile("(?<![\\d.,])((?:\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.\\d+)?)\\s*(?:개월|달)");

	/**
	 * 위 패턴이 읽지 못한 개월 표기.
	 *
	 * <p>{@code 1,0000개월} 처럼 자리 구분이 잘못된 표기는 엄격한 패턴에 걸리지 않는다.
	 * <b>걸리지 않는다고 통과시키지 않는다</b> — 읽지 못한 기간 주장은 판정할 수 없으므로
	 * 불일치로 본다. 엄격한 패턴을 먼저 지운 <b>나머지</b>에만 돌린다.
	 */
	private static final Pattern MALFORMED_DURATION =
		Pattern.compile("[\\d.,]+\\s*(?:개월|달)");

	/**
	 * 연-월 ISO 표기.
	 *
	 * <p>후행 {@code (?!\\s*[-\\d])} 가 필수다. 없으면 {@code 2026-12-01} 에서 백트래킹으로
	 * {@code 2026-1} 이 잡혀 존재하지도 않는 1월 주장이 만들어진다. 완전 날짜를 먼저
	 * 지우므로 실제로 도달하지 않지만 두 겹으로 막는다.
	 */
	private static final Pattern YEAR_MONTH_ISO =
		Pattern.compile("(?<![\\d.])(\\d{4})\\s*-\\s*(\\d{1,2})(?!\\s*[-\\d])");

	private static final Pattern YEAR_MONTH_KOREAN =
		Pattern.compile("(\\d{4})\\s*년\\s*(\\d{1,2})\\s*월");

	/**
	 * 연도 없는 월.
	 *
	 * <p>마지막에 스캔한다. 먼저 돌리면 {@code 2026년 10월} 이 {@code 10월} 로 잡혀 연도가
	 * 사라지고 다른 해의 10월도 통과한다.
	 *
	 * <p>{@code (?<!\\d)} 가 {@code 21월} 에서 {@code 1월} 을 떼어내는 것을 막는다.
	 */
	private static final Pattern BARE_MONTH =
		Pattern.compile("(?<!\\d)(1[0-2]|0?[1-9])\\s*월");

	/**
	 * 문장의 기간 주장을 대조한다.
	 *
	 * <p>입력은 {@code GeneratedSummary.allSentences()} 여야 한다 — 공용 검증기와 같은
	 * 문장 집합을 봐야 한 쪽만 보는 주장이 생기지 않는다.
	 */
	public Verdict inspect(CardSafeContext safe, List<String> sentences) {
		Set<YearMonth> allowedMonths = allowedMonths(safe);
		Set<Integer> allowedDurations = allowedDurations(safe);

		List<Reason> reasons = new ArrayList<>();
		int checked = 0;

		for (String sentence : sentences) {
			if (sentence == null || sentence.isBlank()) {
				continue;
			}

			// 카드 제목은 사용자가 쓴 자유 텍스트다. 제목에 월이 들어 있으면("10월 프로모션")
			// 그 글자가 모델의 주장으로 오인된다. 제목 그대로의 인용만 지운다 —
			// 변형 인용은 막지 못하며 그 한계는 Spec 에 적었다.
			String rest = eraseTitle(sentence, safe.title());

			// 순서가 뜻을 정한다. 완전 날짜 → 개월 → 연월 → 단독 월.
			rest = erase(rest, ISO_DATE);
			rest = erase(rest, KOREAN_DATE);

			Scan durations = collect(rest, DURATION);
			rest = durations.rest();
			for (String raw : durations.values()) {
				checked++;
				if (!durationAllowed(raw, allowedDurations)) {
					reasons.add(Reason.DURATION);
				}
			}

			// 엄격한 패턴이 읽지 못한 개월 표기가 남아 있으면 판정할 수 없는 주장이다.
			// 조용히 넘기면 자리 구분을 흐트러뜨리는 것만으로 검사를 우회할 수 있다.
			Matcher malformed = MALFORMED_DURATION.matcher(rest);
			StringBuilder cleaned = new StringBuilder(rest);
			while (malformed.find()) {
				checked++;
				reasons.add(Reason.DURATION);
				erase(cleaned, malformed.start(), malformed.end());
			}
			rest = cleaned.toString();

			Scan isoMonths = collect(rest, YEAR_MONTH_ISO);
			rest = isoMonths.rest();
			Scan koreanMonths = collect(rest, YEAR_MONTH_KOREAN);
			rest = koreanMonths.rest();

			checked += isoMonths.pairs().size() + koreanMonths.pairs().size();
			for (int[] pair : isoMonths.pairs()) {
				if (!yearMonthAllowed(pair, allowedMonths)) {
					reasons.add(Reason.YEAR_MONTH);
				}
			}
			for (int[] pair : koreanMonths.pairs()) {
				if (!yearMonthAllowed(pair, allowedMonths)) {
					reasons.add(Reason.YEAR_MONTH);
				}
			}

			Scan bare = collect(rest, BARE_MONTH);
			for (String raw : bare.values()) {
				checked++;
				if (!bareMonthAllowed(raw, allowedMonths)) {
					reasons.add(Reason.MONTH);
				}
			}
		}

		return new Verdict(reasons, checked);
	}

	/**
	 * 인용할 수 있는 월.
	 *
	 * <p>프롬프트가 출력하는 목록과 글자 그대로 같다. {@code AUTO_PLACED} 는 확정 실행
	 * 월이 없고 조립 단계가 그 목록을 비워 보낸다.
	 */
	private static Set<YearMonth> allowedMonths(CardSafeContext safe) {
		return new LinkedHashSet<>(
			"USER_SELECTED".equals(safe.scheduleMode()) ? safe.executionMonths() : safe.allowedMonths());
	}

	/**
	 * 인용할 수 있는 적용 개월.
	 *
	 * <p>{@code durationMonths} 가 {@code null} 인 효과는 개월 지표가 만들어지지 않아
	 * 그 숫자가 모델에게 가지 않는다. 조립이 창 계산에만 쓰는 기본값 1 도 넣지 않는다.
	 */
	private static Set<Integer> allowedDurations(CardSafeContext safe) {
		Set<Integer> durations = new LinkedHashSet<>();
		for (CardEffectInput effect : safe.effects()) {
			if (effect.durationMonths() != null) {
				durations.add(effect.durationMonths());
			}
		}
		return durations;
	}

	private static boolean durationAllowed(String raw, Set<Integer> allowed) {
		BigDecimal value;
		try {
			value = new BigDecimal(raw.replace(",", ""));
		} catch (NumberFormatException e) {
			// 읽지 못한 표기를 통과시키지 않는다. 판정할 수 없으면 불일치다.
			return false;
		}
		// 적용 개월은 정수 계약이다. 소수가 나왔다면 모델이 만든 값이다.
		if (value.stripTrailingZeros().scale() > 0) {
			return false;
		}
		try {
			return allowed.contains(value.intValueExact());
		} catch (ArithmeticException e) {
			return false;
		}
	}

	private static boolean yearMonthAllowed(int[] pair, Set<YearMonth> allowed) {
		if (pair[1] < 1 || pair[1] > 12) {
			// 달이 아니다. 대조할 대상이 없으므로 불일치다.
			return false;
		}
		return allowed.contains(YearMonth.of(pair[0], pair[1]));
	}

	/**
	 * 연도 없는 월.
	 *
	 * <p>연도를 임의로 채우지 않는다. 허용 월 중 달이 같은 것이 하나라도 있으면 통과다 —
	 * 공용 {@code ExtractedDate} 가 연도 없는 표기를 월·일만 비교하는 선례와 같다.
	 */
	private static boolean bareMonthAllowed(String raw, Set<YearMonth> allowed) {
		int month;
		try {
			month = Integer.parseInt(raw);
		} catch (NumberFormatException e) {
			return false;
		}
		return allowed.stream().anyMatch(m -> m.getMonthValue() == month);
	}

	/** 스캔 결과. 뽑은 구간은 {@code rest} 에서 공백으로 덮여 있다. */
	private record Scan(String rest, List<String> values, List<int[]> pairs) {
	}

	/** 한 그룹 패턴을 뽑는다. */
	private static Scan collect(String sentence, Pattern pattern) {
		Matcher matcher = pattern.matcher(sentence);
		StringBuilder rest = new StringBuilder(sentence);
		List<String> values = new ArrayList<>();
		List<int[]> pairs = new ArrayList<>();

		while (matcher.find()) {
			if (matcher.groupCount() >= 2) {
				try {
					pairs.add(new int[] {
						Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2))});
				} catch (NumberFormatException e) {
					// 자릿수 초과 등. 판정할 수 없으므로 담지 않는다.
				}
			} else {
				values.add(matcher.group(1));
			}
			erase(rest, matcher.start(), matcher.end());
		}
		return new Scan(rest.toString(), values, pairs);
	}

	/** 뽑지 않고 지우기만 한다. */
	private static String erase(String sentence, Pattern pattern) {
		Matcher matcher = pattern.matcher(sentence);
		StringBuilder rest = new StringBuilder(sentence);
		while (matcher.find()) {
			erase(rest, matcher.start(), matcher.end());
		}
		return rest.toString();
	}

	/**
	 * 제목을 그대로 인용한 구간을 지운다.
	 *
	 * <p>카드 이름에 월이 들어 있으면("12월 프로모션") 그 글자가 모델의 주장으로 오인된다.
	 * 제목과 <b>글자 그대로 같은</b> 구간만 지운다.
	 *
	 * <p><b>제목이 기간 표기 그 자체면 지우지 않는다.</b> 제목은 공백만 아니면 되고 100자
	 * 이하면 되므로 {@code "3"} 이나 {@code "3개월"} 도 유효한 제목이다. 그런 제목을 지우면
	 * 문장의 모든 {@code 3} 이 사라져 <b>사용자가 제목 한 글자로 기간 대조를 꺼 버릴 수
	 * 있다.</b> 그 경우에는 인용과 주장을 구분할 방법이 없으므로 주장으로 본다 — fail-closed.
	 *
	 * <p>판정은 둘이다. 제목에 기간 표기가 하나도 없으면 지울 이유가 없다(지우면 해롭기만
	 * 하다). 기간 표기를 빼고 나서 아무것도 남지 않으면 제목이 곧 주장이다.
	 */
	private static String eraseTitle(String sentence, String title) {
		if (title == null || title.isBlank() || !titleIsQuotable(title)) {
			return sentence;
		}
		StringBuilder rest = new StringBuilder(sentence);
		int from = 0;
		while (true) {
			int at = rest.indexOf(title, from);
			if (at < 0) {
				return rest.toString();
			}
			erase(rest, at, at + title.length());
			from = at + title.length();
		}
	}

	/**
	 * 제목을 지워도 되는가.
	 *
	 * <p>기간 표기를 하나 이상 담고 있고, 그것을 빼고도 글자가 남아야 한다.
	 */
	private static boolean titleIsQuotable(String title) {
		String stripped = title;
		for (Pattern pattern : List.of(
				ISO_DATE, KOREAN_DATE, DURATION, YEAR_MONTH_ISO, YEAR_MONTH_KOREAN, BARE_MONTH)) {
			stripped = erase(stripped, pattern);
		}
		boolean hasPeriodToken = !stripped.equals(title);
		return hasPeriodToken && !stripped.isBlank();
	}

	/** 구간을 같은 길이의 공백으로 덮는다. 인덱스가 밀리지 않는다. */
	private static void erase(StringBuilder target, int start, int end) {
		for (int i = start; i < end; i++) {
			target.setCharAt(i, ' ');
		}
	}
}
