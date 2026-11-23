package com.ssafy.apseogage.financial.integration.infrastructure.ssafy;

import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import com.ssafy.apseogage.financial.integration.infrastructure.config.IntegrationProperties;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Body 안 {@code "Header"} 키를 만든다 (SSAFY 금융망 API 개발 가이드 §2.3.1).
 *
 * <p>HTTP Header 가 아니다 — 인증 정보가 요청 <b>본문</b>에 들어간다. 그래서 요청 본문을
 * 그대로 로그·덤프에 남기면 apiKey 와 userKey 가 샌다. 덤프는 반드시
 * {@code PoCDumpWriter} 를 거친다.
 *
 * <p>{@code userKey} 의 출처는 두 곳이다.
 * <ol>
 *   <li>호출자가 넘긴 {@link ProviderCredential} — 사용자별 키가 있을 때</li>
 *   <li>{@code defaultUserKey} 공급자 — 없을 때. {@link SsafyUserKeyProvider} 가
 *       설정값을 쓰거나 계정 API(§2.2)로 얻어 온다</li>
 * </ol>
 * 설정값을 직접 읽지 않는 이유는, {@code userKey} 가 <b>발급받아 보관하는 값이 아니라
 * {@code apiKey} + {@code userId} 로 얻는 값</b>이어서다. 설정에 없을 수도 있는 값을
 * 여기서 직접 읽으면 그 경로가 막힌다.
 *
 * <p>{@code transmissionTime} 은 서버 시각 기준 ±5분이어야 한다. 컨테이너 TZ 가
 * {@code Asia/Seoul} 이고 호스트 시계가 NTP 동기화되어 있다는 전제다 (open-issues OI-007).
 */
public class SsafyHeaderFactory {

	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HHmmss");

	private final IntegrationProperties.Ssafy config;
	private final InstitutionTransactionUniqueNoGenerator uniqueNo;
	private final Clock clock;
	private final Supplier<String> defaultUserKey;

	public SsafyHeaderFactory(IntegrationProperties.Ssafy config,
			InstitutionTransactionUniqueNoGenerator uniqueNo, Clock clock, Supplier<String> defaultUserKey) {
		this.config = config;
		this.uniqueNo = uniqueNo;
		this.clock = clock;
		this.defaultUserKey = defaultUserKey;
	}

	/**
	 * @param apiName 호출 URI 의 마지막 path 명. {@code apiServiceCode} 도 같은 값이다
	 * @param credential 사용자 키. 비어 있으면 {@code defaultUserKey} 를 쓴다
	 */
	public Map<String, String> create(String apiName, ProviderCredential credential) {
		return create(apiName, credential, uniqueNo.next());
	}

	/** H1007 재현 테스트가 같은 번호를 두 번 보낼 수 있게 열어 둔다. */
	public Map<String, String> create(String apiName, ProviderCredential credential, String transactionUniqueNo) {
		LocalDateTime now = LocalDateTime.now(clock);
		String userKey = credential == null || credential.userKey().isBlank()
				? defaultUserKey.get()
				: credential.userKey().reveal();

		Map<String, String> header = new LinkedHashMap<>();
		header.put("apiName", apiName);
		header.put("transmissionDate", now.format(DATE));
		header.put("transmissionTime", now.format(TIME));
		header.put("institutionCode", config.institutionCode());
		header.put("fintechAppNo", config.fintechAppNo());
		header.put("apiServiceCode", apiName);
		header.put("institutionTransactionUniqueNo", transactionUniqueNo);
		header.put("apiKey", config.apiKey());
		header.put("userKey", userKey);
		return header;
	}

	/**
	 * {@code userKey} 를 뺀 Header. 상품 등록(§2.4.1)처럼 명세가 "userKey 제외" 라고 적은
	 * 관리자 API 에 쓴다.
	 *
	 * <p>{@code userKey} 를 넣지 않으므로 {@code defaultUserKey} 를 부르지 않는다 —
	 * 관리자 API 를 쓰려고 계정 API 를 먼저 호출하게 되면 순서가 뒤집힌다.
	 */
	public Map<String, String> createWithoutUserKey(String apiName) {
		LocalDateTime now = LocalDateTime.now(clock);

		Map<String, String> header = new LinkedHashMap<>();
		header.put("apiName", apiName);
		header.put("transmissionDate", now.format(DATE));
		header.put("transmissionTime", now.format(TIME));
		header.put("institutionCode", config.institutionCode());
		header.put("fintechAppNo", config.fintechAppNo());
		header.put("apiServiceCode", apiName);
		header.put("institutionTransactionUniqueNo", uniqueNo.next());
		header.put("apiKey", config.apiKey());
		return header;
	}
}
