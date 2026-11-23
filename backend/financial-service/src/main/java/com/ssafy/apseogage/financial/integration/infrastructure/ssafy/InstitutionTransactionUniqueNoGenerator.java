package com.ssafy.apseogage.financial.integration.infrastructure.ssafy;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntSupplier;

/**
 * {@code institutionTransactionUniqueNo} 채번기 (SSAFY 금융망 API 개발 가이드 §2.3.1).
 *
 * <p>명세는 20자리를 요구하고 <b>매 요청 새 번호</b>여야 한다. 중복이면 {@code H1007} 로
 * 거절된다. 즉 <b>재시도할 때 같은 번호를 재사용할 수 없다.</b>
 *
 * <p>이 제약이 BE-005 멱등성 설계에 직접 영향을 준다 — "같은 요청을 다시 보낸다" 가
 * 제공자 쪽에서 성립하지 않으므로, 멱등성은 외부 요청 단위가 아니라 우리 쪽 정규화 단계
 * ({@code source_record.external_record_id} · {@code source_fingerprint})에서 잡아야 한다.
 *
 * <p>형식은 {@code YYYYMMDDHHMMSS}(14) + 6자리다. 명세가 허용하는 두 형태
 * ("YYYYMMDD + HHMMSS + 일련번호 6자리" 또는 "20자리 난수") 중 앞의 것을 따르되,
 * 뒤 6자리를 <b>순번이 아니라 난수</b>로 둔다. api/batch 두 배포 단위가 같은 초에 채번할 때
 * 순번은 서로를 모르지만 난수는 충돌 확률이 1e-6 이고, 충돌해도 H1007 로 드러나
 * 조용히 틀리지 않는다.
 */
public class InstitutionTransactionUniqueNoGenerator {

	private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
	private static final int SUFFIX_BOUND = 1_000_000;

	private final Clock clock;
	private final IntSupplier suffix;

	public InstitutionTransactionUniqueNoGenerator(Clock clock) {
		this(clock, () -> ThreadLocalRandom.current().nextInt(SUFFIX_BOUND));
	}

	/** 테스트가 같은 번호를 두 번 만들어 H1007 을 재현할 수 있게 열어 둔다. */
	public InstitutionTransactionUniqueNoGenerator(Clock clock, IntSupplier suffix) {
		this.clock = clock;
		this.suffix = suffix;
	}

	public String next() {
		String stamp = LocalDateTime.now(clock).format(TIMESTAMP);
		return stamp + "%06d".formatted(suffix.getAsInt() % SUFFIX_BOUND);
	}
}
