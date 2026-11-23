package com.ssafy.apseogage.financial.pattern.infrastructure;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.RequestIdFilter;
import com.ssafy.apseogage.financial.pattern.application.TransactionClassificationGateway;
import com.ssafy.apseogage.financial.pattern.domain.RecurringCategory;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

/** AI-I06 Internal REST 어댑터. 거래처명·적요 원문을 분류 근거로 전달한다. */
@Component
@ConditionalOnExpression("!'${apseogage.ai.base-url:}'.isBlank()")
public class AiTransactionClassificationClient implements TransactionClassificationGateway {

	private static final List<String> ALLOWED = List.of(
			"RENT", "PAYROLL", "LOAN", "LEASE", "UTILITY", "SUBSCRIPTION", "SUPPLY");
	private final RestClient client;

	public AiTransactionClassificationClient(@Value("${apseogage.ai.base-url}") String baseUrl) {
		var factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(Duration.ofSeconds(2));
		factory.setReadTimeout(Duration.ofSeconds(10));
		client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
	}

	@Override
	public Suggestion suggest(Context context) {
		String requestId = MDC.get(RequestIdFilter.MDC_KEY);
		if (requestId == null || requestId.isBlank()) requestId = UUID.randomUUID().toString();
		try {
			Response response = client.post().uri("/internal/ai/transaction-classifications")
					.contentType(MediaType.APPLICATION_JSON)
					.header(RequestIdFilter.HEADER, requestId)
					.header("X-Internal-Caller", "financial")
					.body(new Request(context.direction().name(), context.frequency().name(),
							context.occurrenceCountBand(), context.amountPattern(),
							context.merchantDescriptor(), context.memoKeywords(), context.alternatives().stream().map(Enum::name).toList(), ALLOWED))
					.retrieve().body(Response.class);
			if (response == null || response.category() == null || response.confidence() == null
					|| response.confidence().signum() < 0 || response.confidence().compareTo(BigDecimal.ONE) > 0)
				throw new BusinessException(ErrorCode.AI_SCHEMA_ERROR);
			// Read the JSON decimal exactly, then truncate to the existing four-decimal storage precision.
			// Rounding (or an intermediate double) can promote a value below 0.60/0.85 into the next policy band.
			// Both thresholds are exact basis points, so truncation preserves every threshold comparison.
			return new Suggestion(RecurringCategory.valueOf(response.category()),
					response.confidence().movePointRight(4).intValue(), response.reason());
		} catch (BusinessException e) {
			throw e;
		} catch (IllegalArgumentException e) {
			throw new BusinessException(ErrorCode.AI_SCHEMA_ERROR);
		} catch (HttpStatusCodeException e) {
			if (e.getStatusCode().value() == 422) throw new BusinessException(ErrorCode.AI_SCHEMA_ERROR);
			if (e.getStatusCode().value() == 429) throw new BusinessException(ErrorCode.AI_RATE_LIMITED);
			throw new BusinessException(ErrorCode.AI_UNAVAILABLE);
		} catch (RestClientException e) {
			if (e.contains(org.springframework.http.converter.HttpMessageNotReadableException.class))
				throw new BusinessException(ErrorCode.AI_SCHEMA_ERROR);
			throw new BusinessException(ErrorCode.AI_UNAVAILABLE);
		}
	}

	private record Request(String direction, String frequency, String occurrenceCountBand,
			String amountPattern, String merchantDescriptor, List<String> memoKeywords,
			List<String> alternativeCategories, List<String> allowedCategories) {}

	private record Response(String category,
			@JsonDeserialize(using = NumericConfidenceDeserializer.class) BigDecimal confidence, String reason) {}

	/** JSON numeric tokens only: BigDecimal's default deserializer also coerces numeric strings. */
	public static final class NumericConfidenceDeserializer extends ValueDeserializer<BigDecimal> {
		@Override
		public BigDecimal deserialize(JsonParser parser, DeserializationContext context) {
			if (!parser.currentToken().isNumeric()) throw new IllegalArgumentException("confidence must be numeric");
			return parser.getDecimalValue();
		}
	}
}
