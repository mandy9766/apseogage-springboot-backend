package com.ssafy.apseogage.financial.integration;

/**
 * 실호출 PoC 를 <b>지금 돌려도 되는가</b>를 판정한다.
 *
 * <h2>왜 별도 클래스인가</h2>
 * 예전 판정 기준은 ".env 에 키가 있는가" 하나였다. 그런데 키는 <b>앱을 연동하려고</b>
 * 넣는 것이지 테스트를 돌리려고 넣는 것이 아니다. BE-004 담당자가 real 모드를 켜려고
 * 키를 채운 순간, {@code :financial-service:test} 를 돌리면 교육용 금융망에
 * 사용자·상품·계좌가 생성되고 입출금과 1원 인증이 실행됐다.
 *
 * <p><b>자격증명 존재를 실행 의사로 해석하지 않는다.</b> 실행하려면 두 가지가 모두
 * 있어야 한다 — 돌리겠다는 <b>명시적 의사</b>와, 돌릴 <b>수단</b>.
 *
 * <p>판정을 클래스로 빼 둔 이유는 진리표를 테스트로 고정하기 위해서다. 조건이
 * {@code assumeTrue} 안에 인라인으로 있으면 그 규칙 자체를 검증할 수 없다.
 *
 * <h2>방어선은 두 겹이다</h2>
 * <ol>
 *   <li>Gradle — 모든 {@code Test} 태스크가 {@code external-write} 태그를 기본 제외한다.
 *       그래서 {@code :financial-service:test} 로는 애초에 실행되지 않는다</li>
 *   <li>여기 — 태그 필터를 우회해 직접 실행하더라도 opt-in 프로퍼티가 없으면 건너뛴다</li>
 * </ol>
 * 한 겹이 뚫려도 다른 겹이 남는다.
 */
final class PoCExecutionPolicy {

	/** 이 값을 {@code true} 로 줘야 실행한다. {@code ./gradlew :financial-service:ssafyPoc} 가 붙여 준다. */
	static final String OPT_IN_PROPERTY = "ssafy.poc.enabled";

	/** JUnit 태그. Gradle 이 모든 일반 test 태스크에서 이 태그를 제외한다. */
	static final String EXTERNAL_WRITE_TAG = "external-write";

	private PoCExecutionPolicy() {
	}

	/**
	 * @param optIn 시스템 프로퍼티 값. 설정하지 않았으면 {@code null}
	 * @param hasCredentials 호출에 쓸 자격증명이 갖춰졌는가
	 */
	static boolean enabled(String optIn, boolean hasCredentials) {
		return "true".equalsIgnoreCase(optIn == null ? null : optIn.trim()) && hasCredentials;
	}

	static boolean enabled(boolean hasCredentials) {
		return enabled(System.getProperty(OPT_IN_PROPERTY), hasCredentials);
	}

	/** 건너뛸 때 보여 줄 이유. 무엇을 해야 돌릴 수 있는지까지 적는다. */
	static String skipReason(String optIn, boolean hasCredentials) {
		if (!"true".equalsIgnoreCase(optIn == null ? null : optIn.trim())) {
			return "실호출 PoC 는 기본으로 실행하지 않는다 — 교육용 금융망에 계좌·거래를 실제로 만든다. "
					+ "돌리려면 ./gradlew :financial-service:ssafyPoc 을 쓴다 "
					+ "(-D" + OPT_IN_PROPERTY + "=true 를 직접 줘도 된다)";
		}
		return "실호출 PoC 를 켰지만 자격증명이 없다 — 저장소 루트 .env 에 SSAFY_FINANCE_API_KEY 와, "
				+ "SSAFY_FINANCE_USER_ID 또는 SSAFY_FINANCE_USER_KEY 중 하나가 있어야 한다";
	}
}
