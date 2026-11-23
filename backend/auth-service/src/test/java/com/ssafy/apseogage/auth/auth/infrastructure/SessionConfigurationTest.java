package com.ssafy.apseogage.auth.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.auth.auth.domain.RefreshToken;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 설정이 잘못된 채로 뜨면 세션 수명이 조용히 어긋나므로 기동에서 막는다. */
class SessionConfigurationTest {

	private final SessionConfiguration configuration = new SessionConfiguration();

	@Test
	@DisplayName("설정된 Refresh Token 수명을 그대로 등록한다")
	void bindsConfiguredTtl() {
		Duration configured = Duration.ofDays(14);

		assertThat(configuration.refreshTokenTtl(new SessionProperties(configured)).value())
				.isEqualTo(configured)
				.isEqualTo(RefreshToken.DEFAULT_TIME_TO_LIVE);
	}

	@Test
	@DisplayName("수명이 없거나 0 이하면 Bean 생성을 거부한다")
	void rejectsMissingOrNonPositiveTtl() {
		for (Duration invalid : new Duration[] {null, Duration.ZERO, Duration.ofSeconds(-1)}) {
			assertThatThrownBy(() -> configuration.refreshTokenTtl(new SessionProperties(invalid)))
					.isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("JWT_REFRESH_TTL_SECONDS");
		}
	}

	@Test
	@DisplayName("운영 기본값 1209600초는 14일이다")
	void defaultMatchesContract() {
		assertThat(Duration.ofSeconds(1_209_600)).isEqualTo(RefreshToken.DEFAULT_TIME_TO_LIVE);
	}
}
