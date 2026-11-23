package com.ssafy.apseogage.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.TimeZone;
import org.junit.jupiter.api.Test;

/**
 * 타임존 고정이 실제로 걸려 있는지 확인한다.
 *
 * <p>운영 컨테이너는 TZ=Asia/Seoul 로 뜨고 CI 는 보통 UTC 다.
 * 루트 build.gradle 의 systemProperty 'user.timezone' 이 사라지면
 * 이 테스트가 CI 에서 먼저 깨져서 알려준다.
 *
 * <p>일 단위 잔액 계산(FR-SIM-004)과 Cash Gap 최초 발생일(FR-SIM-005)이
 * 하루 밀리는 것을 막기 위한 방어선이다.
 */
class TimeZoneConfigTest {

	@Test
	void jvmDefaultTimeZoneIsSeoul() {
		assertThat(TimeZone.getDefault().toZoneId())
				.isEqualTo(ZoneId.of("Asia/Seoul"));
	}

	@Test
	void currentOffsetIsPlusNine() {
		assertThat(OffsetDateTime.now().getOffset())
				.isEqualTo(ZoneOffset.ofHours(9));
	}
}
