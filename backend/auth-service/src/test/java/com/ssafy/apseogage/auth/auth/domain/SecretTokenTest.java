package com.ssafy.apseogage.auth.auth.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** NFR-008: Token 원문은 저장·로그하지 않고 Hash 만 남긴다. */
class SecretTokenTest {

	@Test
	@DisplayName("Hash는 원문을 담지 않고 원문으로 되돌릴 수 없다")
	void hashDoesNotCarryRawValue() {
		SecretToken token = SecretToken.generate();

		assertThat(token.hash())
				.isNotEqualTo(token.raw())
				.doesNotContain(token.raw());
		assertThat(token.raw()).doesNotContain(token.hash());
	}

	@Test
	@DisplayName("같은 원문은 같은 Hash가 되어 UNIQUE 조회에 쓸 수 있다")
	void hashIsDeterministic() {
		SecretToken token = SecretToken.generate();

		assertThat(SecretToken.hashOf(token.raw())).isEqualTo(token.hash());
	}

	@Test
	@DisplayName("발급마다 다른 원문이 나온다")
	void generatesDistinctTokens() {
		int count = 500;

		long distinct = IntStream.range(0, count)
				.mapToObj(index -> SecretToken.generate().raw())
				.collect(Collectors.toSet())
				.size();

		assertThat(distinct).isEqualTo(count);
	}

	@Test
	@DisplayName("Hash는 VARCHAR(255)에 들어가고 원문은 링크에 넣을 수 있는 문자만 쓴다")
	void fitsColumnAndUrl() {
		SecretToken token = SecretToken.generate();

		assertThat(token.hash()).hasSizeLessThanOrEqualTo(255);
		assertThat(token.raw()).matches("[A-Za-z0-9_-]+");
	}

	@Test
	@DisplayName("다른 Hash는 매칭되지 않고 null도 매칭되지 않는다")
	void matchesOnlyIdenticalHashes() {
		SecretToken token = SecretToken.generate();

		assertThat(SecretToken.matches(token.hash(), token.hash())).isTrue();
		assertThat(SecretToken.matches(token.hash(), SecretToken.generate().hash())).isFalse();
		assertThat(SecretToken.matches(token.hash(), null)).isFalse();
		assertThat(SecretToken.matches(null, token.hash())).isFalse();
	}

	@Test
	@DisplayName("null 원문도 예외 없이 매칭되지 않는 Hash가 된다")
	void hashOfNullIsSafe() {
		assertThat(SecretToken.hashOf(null))
				.isNotNull()
				.isEqualTo(SecretToken.hashOf(""));
	}

	@Test
	@DisplayName("toString에 원문과 Hash가 드러나지 않는다")
	void toStringMasksSecrets() {
		SecretToken token = SecretToken.generate();

		assertThat(token.toString())
				.doesNotContain(token.raw())
				.doesNotContain(token.hash())
				.contains("***");
	}
}
