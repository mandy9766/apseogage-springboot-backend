package com.ssafy.apseogage.simulation.ai.toolgateway.application;

import java.time.Duration;

/**
 * Tool 실행의 자원 상한.
 *
 * <p><b>왜 엔진과 나누는가.</b> Simulation Engine 은 CPU 바운드이고
 * {@code NFR-013}(1,000개 후보 10초)을 지켜야 한다. Tool 조회는 I/O 바운드이고
 * 외부 응답을 기다린다. 같은 스레드풀에 두면 AI 질문이 몰릴 때 엔진이 굶는다.
 *
 * <p>환경변수로 빼지 않았다. 값을 바꿔야 할 근거가 아직 없고, 지금 빼면
 * {@code .env.example} 과 배포 문서에 쓰이지 않는 변수가 늘어난다 (CLAUDE.md §8).
 * 실측 후 조정이 필요해지면 그때 외부화한다.
 *
 * @param maxConcurrency 동시에 실행할 Tool 수
 * @param queueCapacity  대기 큐 크기. 넘치면 즉시 거절해 무한 대기를 막는다
 * @param perToolTimeout Tool 하나의 응답 대기 상한
 */
public record ToolExecutionPolicy(int maxConcurrency, int queueCapacity,
		Duration perToolTimeout) {

	public ToolExecutionPolicy {
		if (maxConcurrency <= 0 || queueCapacity <= 0) {
			throw new IllegalArgumentException("상한은 양수다");
		}
		if (perToolTimeout == null || perToolTimeout.isZero() || perToolTimeout.isNegative()) {
			throw new IllegalArgumentException("Timeout 은 양수다");
		}
	}

	/**
	 * 기본값.
	 *
	 * <p>한 질문이 쓰는 Tool 이 보통 1~3개이므로 동시 4면 질문 하나를 병렬로 처리하기에
	 * 충분하다. Timeout 5초는 Nginx 의 {@code proxy_read_timeout 60s} 안에서
	 * Tool 여러 개와 LLM 호출까지 끝나야 한다는 제약에서 나왔다.
	 */
	public static ToolExecutionPolicy defaults() {
		return new ToolExecutionPolicy(4, 32, Duration.ofSeconds(5));
	}
}
