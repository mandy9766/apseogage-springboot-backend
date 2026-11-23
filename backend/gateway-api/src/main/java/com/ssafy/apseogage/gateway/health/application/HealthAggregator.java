package com.ssafy.apseogage.gateway.health.application;

import com.ssafy.apseogage.gateway.health.domain.ServiceHealth;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.stereotype.Service;

/**
 * Gateway 가 하위 서비스 상태를 종합한다 (아키텍처 v53 — Gateway 는 단일 창구, 가이드 §7-2).
 *
 * <p>배포 판정이 이 결과를 쓴다. {@code infra/deploy.sh} 가
 * {@code /internal/health} 를 호출해 {@code "status":"UP"} 이 아니면 자동 롤백한다.
 * 그래서 판정 규칙이 느슨하면 깨진 배포가 통과하고, 과하면 정상 배포가 롤백된다.
 *
 * <p><b>규칙: 필수 대상이 하나라도 DOWN 이면 전체 DOWN.</b> 부분 정상을 UP 으로 보고하지 않는다.
 *
 * <p>예외는 {@code apseogage.health.optional} 에 등록된 <b>선택 실행 대상</b>이다
 * (Simulation Server B — {@code --profile scale} 로만 뜬다). 평시에 꺼져 있는 것이 정상이라
 * status 판정에서 빼되, <b>응답에는 DOWN 으로 그대로 남긴다</b> — 감추면 실제 장애를 놓친다.
 */
@Service
public class HealthAggregator {

	private final HealthProbe probe;
	private final HealthTargets targets;

	public HealthAggregator(HealthProbe probe, HealthTargets targets) {
		this.probe = probe;
		this.targets = targets;
	}

	/**
	 * @return 가이드 §7-2 형식. {@code {"status":"UP","ai":"UP","auth":"UP",...}}
	 */
	public Map<String, String> aggregate() {
		Map<String, String> urls = targets.asMap();

		// 병렬로 측정한다. 순차로 돌리면 대상 수 × 타임아웃(3s)이 그대로 응답 시간이 된다.
		//
		// v53 에서 대상이 4개 -> 7개로 늘었고, deploy.sh 는 이 엔드포인트를
		// `curl --max-time 10` 으로 부른다. 순차라면 최악 21초라서 **느린 서비스 하나만
		// 있어도 배포 판정이 무조건 타임아웃**한다. 병렬이면 대상 수와 무관하게 ~3초다.
		//
		// Virtual Thread 를 쓴다. 전부 네트워크 대기라 캐리어 스레드를 잡지 않고,
		// 풀 크기를 대상 수에 맞춰 관리할 필요가 없다.
		Map<String, ServiceHealth> measured = new ConcurrentHashMap<>();
		try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
			urls.forEach((name, url) ->
					pool.submit(() -> measured.put(name, probe.probe(name, url))));
		}
		// try-with-resources 가 close() 에서 전부 끝날 때까지 기다린다 (ExecutorService 는
		// AutoCloseable 이며 close() 가 shutdown + awaitTermination 이다).

		// 응답 키 순서를 고정한다. 순서가 흔들리면 로그 비교가 어렵다.
		// urls 가 대상명 사전순이므로 그 순서로 다시 담는다 — ConcurrentHashMap 의
		// 순회 순서는 보장되지 않으므로 여기서 순서를 되찾아야 한다.
		Map<String, String> result = new LinkedHashMap<>();
		boolean requiredAllUp = true;

		for (String name : urls.keySet()) {
			ServiceHealth health = measured.getOrDefault(name, ServiceHealth.DOWN);
			result.put(name, health.name());

			// optional 은 보고하되 판정에서 뺀다.
			if (health != ServiceHealth.UP && !targets.isOptional(name)) {
				requiredAllUp = false;
			}
		}

		// status 를 맨 앞에 둔다. 사람이 먼저 보는 값이다.
		Map<String, String> ordered = new LinkedHashMap<>();
		ordered.put("status", requiredAllUp ? ServiceHealth.UP.name() : ServiceHealth.DOWN.name());
		ordered.putAll(result);
		return ordered;
	}
}
