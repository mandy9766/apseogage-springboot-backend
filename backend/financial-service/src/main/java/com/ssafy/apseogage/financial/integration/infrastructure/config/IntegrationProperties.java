package com.ssafy.apseogage.financial.integration.infrastructure.config;

import com.ssafy.apseogage.financial.integration.domain.AdapterMode;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 외부 연동 설정. {@code .env} → compose {@code environment} → 여기로 온다.
 *
 * <p>기존 {@code ADAPTER_FINANCIAL} / {@code ADAPTER_POS} / {@code ADAPTER_SETTLEMENT}
 * 스위치를 그대로 쓴다. 새 전환 체계를 만들지 않는다.
 *
 * <p>중첩 record 는 <b>전부 null 을 허용하지 않는다.</b> 설정이 한 줄도 없으면 Spring 이
 * 중첩 record 를 null 로 바인딩하는데, 그 상태로 Adapter 생성자까지 흘러가면
 * "설정을 빠뜨렸다" 가 {@code NullPointerException} 으로 나타난다. 어떤 환경변수가
 * 비어 있는지 알려주는 메시지가 훨씬 낫기 때문에 여기서 기본값으로 메운다.
 */
@ConfigurationProperties(prefix = "apseogage.integration")
public record IntegrationProperties(
		String accountTokenSecret,
		String seedDirectory,
		String seedVersion,
		Financial financial,
		Pos pos,
		Settlement settlement) {

	public IntegrationProperties {
		accountTokenSecret = accountTokenSecret == null ? "" : accountTokenSecret;
		// 비어 있으면 빌드가 복사해 둔 classpath 픽스처를 읽는다 (SeedFixtureLoader).
		seedDirectory = seedDirectory == null ? "" : seedDirectory;
		seedVersion = seedVersion == null ? "1.0.0" : seedVersion;
		if (!seedVersion.matches("[0-9]+\\.[0-9]+\\.[0-9]+")) {
			throw new IllegalArgumentException("SEED_VERSION must be an explicit numeric version, e.g. 1.1.0");
		}
		financial = financial == null ? Financial.defaults() : financial;
		pos = pos == null ? Pos.defaults() : pos;
		settlement = settlement == null ? Settlement.defaults() : settlement;
	}

	public record Financial(AdapterMode adapter, Ssafy ssafy) {

		public Financial {
			adapter = adapter == null ? AdapterMode.MOCK : adapter;
			ssafy = ssafy == null ? Ssafy.defaults() : ssafy;
		}

		static Financial defaults() {
			return new Financial(AdapterMode.MOCK, Ssafy.defaults());
		}
	}

	public record Pos(AdapterMode adapter, TossPlace tossPlace) {

		public Pos {
			adapter = adapter == null ? AdapterMode.MOCK : adapter;
			tossPlace = tossPlace == null ? TossPlace.defaults() : tossPlace;
		}

		static Pos defaults() {
			return new Pos(AdapterMode.MOCK, TossPlace.defaults());
		}
	}

	/**
	 * @param profiles 정산 엑셀 헤더 대응표. <b>기본값은 비어 있다</b> —
	 *                 실제 샘플을 확보하기 전에 열 이름을 추측해 넣지 않는다 (OI-002, OI-003)
	 */
	public record Settlement(AdapterMode adapter, List<SettlementColumnProfile> profiles) {

		public Settlement {
			adapter = adapter == null ? AdapterMode.MOCK : adapter;
			profiles = profiles == null ? List.of() : List.copyOf(profiles);
		}

		static Settlement defaults() {
			return new Settlement(AdapterMode.MOCK, List.of());
		}
	}

	/**
	 * SSAFY 교육용 금융망 API.
	 *
	 * @param baseUrl {@code /edu} 를 <b>포함하지 않는다</b>. 계정 API 는 {@code /member},
	 *                업무 API 는 {@code /edu/**}, 일괄 API 는 {@code /bulk/**} 라 접두사가 공통이 아니다
	 * @param apiKey 앱 관리자 발급. 앱 전체가 공유한다
	 * @param userKey PoC 사용자 1명분. 다중 사용자 단계에서는 credential_ref 로 옮긴다 (OI-005)
	 * @param authText 1원 입금 거래내역에 찍히는 기업명. 20자 이하 (§2.9.1).
	 *                 <b>운영 중에 바꾸지 않는다</b> — 진행 중이던 PENDING 검증이 전부
	 *                 검증 불가가 된다. 근거는 {@code OwnershipAuthText}
	 * @param institutionCode 명세가 {@code 00100} 으로 고정 (§2.3.1)
	 * @param fintechAppNo 명세가 {@code 001} 로 고정 (§2.3.1)
	 */
	public record Ssafy(
			String baseUrl,
			String apiKey,
			String userKey,
			String userId,
			String authText,
			String institutionCode,
			String fintechAppNo,
			Duration connectTimeout,
			Duration readTimeout) {

		public Ssafy {
			baseUrl = baseUrl == null ? "" : baseUrl;
			apiKey = apiKey == null ? "" : apiKey;
			userKey = userKey == null ? "" : userKey;
			userId = userId == null ? "" : userId;
			// 비밀이 아니라 표시명이다. 비어 있어도 기동을 막지 않고 기본값을 준다 —
			// mock 시연 환경까지 .env 를 채우게 만들 이유가 없다.
			authText = authText == null || authText.isBlank() ? "앞서가게" : authText;
			institutionCode = institutionCode == null ? "00100" : institutionCode;
			fintechAppNo = fintechAppNo == null ? "001" : fintechAppNo;
			connectTimeout = connectTimeout == null ? Duration.ofSeconds(5) : connectTimeout;
			// 거래내역 조회에 페이징 파라미터가 없다 — 12개월을 한 번에 받아야 한다.
			readTimeout = readTimeout == null ? Duration.ofSeconds(60) : readTimeout;
		}

		static Ssafy defaults() {
			return new Ssafy(null, null, null, null, null, null, null, null, null);
		}
	}

	/** 2026-09-08 기준 접근 수단 미확보 (OI-001). 값이 비어 있어도 mock 모드면 문제없다. */
	public record TossPlace(String baseUrl, String clientId, String clientSecret) {

		public TossPlace {
			baseUrl = baseUrl == null ? "" : baseUrl;
			clientId = clientId == null ? "" : clientId;
			clientSecret = clientSecret == null ? "" : clientSecret;
		}

		static TossPlace defaults() {
			return new TossPlace(null, null, null);
		}
	}
}
