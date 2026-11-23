package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * DS-02·DS-04 신규 요청의 Redis 선점과 결과 캐시 (D-5).
 * 완료 응답의 정본은 {@link DataSourceReceipts}의 DB receipt이며 캐시 장애에도 재생한다.
 *
 * <h2>Redis 가 죽으면 신규 요청을 거부한다 (Q-4 = 가, 확정)</h2>
 * <b>통과시키지 않는다.</b> 계좌 경로는 {@code account_verification.used_at} 이 중복
 * 생성을 구조적으로 막지만, <b>{@code DS-02} + {@code LOAN} 에는 그 방어가 없다.</b>
 * {@code data_source_pos_identity_uq} 는 POS 전용이고
 * {@code loan_account_external_loan_uq} 는 {@code (data_source_id, ...)} 라
 * {@code data_source_id} 가 다르면 통과한다. 즉 멱등성이 사라지면
 * <b>대출 소스가 중복 생성되고 부채 합계가 조용히 2배</b>가 된다.
 *
 * <p>조용히 틀린 금액보다 정직한 실패가 낫다 — 이 저장소가 {@code ddl-auto: validate} 를
 * 고른 것과 같은 이유다.
 *
 * <p><b>SPOF 의 크기는 작다.</b> 막히는 것은 DS-02·DS-04 둘뿐이고
 * DS-01·DS-03·DS-05·DS-06 과 기존 기능(Twin·AI·거래)은 Redis 를 쓰지 않아 그대로 산다.
 *
 * <h2>기동 시점에 Redis 를 보지 않는다</h2>
 * 생성자에서도 {@code @PostConstruct} 에서도 연결을 확인하지 않는다. 확인하면 프런트
 * 작업만 하려는 팀원도 Redis 를 띄워야 앱이 뜬다.
 * {@code RedisOptionalBootTest} 가 이 성질을 고정한다.
 *
 * <h2>장애를 밖으로 흘리지 않는다</h2>
 * {@link DataAccessException} 을 여기서 전부 잡아 {@link ErrorCode#SERVICE_UNAVAILABLE}
 * 로 바꾼다. 호출자가 Redis 예외를 알 필요도, 각자 정책을 정할 필요도 없다 —
 * 정책이 두 곳에 있으면 언젠가 서로 달라진다.
 *
 * <p>{@code 503} 의 {@code Retry-After} 는 {@code GlobalExceptionHandler} 가
 * 상태 코드만 보고 붙인다. 여기서 헤더를 다루지 않는다.
 */
@Component
public class IdempotencyGuard {

	private static final Logger log = LoggerFactory.getLogger(IdempotencyGuard.class);

	/**
	 * 키 보관 기간.
	 *
	 * <p>24시간은 "사용자가 같은 화면에서 다시 누를 수 있는 시간" 을 넉넉히 덮는다.
	 * 무한이면 키가 쌓이기만 하고, 너무 짧으면 재시도가 새 자원을 만든다.
	 */
	private static final Duration TTL = Duration.ofHours(24);

	/** 자원이 아직 만들어지지 않았다는 표시. 선점만 해 둔 상태다. */
	private static final String IN_FLIGHT = "-";

	private final StringRedisTemplate redis;

	public IdempotencyGuard(StringRedisTemplate redis) {
		this.redis = redis;
	}

	/**
	 * 키를 선점한다.
	 *
	 * @return 우리가 선점했으면 {@link Optional#empty()}. 이미 완료된 요청이면 그 자원의 public id
	 * @throws BusinessException {@code 503} — Redis 를 쓸 수 없다 /
	 *         {@code 409} — 같은 키의 요청이 아직 처리 중이다
	 */
	public Optional<String> reserve(long businessId, String operation, String key) {
		String redisKey = key(businessId, operation, key);

		Boolean claimed = call(() -> redis.opsForValue().setIfAbsent(redisKey, IN_FLIGHT, TTL));
		if (Boolean.TRUE.equals(claimed)) {
			return Optional.empty();
		}

		String existing = call(() -> redis.opsForValue().get(redisKey));
		if (existing == null) {
			// 선점 실패 직후 TTL 로 사라졌다. 경합에서 진 것과 구분할 수 없으므로
			// 새로 만들지 않고 재시도를 안내한다 — 만들면 중복 자원이 생길 수 있다.
			throw inFlight();
		}
		if (IN_FLIGHT.equals(existing)) {
			// 먼저 온 요청이 아직 끝나지 않았다. 돌려줄 자원이 아직 없다.
			// ds.md 의 검증 항목이 "동일 멱등 결과 또는 409" 를 허용한다.
			throw inFlight();
		}
		return Optional.of(existing);
	}

	/** 자원을 만들었다. 이후 같은 키는 이 자원을 돌려받는다. */
	public void complete(long businessId, String operation, String key, String resourcePublicId) {
		// set 은 void 라 call 의 제네릭에 맞추려면 값을 하나 돌려줘야 한다.
		call(() -> {
			redis.opsForValue().set(key(businessId, operation, key), resourcePublicId, TTL);
			return Boolean.TRUE;
		});
	}

	/**
	 * 자원을 만들지 못했다. 선점을 풀어 같은 키로 다시 시도할 수 있게 한다.
	 *
	 * <p>풀지 않으면 실패한 요청의 키가 24시간 동안 살아 있어, 사용자가 원인을 고치고
	 * 다시 눌러도 {@code 409} 만 돌아온다.
	 *
	 * <p>여기서는 <b>예외를 던지지 않는다.</b> 이 메서드는 이미 실패한 요청을 정리하는
	 * 길목이고, 정리에 실패했다고 원래 실패를 Redis 오류로 바꿔 보고하면 원인이 가려진다.
	 */
	public void release(long businessId, String operation, String key) {
		try {
			redis.delete(key(businessId, operation, key));
		}
		catch (DataAccessException e) {
			// 키는 TTL 로 사라진다. 사용자는 그때까지 재시도하면 409 를 본다.
			log.warn("멱등 키 해제 실패 — TTL({}시간) 만료까지 남는다. operation={}",
					TTL.toHours(), operation);
		}
	}

	/**
	 * Redis 호출을 감싸 장애를 {@code 503} 으로 바꾼다.
	 *
	 * <p>{@link DataAccessException} 하나로 잡는다 — Spring 이 커넥션 실패·타임아웃·
	 * 직렬화 오류를 전부 이 계층으로 번역해 준다. 하위 타입을 나열하면 새 유형이
	 * 생겼을 때 조용히 {@code 500} 으로 샌다.
	 */
	private <T> T call(RedisCall<T> action) {
		try {
			return action.execute();
		}
		catch (DataAccessException e) {
			// 원인 예외를 메시지에 담지 않는다 — 호스트·포트가 응답에 드러난다.
			log.error("멱등성 저장소를 쓸 수 없어 요청을 거부한다 (Q-4 = 거부). cause={}",
					e.getClass().getSimpleName());
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE,
					"연결 요청을 처리할 수 없습니다. 잠시 후 다시 시도해 주세요.");
		}
	}

	/**
	 * 같은 키의 요청이 처리 중.
	 *
	 * <p>새 {@code ErrorCode} 를 만들지 않고 {@link ErrorCode#IDEMPOTENCY_KEY_REUSED} 를
	 * 쓴다 — 클라이언트가 분기할 뜻("이 키는 이미 쓰이고 있다")이 같기 때문이다.
	 * 다만 기본 문구("다른 내용을 보냈습니다")는 이 상황에 맞지 않아 메시지만 바꾼다.
	 */
	private static BusinessException inFlight() {
		return new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
				"같은 요청이 처리 중입니다. 잠시 후 결과를 확인해 주세요.");
	}

	/** 사업장을 키에 넣는다. 넣지 않으면 다른 사업장이 우연히 같은 UUID 를 써서 서로를 막는다. */
	private static String key(long businessId, String operation, String key) {
		return "idem:%s:%d:%s".formatted(operation, businessId, key);
	}

	@FunctionalInterface
	private interface RedisCall<T> {
		T execute();
	}
}
