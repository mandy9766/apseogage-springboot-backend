package com.ssafy.apseogage.financial.ai.context.presentation;

import com.ssafy.apseogage.financial.ai.context.domain.ContextPeriod;
import com.ssafy.apseogage.financial.ai.context.domain.FinancialContext;
import com.ssafy.apseogage.financial.ai.context.infrastructure.FinancialContextReader;
import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 챗봇용 금융 Safe Context ({@code FIN-I02}).
 *
 * <p><b>이 엔드포인트가 챗봇의 금융 질문을 뚫는다.</b> {@code S15P21A308-340} 의
 * {@code StoreFinancialReadTool} 이 인터페이스 + {@code CAPABILITY_NOT_INTEGRATED} 로
 * 멈춰 있던 이유가 이 계약의 부재였다 ({@code OQ-012}).
 *
 * <p>범위는 헤더가 정본이다 ({@code OQ-013}). 경로의 {@code storeId} 는 자원 식별자
 * 역할만 하고 헤더와 다르면 {@code 404} 다.
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/stores/{storeId}")
public class FinancialContextController {

	private final FinancialContextReader reader;

	public FinancialContextController(FinancialContextReader reader) {
		this.reader = reader;
	}

	/**
	 * 기간의 금융 Safe Context.
	 *
	 * <p><b>{@code businessId} 를 파라미터로 받지 않는다.</b> LLM 이 Tool 파라미터를
	 * 고르므로, 범위를 받으면 그 값을 고를 수 있고 사업장 격리가 무너진다
	 * ({@code FR-AI-016}, {@code NFR-007}).
	 *
	 * @param from 조회 시작일 (포함)
	 * @param to   조회 종료일 (포함). 최대 12개월
	 */
	@GetMapping("/financial-context")
	public FinancialContextResponse financialContext(
			@PathVariable long storeId,
			@RequestParam String from,
			@RequestParam String to,
			InternalContext context) {

		if (!context.matchesStore(storeId)) {
			// 403 을 쓰지 않는다 — 자원 존재를 알려주지 않는다 (공통규약 §13.4).
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}

		// 기간 검증은 이 타입이 한다. 조회를 시작하기 전에 거절된다.
		ContextPeriod period = ContextPeriod.parse(from, to);

		FinancialContext result = reader.read(context.businessId(), storeId, period);

		return FinancialContextResponse.from(result);
	}
}
