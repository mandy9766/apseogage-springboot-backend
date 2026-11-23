package com.ssafy.apseogage.financial.integration.infrastructure.ssafy;

import com.ssafy.apseogage.financial.integration.domain.SecretText;
import com.ssafy.apseogage.financial.integration.infrastructure.config.IntegrationProperties;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 공통 Header 에 넣을 기본 {@code userKey} 를 공급한다.
 *
 * <p>{@code userKey} 는 발급받아 보관하는 값이 아니라 {@code apiKey} + {@code userId} 로
 * 계정 API 에서 얻는 값이다 (§2.2). 그래서 두 경로를 지원한다.
 * <ol>
 *   <li>{@code SSAFY_FINANCE_USER_KEY} 가 채워져 있으면 그것을 쓴다 —
 *       호출 한 번을 아끼고, 이미 쓰던 키를 계속 쓰게 한다</li>
 *   <li>비어 있으면 {@code SSAFY_FINANCE_USER_ID} 로 조회·생성해 얻고 캐시한다</li>
 * </ol>
 *
 * <p><b>기동 시점에 부르지 않는다.</b> 첫 사용 시점에 한 번만 호출한다 —
 * 기동 중에 외부를 부르면 SSAFY 가 응답하지 않을 때 컨테이너가 아예 뜨지 않는다.
 *
 * <p>이 클래스는 <b>사용자 1명 전제</b>다. 실서비스에서는 사용자마다 {@code userKey} 가
 * 다르므로 이 자리를 사용자별 자격증명 저장소로 바꿔야 한다 — 어디에 둘지는
 * open-issues OI-005 의 결정 대상이다. 바뀌는 것은 이 클래스이고
 * {@code FinancialAccountPort} 시그니처는 바뀌지 않는다.
 */
public class SsafyUserKeyProvider implements Supplier<String> {

	private static final Logger log = LoggerFactory.getLogger(SsafyUserKeyProvider.class);

	private final IntegrationProperties.Ssafy config;
	private final SsafyMemberClient memberClient;
	private final AtomicReference<SecretText> cached = new AtomicReference<>();

	public SsafyUserKeyProvider(IntegrationProperties.Ssafy config, SsafyMemberClient memberClient) {
		this.config = config;
		this.memberClient = memberClient;
	}

	@Override
	public String get() {
		return userKey().reveal();
	}

	public SecretText userKey() {
		if (!config.userKey().isBlank()) {
			return SecretText.of(config.userKey());
		}
		SecretText existing = cached.get();
		if (existing != null) {
			return existing;
		}
		// 동시에 들어오면 두 번 호출될 수 있다. 계정 조회는 멱등이고 결과도 같아서
		// 락을 잡을 만한 이유가 없다 — 같은 값으로 덮어쓰면 된다.
		SecretText resolved = memberClient.issueOrFetchUserKey(config.userId());
		cached.compareAndSet(null, resolved);
		log.info("SSAFY userKey 를 계정 API 로 확보했다 (userId 기반, §2.2). "
				+ "값은 로그에 남기지 않는다. 반복 호출을 줄이려면 .env 의 SSAFY_FINANCE_USER_KEY 에 넣어 둔다");
		return cached.get();
	}

	/** 설정에 userKey 가 있어 계정 API 를 부를 필요가 없는가. 진단·PoC 기록용이다. */
	public boolean preconfigured() {
		return !config.userKey().isBlank();
	}
}
