package com.ssafy.apseogage.gateway.common.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.gateway.common.api.PublicId.Prefix;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * 공개 식별자 검증 (API 공통규약 §5).
 *
 * <p>내부 PK(BIGINT)를 밖에 노출하지 않기 위한 값이다.
 */
class PublicIdTest {

	@Test
	@DisplayName("접두어 + ULID 형식으로 만들어진다")
	void generatesPrefixedUlid() {
		PublicId id = PublicId.generate(Prefix.BUSINESS);

		assertThat(id.value()).startsWith("biz_");
		assertThat(id.value()).hasSize("biz_".length() + 26);
		assertThat(id.hasPrefix(Prefix.BUSINESS)).isTrue();
	}

	@ParameterizedTest
	@EnumSource(Prefix.class)
	@DisplayName("모든 접두어가 DDL 의 VARCHAR(40) 안에 들어간다")
	void allPrefixesFitInColumn(Prefix prefix) {
		assertThat(PublicId.generate(prefix).value().length())
				.as("컬럼을 넘으면 INSERT 가 실패한다")
				.isLessThanOrEqualTo(PublicId.MAX_LENGTH);
	}

	@Test
	@DisplayName("접두어가 서로 겹치지 않는다")
	void prefixesAreDistinct() {
		// 겹치면 startsWith 로 리소스를 구분할 수 없다.
		Set<String> seen = new HashSet<>();
		for (Prefix p : Prefix.values()) {
			assertThat(seen.add(p.value())).as("중복 접두어: %s", p.value()).isTrue();
		}
	}

	@Test
	@DisplayName("생성할 때마다 다른 값이 나온다")
	void generatesUniqueValues() {
		Set<String> ids = new HashSet<>();
		for (int i = 0; i < 1_000; i++) {
			ids.add(PublicId.generate(Prefix.SCENARIO).value());
		}
		assertThat(ids).hasSize(1_000);
	}

	@Test
	@DisplayName("ULID 앞부분은 생성 시각이라 시간순으로 뭉쳐 쌓인다")
	void ulidClustersByTime() throws InterruptedException {
		// 앞 10자가 밀리초 타임스탬프다. 그래서 나중에 만든 것이 사전순으로 뒤에 온다.
		// 인덱스가 시간순으로 뭉치므로 UUID v4 처럼 전 범위에 흩어지지 않는다.
		String prefix = Prefix.SCENARIO.value();
		String first = PublicId.generate(Prefix.SCENARIO).value().substring(prefix.length());

		Thread.sleep(2);

		String later = PublicId.generate(Prefix.SCENARIO).value().substring(prefix.length());

		assertThat(first.substring(0, 10))
				.as("타임스탬프 부분이 증가해야 한다")
				.isLessThan(later.substring(0, 10));
	}

	@Test
	@DisplayName("같은 밀리초 안에서는 순서를 보장하지 않는다 — 다음 ID 를 추측할 수 없다")
	void notMonotonicWithinMillisecond() {
		// 단조 증가 ULID 를 쓰면 연속 발급된 ID 가 +1 로 추측된다.
		// 내부 PK 를 숨긴 이유(순번 추측 방지)가 무색해지므로 난수 버전을 쓴다.
		String prefix = Prefix.SCENARIO.value();
		Set<String> randomParts = new HashSet<>();
		for (int i = 0; i < 100; i++) {
			randomParts.add(PublicId.generate(Prefix.SCENARIO)
					.value().substring(prefix.length() + 10));
		}

		assertThat(randomParts)
				.as("난수 부분이 매번 달라야 한다")
				.hasSize(100);
	}

	@Test
	@DisplayName("기대한 접두어가 아니면 거부한다 — DB 까지 가기 전에 막는다")
	void parseRejectsWrongPrefix() {
		String businessId = PublicId.generate(Prefix.BUSINESS).value();

		assertThatThrownBy(() -> PublicId.parse(Prefix.SCENARIO, businessId))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("scn_");
	}

	@Test
	@DisplayName("길이가 다르면 거부한다")
	void parseRejectsWrongLength() {
		assertThatThrownBy(() -> PublicId.parse(Prefix.BUSINESS, "biz_short"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("null 도 거부한다")
	void parseRejectsNull() {
		assertThatThrownBy(() -> PublicId.parse(Prefix.BUSINESS, null))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("정상 값은 통과한다")
	void parseAcceptsValid() {
		String raw = PublicId.generate(Prefix.SCENARIO).value();

		assertThat(PublicId.parse(Prefix.SCENARIO, raw).value()).isEqualTo(raw);
	}
}
