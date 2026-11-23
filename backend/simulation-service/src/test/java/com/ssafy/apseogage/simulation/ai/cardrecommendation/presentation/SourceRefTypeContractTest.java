package com.ssafy.apseogage.simulation.ai.cardrecommendation.presentation;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.RecommendationSourceKeys;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.RecommendationBasis;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 공개 {@code sourceRefs[].type} 과 프론트 {@code SourceRefType} 의 대조.
 *
 * <p><b>왜 필요한가.</b> 출처에는 이름이 두 벌 있다 — AI 가 고르는 <b>내부 키</b>
 * ({@code PRESET} · {@code GENERAL_HYPOTHESIS} · {@code STORE_TWIN:<사실>})와
 * {@link SourceRefs#of} 가 내보내는 <b>공개 타입</b>({@code PRESET} · {@code STORE} ·
 * {@code GENERAL}). {@code PRESET} 만 겹쳐서 둘을 같은 것으로 착각하기 쉽다.
 *
 * <p>2026-09-16 리뷰가 그 혼동을 프론트 주석·픽스처에서 찾았다. 전달 로직은 정상이었지만
 * 화면이 출처별로 분기할 때 내부 키로 쓰면 <b>어느 갈래에도 걸리지 않는다</b> — 컴파일도
 * 기존 테스트도 그것을 잡지 못한다.
 *
 * <p>여기서는 <b>실제로 {@code of} 를 호출해</b> 나올 수 있는 타입을 모으고 프론트 union 과
 * 맞춘다. 소스를 파싱해 비교하는 것보다 정확하다 — 분기가 늘면 호출 결과가 먼저 달라진다.
 */
class SourceRefTypeContractTest {

	/** Gradle 테스트 작업 디렉터리는 모듈 루트다 ({@code backend/simulation-service}). */
	private static final Path FRONTEND_MODEL = Path.of(
		"..", "..", "frontend", "src", "features", "card-library", "recommendation.ts");

	private static final Pattern DECLARATION =
		Pattern.compile("export type SourceRefType\\s*=\\s*((?:\\s*\\|?\\s*'[A-Z_]+')+)");

	private static final Pattern MEMBER = Pattern.compile("'([A-Z_]+)'");

	private static final RecommendationBasis BASIS =
		new RecommendationBasis(14, Instant.parse("2026-09-08T01:00:00Z"));

	private static Set<String> frontendUnion() {
		String source;
		try {
			source = Files.readString(FRONTEND_MODEL, StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new UncheckedIOException(
				"프론트 SourceRefType 선언을 읽지 못했다: " + FRONTEND_MODEL.toAbsolutePath(), e);
		}

		Matcher declaration = DECLARATION.matcher(source);
		assertThat(declaration.find())
			.as("프론트 recommendation.ts 에서 SourceRefType 선언을 찾지 못했다 — 선언 모양이 "
				+ "바뀌었다면 이 테스트의 패턴도 함께 고쳐야 한다")
			.isTrue();

		Set<String> members = new LinkedHashSet<>();
		Matcher member = MEMBER.matcher(declaration.group(1));
		while (member.find()) {
			members.add(member.group(1));
		}
		return members;
	}

	/** {@code of} 가 실제로 내보내는 타입 전부. 분기가 늘면 여기부터 달라진다. */
	private static Set<String> publishedTypes() {
		Set<String> types = new LinkedHashSet<>();
		types.add(SourceRefs.of(RecommendationSourceKeys.PRESET, BASIS).type());
		types.add(SourceRefs.of(
			RecommendationSourceKeys.storeTwin("HAS_SETTLEMENT_FLOW"), BASIS).type());
		types.add(SourceRefs.of(RecommendationSourceKeys.GENERAL_HYPOTHESIS, BASIS).type());
		return types;
	}

	@Nested
	@DisplayName("공개 타입과 내부 키는 다른 것이다")
	class PublicVersusInternal {

		@Test
		@DisplayName("내부 키를 공개 타입으로 그대로 내보내지 않는다")
		void internalKeysAreTranslated() {
			assertThat(SourceRefs.of(RecommendationSourceKeys.GENERAL_HYPOTHESIS, BASIS).type())
				.as("일반 가설의 공개 타입은 내부 키(GENERAL_HYPOTHESIS)가 아니다")
				.isEqualTo("GENERAL");

			assertThat(SourceRefs.of(
					RecommendationSourceKeys.storeTwin("HAS_SETTLEMENT_FLOW"), BASIS).type())
				.as("매장 근거의 공개 타입에는 STORE_TWIN: 접두어가 없다")
				.isEqualTo("STORE");
		}

		@Test
		@DisplayName("매장 근거의 referenceId 는 접두어 없는 사실 키다")
		void storeReferenceIdDropsPrefix() {
			assertThat(SourceRefs.of(
					RecommendationSourceKeys.storeTwin("HAS_SETTLEMENT_FLOW"), BASIS).referenceId())
				.isEqualTo("HAS_SETTLEMENT_FLOW");
		}

		@Test
		@DisplayName("시점은 매장 근거에만 붙는다 — 일반 가설에 붙이면 관찰된 사실처럼 보인다")
		void onlyStoreCarriesAsOf() {
			assertThat(SourceRefs.of(RecommendationSourceKeys.PRESET, BASIS).asOf()).isNull();
			assertThat(SourceRefs.of(RecommendationSourceKeys.GENERAL_HYPOTHESIS, BASIS).asOf())
				.isNull();
			assertThat(SourceRefs.of(
					RecommendationSourceKeys.storeTwin("HAS_SETTLEMENT_FLOW"), BASIS).asOf())
				.isNotNull();
		}
	}

	@Test
	@DisplayName("내보내는 공개 타입이 프론트 SourceRefType 과 정확히 같다")
	void publishedTypesMatchFrontend() {
		assertThat(publishedTypes())
			.as("서버가 내보내는 타입과 화면이 분기하는 타입이 갈라지면, 분기가 어느 갈래에도 "
				+ "걸리지 않는다. 컴파일도 기존 테스트도 그것을 잡지 못한다.")
			.containsExactlyInAnyOrderElementsOf(frontendUnion());
	}

	@Test
	@DisplayName("프론트 선언을 실제로 읽어 왔다 — 빈 집합을 통과로 읽지 않는다")
	void frontendDeclarationIsActuallyParsed() {
		assertThat(frontendUnion())
			.as("파싱이 비면 위 대조가 공허하게 통과한다")
			.containsExactlyInAnyOrder("PRESET", "STORE", "GENERAL");
	}
}
