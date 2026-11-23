package com.ssafy.apseogage.simulation.ai.toolgateway.application;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityReason;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ReadOnlyTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.SanitizedToolCall;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCallRequest;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolOutcome;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/**
 * Tool Gateway 의 실행 지점. Guard 를 통과한 호출만 실행한다.
 *
 * <p>순서가 의미를 갖는다.
 *
 * <pre>
 * 1. OwnershipGuard   LLM 이 준 범위를 버린다        ← 값을 신뢰하지 않는다
 * 2. ToolCallValidator 파라미터 형태를 검증한다        ← 거절 (BusinessException)
 * 3. BasisGuard        기준 버전 일치를 확인한다        ← 거절 (VERSION_CONFLICT)
 * 4. CapabilityGate    쓸 수 있는 기능인지 본다        ← 비가용 결과 (오류 아님)
 * 5. ToolRegistry      구현체를 찾는다                 ← 없으면 미연동 결과
 * 6. 실행               전용 풀 · Timeout · 격리
 * </pre>
 *
 * <p><b>검증을 전부 먼저 한다.</b> 3개 Tool 중 하나의 파라미터가 틀렸는데 나머지를
 * 먼저 실행하면, 거절된 요청 때문에 재생성할 때 이미 실행한 조회가 낭비된다.
 * 형태 검증은 조회 없이 되므로 먼저 몰아서 한다.
 *
 * <p><b>실행은 격리한다.</b> 검증을 통과한 뒤의 실패는 결과의 일부다.
 * AI-11 계약 — "외부 상권 Tool 만 실패하고 내 가게·계획 근거로 답할 수 있으면
 * Job 을 실패시키지 않고 {@code warnings} 에 기록한다."
 */
@Component
public class ToolExecutor {

	private final OwnershipGuard ownershipGuard;
	private final ToolCallValidator validator;
	private final BasisGuard basisGuard;
	private final CapabilityGate capabilityGate;
	private final ToolRegistry registry;
	private final ToolAuditLogger audit;
	private final ToolExecutionPolicy policy;
	private final ThreadPoolExecutor pool;

	public ToolExecutor(OwnershipGuard ownershipGuard, ToolCallValidator validator,
			BasisGuard basisGuard, CapabilityGate capabilityGate, ToolRegistry registry,
			ToolAuditLogger audit, ToolExecutionPolicy policy) {
		this.ownershipGuard = ownershipGuard;
		this.validator = validator;
		this.basisGuard = basisGuard;
		this.capabilityGate = capabilityGate;
		this.registry = registry;
		this.audit = audit;
		this.policy = policy;
		this.pool = newPool(policy);
	}

	/**
	 * 제안된 Tool 들을 실행하고 결과를 요청 순서대로 돌려준다.
	 *
	 * <p>반환 목록의 크기는 입력과 같다. 실패·비가용도 결과로 들어간다 —
	 * 빠뜨리면 상위 계층이 "왜 그 근거가 없는지" 설명할 수 없다 (FR-AI-018).
	 */
	public List<ToolResult> execute(AiRequestContext context, List<ToolCallRequest> requests) {
		if (requests == null || requests.isEmpty()) {
			return List.of();
		}

		// 1~3. 검증은 조회 전에 전부 끝낸다. 여기서 던지면 아무것도 실행되지 않았다.
		Map<ToolCallRequest, SanitizedToolCall> sanitized = new LinkedHashMap<>();
		for (ToolCallRequest request : requests) {
			SanitizedToolCall call = ownershipGuard.enforce(context, request);
			audit.reservedParametersDropped(context, call);
			validator.validate(call);
			basisGuard.enforce(context, request);
			sanitized.put(request, call);
		}

		// 4~6. 실행 대상만 병렬로 돈다. 비가용은 스레드를 쓰지 않는다.
		Map<ToolCallRequest, Future<Map<String, Object>>> running = new LinkedHashMap<>();
		Map<ToolCallRequest, ToolResult> settled = new LinkedHashMap<>();
		Map<ToolCallRequest, Long> startedAt = new LinkedHashMap<>();
		// 결과를 보고서야 아는 경고(ReadOnlyTool#warningFor)를 물으려면 구현체가 필요하다.
		Map<ToolCallRequest, ReadOnlyTool> executed = new LinkedHashMap<>();

		for (Map.Entry<ToolCallRequest, SanitizedToolCall> entry : sanitized.entrySet()) {
			ToolCallRequest request = entry.getKey();
			SanitizedToolCall call = entry.getValue();

			Optional<CapabilityReason> blocked = capabilityGate.blockReason(context, call.toolCode());
			if (blocked.isPresent()) {
				settled.put(request,
						ToolResult.unavailable(call.toolCode(), blocked.get(), context.basis()));
				continue;
			}

			Optional<ReadOnlyTool> tool = registry.lookup(call.toolCode());
			if (tool.isEmpty()) {
				settled.put(request, ToolResult.unavailable(call.toolCode(),
						CapabilityReason.CAPABILITY_NOT_INTEGRATED, context.basis()));
				continue;
			}

			startedAt.put(request, System.nanoTime());
			executed.put(request, tool.get());
			running.put(request, submit(tool.get(), context, call));
		}

		long deadline = System.nanoTime() + policy.perToolTimeout().toNanos();
		for (Map.Entry<ToolCallRequest, Future<Map<String, Object>>> entry : running.entrySet()) {
			ToolCallRequest request = entry.getKey();
			SanitizedToolCall call = sanitized.get(request);
			settled.put(request, collect(context, call, executed.get(request), entry.getValue(),
					startedAt.get(request), deadline));
		}

		List<ToolResult> results = new ArrayList<>(requests.size());
		for (ToolCallRequest request : requests) {
			ToolResult result = settled.get(request);
			audit.completed(context, result);
			results.add(result);
		}
		return results;
	}

	private Future<Map<String, Object>> submit(ReadOnlyTool tool, AiRequestContext context,
			SanitizedToolCall call) {
		// MDC 는 스레드 로컬이다. 옮기지 않으면 Tool 실행 로그에서 requestId 가 사라지고
		// FR-AI-015 의 단계 추적이 끊긴다.
		Map<String, String> parentMdc = MDC.getCopyOfContextMap();
		try {
			return pool.submit(() -> {
				if (parentMdc != null) {
					MDC.setContextMap(parentMdc);
				}
				try {
					return tool.read(context, call.parameters());
				} finally {
					MDC.clear();
				}
			});
		} catch (RejectedExecutionException e) {
			// 큐가 찼다. 무한 대기시키지 않고 즉시 알린다.
			// 공통 RATE_LIMITED 가 아니라 AI 전용 코드다 (규약 §8.4, AI-11 의 429) —
			// 화면은 AI 만 막고 나머지 조회는 계속해야 한다 (FR-AI-013).
			throw new BusinessException(ErrorCode.AI_RATE_LIMITED);
		}
	}

	private ToolResult collect(AiRequestContext context, SanitizedToolCall call,
			ReadOnlyTool tool, Future<Map<String, Object>> future,
			long startNanos, long deadline) {

		long remaining = Math.max(0L, deadline - System.nanoTime());
		try {
			Map<String, Object> payload = future.get(remaining, TimeUnit.NANOSECONDS);
			long elapsed = elapsedMillis(startNanos);

			if (payload == null || payload.isEmpty()) {
				// 0건은 오류가 아니다. 사용자에게는 "그 기간 자료가 없다"가 정확한 답이다.
				return new ToolResult(call.toolCode(), call.toolCode().capability(),
						ToolOutcome.SUCCEEDED, Map.of(),
						new ToolResult.Warning(CapabilityReason.NO_DATA_AVAILABLE,
								call.toolCode().capability(), false),
						context.basis(), elapsed);
			}

			// 요청 문맥으로 아는 사유(DEGRADED)를 먼저 보고, 없으면 결과를 보고서야 아는
			// 사유(자료의 나이 등)를 Tool 에 묻는다. 문맥 쪽이 우선인 이유는 그것이
			// 사용자에게 이미 안내된 상태이기 때문이다 — 같은 요청에서 사유가 뒤집히면 안 된다.
			Optional<CapabilityReason> reason = capabilityGate
					.degradedReason(context, call.toolCode())
					.or(() -> tool.warningFor(payload));

			return reason
					.map(r -> ToolResult.succeededWithWarning(call.toolCode(), payload,
							context.basis(), elapsed,
							new ToolResult.Warning(r, call.toolCode().capability(), false)))
					.orElseGet(() -> ToolResult.succeeded(call.toolCode(), payload,
							context.basis(), elapsed));

		} catch (TimeoutException e) {
			// 취소하지 않으면 작업은 계속 돌면서 스레드를 점유한다.
			future.cancel(true);
			audit.failed(context, call, e);
			return ToolResult.failed(call.toolCode(), CapabilityReason.EXTERNAL_PROVIDER_UNAVAILABLE,
					context.basis(), elapsedMillis(startNanos));

		} catch (ExecutionException e) {
			audit.failed(context, call, e.getCause() == null ? e : e.getCause());
			return ToolResult.failed(call.toolCode(), CapabilityReason.EXTERNAL_PROVIDER_UNAVAILABLE,
					context.basis(), elapsedMillis(startNanos));

		} catch (InterruptedException e) {
			future.cancel(true);
			Thread.currentThread().interrupt();
			audit.failed(context, call, e);
			return ToolResult.failed(call.toolCode(), CapabilityReason.EXTERNAL_PROVIDER_UNAVAILABLE,
					context.basis(), elapsedMillis(startNanos));
		}
	}

	private static long elapsedMillis(long startNanos) {
		return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
	}

	/**
	 * 엔진과 나눈 전용 풀.
	 *
	 * <p>고정 크기 + 유계 큐 + AbortPolicy 다. 무계 큐를 쓰면 부하가 몰릴 때
	 * 메모리가 늘고 응답은 이미 의미 없는 시각에 도착한다.
	 */
	private static ThreadPoolExecutor newPool(ToolExecutionPolicy policy) {
		ThreadPoolExecutor executor = new ThreadPoolExecutor(
				policy.maxConcurrency(), policy.maxConcurrency(),
				0L, TimeUnit.MILLISECONDS,
				new ArrayBlockingQueue<>(policy.queueCapacity()),
				Thread.ofPlatform().name("ai-tool-", 0).daemon(true).factory(),
				new ThreadPoolExecutor.AbortPolicy());
		return executor;
	}

	/** 빈이 죽을 때 스레드를 정리한다. 안 하면 재배포마다 스레드가 남는다. */
	@PreDestroy
	public void shutdown() {
		pool.shutdownNow();
	}
}
