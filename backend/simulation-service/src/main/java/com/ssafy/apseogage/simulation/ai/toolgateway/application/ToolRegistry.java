package com.ssafy.apseogage.simulation.ai.toolgateway.application;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ReadOnlyTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * {@link ToolCode} 를 구현체에 연결한다.
 *
 * <p><b>Allowlist 는 이 클래스가 아니라 {@link ToolCode} enum 이다.</b> 여기서 하는 일은
 * 배선뿐이다. Spring 이 주입한 빈 목록에 없는 Tool 이 있어도 Allowlist 는 변하지 않는다 —
 * 그 Tool 은 "허용되지만 아직 구현되지 않은" 상태다.
 *
 * <p><b>구현체가 없다고 기동을 실패시키지 않는다.</b> 어떤 Tool 은 다른 팀의 계약이나
 * 외부 Adapter 가 붙기 전까지 구현체가 없고, 어떤 Tool 은 연동 주소가 설정되지 않아
 * 구현체 빈이 만들어지지 않는다. 그 상태에서 기동이 막히면 남의 작업이 끝날 때까지
 * 이 서비스를 띄울 수 없다.
 *
 * <p>어느 Tool 이 지금 붙어 있는지는 이 주석이 아니라 {@link #registered()} 가 답한다 —
 * 주석에 적으면 연동이 끝난 뒤에도 남아 사실과 어긋난다.
 *
 * <p>대신 조회 시점에 비어 있음이 드러나고, 게이트가
 * {@code CAPABILITY_NOT_INTEGRATED} 로 안내한다 (AI-10 {@code reasonCode}).
 *
 * <p>같은 {@link ToolCode} 를 두 구현체가 담당하면 기동을 실패시킨다. 그건 배선 실수이고,
 * 조용히 하나를 고르면 어느 쪽이 도는지 알 수 없다.
 */
@Component
public class ToolRegistry {

	private final Map<ToolCode, ReadOnlyTool> tools;

	public ToolRegistry(List<ReadOnlyTool> discovered) {
		Map<ToolCode, ReadOnlyTool> byCode = new EnumMap<>(ToolCode.class);
		for (ReadOnlyTool tool : discovered) {
			ReadOnlyTool previous = byCode.put(tool.code(), tool);
			if (previous != null) {
				throw new IllegalStateException(
						"같은 Tool 을 담당하는 구현체가 둘이다: " + tool.code());
			}
		}
		this.tools = Map.copyOf(byCode);
	}

	public Optional<ReadOnlyTool> lookup(ToolCode code) {
		return Optional.ofNullable(tools.get(code));
	}

	/** 구현체가 붙어 있는 Tool 목록. 기동 로그와 진단에 쓴다. */
	public Map<ToolCode, ReadOnlyTool> registered() {
		return tools;
	}
}
