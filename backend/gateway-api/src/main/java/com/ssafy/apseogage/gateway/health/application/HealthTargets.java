package com.ssafy.apseogage.gateway.health.application;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Health 를 확인할 하위 서비스의 **전체 Health URL**.
 *
 * <p>경로까지 설정에 둔다. Spring 서비스는 /actuator/health 지만
 * ai-service 는 FastAPI 라 /health 다. 코드가 경로를 조립하면 이 차이를 흡수하지 못한다.
 *
 * <p>호스트명을 코드에 박지 않는다. 컨테이너에서는 compose 서비스명(financial-service)이지만
 * 로컬 IDE 에서는 localhost 다. 프로파일별 yml 이 정한다.
 *
 * <p>ai-service 를 포함한다. AI 는 숫자를 계산하지 않지만(CLAUDE.md §7) 죽으면 설명 생성이
 * 실패하므로 배포 판정 대상이다.
 *
 * <p><b>고정 필드가 아니라 Map 이다.</b> v53 에서 대상이 4개(financial/simulation/notification/ai)
 * 에서 6개 이상으로 늘었고 앞으로도 늘어난다. 필드로 두면 대상 추가마다 getter/setter 한 쌍과
 * {@code asMap()} 을 함께 고쳐야 하고, 빠뜨리면 조용히 검사에서 누락된다.
 * 이제 yml 만 고치면 된다.
 *
 * <h2>optional — 선택 실행 대상</h2>
 *
 * <p>Simulation Server B 는 {@code --profile scale} 로만 뜬다 (부하 검증·시연 시).
 * 평시에 꺼져 있는 것이 <b>정상</b>이므로 이것 때문에 전체 DOWN 이 되면
 * {@code infra/deploy.sh} 가 정상 배포를 자동 롤백한다.
 *
 * <p>optional 대상은 <b>측정해서 보고하지만 status 판정에는 넣지 않는다.</b>
 * 꺼져 있는지 모르게 감추는 것이 아니라, 응답에 DOWN 으로 남기고 배포만 통과시킨다.
 */
@ConfigurationProperties(prefix = "apseogage.health")
public class HealthTargets {

	/** 대상명 → 전체 Health URL. 값이 비면 그 대상은 건너뛴다 (테스트에서 전부 비운다). */
	private Map<String, String> targets = new LinkedHashMap<>();

	/** status 판정에서 제외할 대상명. 측정·보고는 한다. */
	private Set<String> optional = new LinkedHashSet<>();

	/**
	 * 순서 고정 — 응답 키 순서가 흔들리면 로그 비교가 어렵다.
	 *
	 * <p>yml 선언 순서에 의존하지 않고 <b>대상명 사전순</b>으로 고정한다.
	 * {@code @ConfigurationProperties} 의 Map 바인딩이 선언 순서를 보존한다는 보장은 없다.
	 * 사전순은 어떤 바인딩 구현에서도 같은 결과를 준다.
	 *
	 * <p>값이 빈 대상은 제외한다 — 빈 URL 을 probe 하면 타임아웃만큼 느려지고 항상 DOWN 이다.
	 */
	public Map<String, String> asMap() {
		Map<String, String> sorted = new TreeMap<>();
		targets.forEach((name, url) -> {
			if (url != null && !url.isBlank()) {
				sorted.put(name, url);
			}
		});
		return sorted;
	}

	/** 이 대상이 DOWN 이어도 전체 status 를 DOWN 으로 만들지 않는가. */
	public boolean isOptional(String name) {
		return optional.contains(name);
	}

	public Map<String, String> getTargets() {
		return targets;
	}

	public void setTargets(Map<String, String> targets) {
		this.targets = targets;
	}

	public Set<String> getOptional() {
		return optional;
	}

	public void setOptional(Set<String> optional) {
		this.optional = optional;
	}
}
