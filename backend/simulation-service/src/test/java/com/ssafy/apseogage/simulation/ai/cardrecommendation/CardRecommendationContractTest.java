package com.ssafy.apseogage.simulation.ai.cardrecommendation;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.SupportedEffectType;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code CARD-10} 이 추천할 수 있는 효과 유형과 프론트 {@code EffectType} 의 대조.
 *
 * <p><b>왜 필요한가.</b> 추천 결과는 사용자가 고르면 <b>효과 입력 폼으로 이어진다.</b>
 * 서버가 프론트에 없는 유형을 추천하면 열 폼이 없고, 프론트에만 있는 유형은 추천에서
 * 영원히 빠진다. 둘 중 어느 쪽도 실행 시점까지 드러나지 않는다 — 컴파일도 기존 테스트도
 * 통과한다.
 *
 * <p>{@link SupportedEffectType} 의 Javadoc 이 <i>"갈라지면
 * {@code CardRecommendationContractTest} 가 잡는다"</i> 고 적은 자리가 여기다.
 *
 * <p><b>이 테스트는 계약을 좁히지 않는다.</b> 효과 공통 계약
 * ({@code docs/api-spec/card-effect.md})은 <i>"…등 프리셋 Schema의 유형"</i> 으로 열려
 * 있다. 여기서 고정하는 것은 <b>이 구현과 화면이 같은 범위를 보는가</b> 하나뿐이고,
 * 유형을 늘릴 때는 양쪽을 함께 늘리라는 요구다.
 */
class CardRecommendationContractTest {

	/** Gradle 테스트 작업 디렉터리는 모듈 루트다 ({@code backend/simulation-service}). */
	private static final Path FRONTEND_MODEL = Path.of(
		"..", "..", "frontend", "src", "entities", "scenario-card", "model.ts");

	/**
	 * {@code export type EffectType =} 뒤의 유니온 멤버.
	 *
	 * <p>선언부터 {@code |} 로 시작하지 않는 첫 줄까지를 본문으로 삼는다 — 뒤따르는
	 * {@code ValueUnit} 같은 다른 유니온을 함께 빨아들이지 않기 위해서다.
	 */
	private static final Pattern DECLARATION =
		Pattern.compile("export type EffectType\\s*=\\s*((?:\\s*\\|\\s*'[A-Z_]+')+)");

	private static final Pattern MEMBER = Pattern.compile("'([A-Z_]+)'");

	private static String frontendSource() {
		try {
			return Files.readString(FRONTEND_MODEL, StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new UncheckedIOException(
				"프론트 EffectType 선언을 읽지 못했다: " + FRONTEND_MODEL.toAbsolutePath(), e);
		}
	}

	private static Set<String> frontendEffectTypes() {
		Matcher declaration = DECLARATION.matcher(frontendSource());
		assertThat(declaration.find())
			.as("프론트 model.ts 에서 EffectType 선언을 찾지 못했다 — 선언 모양이 바뀌었다면 "
				+ "이 테스트의 패턴도 함께 고쳐야 한다")
			.isTrue();

		Set<String> members = new LinkedHashSet<>();
		Matcher member = MEMBER.matcher(declaration.group(1));
		while (member.find()) {
			members.add(member.group(1));
		}
		return members;
	}

	@Test
	@DisplayName("추천할 수 있는 효과 유형이 프론트 EffectType 과 정확히 같다")
	void supportedTypesMatchFrontend() {
		Set<String> frontend = frontendEffectTypes();
		Set<String> backend = SupportedEffectType.all();

		assertThat(backend)
			.as("서버가 프론트에 없는 유형을 추천하면 사용자가 골라도 열 효과 폼이 없다")
			.containsExactlyInAnyOrderElementsOf(frontend);
	}

	@Test
	@DisplayName("프론트 선언을 실제로 읽어 왔다 — 빈 집합을 통과로 읽지 않는다")
	void frontendDeclarationIsActuallyParsed() {
		assertThat(frontendEffectTypes())
			.as("파싱이 비면 위 대조가 공허하게 통과한다")
			.isNotEmpty()
			.contains("ONE_TIME_EXPENSE");
	}

	@Test
	@DisplayName("비율 분모를 갖는 유형은 비율 효과뿐이다")
	void onlyRateTypesNeedBasis() {
		for (String effectType : SupportedEffectType.all()) {
			boolean isRate = effectType.endsWith("_RATE_CHANGE");

			assertThat(SupportedEffectType.needsRateBasis(effectType))
				.as("%s 의 분모 필요 여부", effectType)
				.isEqualTo(isRate);
		}
	}

	@Test
	@DisplayName("모르는 유형과 null 은 지원하지 않는다")
	void unknownTypesAreNotSupported() {
		assertThat(SupportedEffectType.supports(null)).isFalse();
		assertThat(SupportedEffectType.supports("")).isFalse();
		assertThat(SupportedEffectType.supports("LOAN_DRAWDOWN")).isFalse();
		assertThat(SupportedEffectType.needsRateBasis(null)).isFalse();
	}
}
