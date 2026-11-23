package com.ssafy.apseogage.gateway.common.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 공개 명세에서 {@code JsonNode} 를 지운다 ({@code S15P21A308-443}).
 *
 * <h2>왜 필요한가 — CI 게이트가 flaky 했다</h2>
 *
 * <p>Gateway 컨트롤러들은 하류 응답을 재가공하지 않으려고 {@code JsonNode} 를 그대로 반환한다.
 * 그 자체는 의도한 설계지만, springdoc 이 그 타입을 보고 <b>Jackson 의 내부 구조</b>를 스키마로
 * 적는다 — {@code isArray}·{@code isBigDecimal}·{@code isFloat} 같은 Java 구현 세부다.
 *
 * <p>문제는 <b>그 속성 순서가 생성할 때마다 바뀐다</b>는 것이다. 리플렉션이 돌려주는 메서드
 * 순서에 보장이 없기 때문이다.
 *
 * <pre>
 * run 1: array empty null float string missingNode
 * run 2: array empty null float container boolean
 * run 3: array empty null float nodeType bigDecimal
 * </pre>
 *
 * <p>CI 의 {@code contract} job 은 명세로 프런트 타입을 다시 만들어
 * {@code git diff --exit-code} 로 판정한다. 그래서 <b>API 를 하나도 바꾸지 않은 MR 도 무작위로
 * 떨어졌다.</b>
 *
 * <h2>왜 컨트롤러마다 고치지 않는가</h2>
 *
 * <p>애노테이션으로 막으면 컨트롤러가 늘 때마다 다시 새어 나간다. 실제로 그렇게 됐다 —
 * {@code REC} 를 막아 놓았더니 {@code CARD} 가 들어오며 되살아났다. <b>명세를 만드는 마지막
 * 단계에서 한 번 지우는 것이 유일하게 새지 않는 자리다.</b>
 *
 * <p>가장 늦게 돈다 ({@link Ordered#LOWEST_PRECEDENCE}). 다른 customizer 가 {@code $ref} 를
 * 제대로 된 이름 붙은 스키마로 바꿔 놓은 뒤에 남은 것만 정리한다 — 먼저 돌면 그들이 지운
 * 참조를 도로 살릴 수 있다.
 *
 * <p><b>런타임은 건드리지 않는다.</b> 응답은 여전히 하류에서 받은 것을 그대로 전달한다.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class JsonNodeSchemaCustomizer implements OpenApiCustomizer {

	private static final String JSON_NODE = "JsonNode";
	private static final String REF = "#/components/schemas/" + JSON_NODE;

	@Override
	public void customise(OpenAPI api) {
		if (api.getComponents() == null || api.getComponents().getSchemas() == null) {
			return;
		}
		if (api.getComponents().getSchemas().remove(JSON_NODE) == null) {
			return;
		}
		// 아직 이 이름을 가리키는 곳이 남아 있으면 "자유 형식 JSON" 으로 바꿔 준다.
		// 지우기만 하고 두면 $ref 가 없는 스키마를 가리켜 명세가 깨진다.
		api.getComponents().getSchemas().values().forEach(JsonNodeSchemaCustomizer::replaceRefs);
		if (api.getPaths() != null) {
			api.getPaths().values().forEach(path -> path.readOperations().forEach(operation -> {
				if (operation.getRequestBody() != null && operation.getRequestBody().getContent() != null) {
					operation.getRequestBody().getContent().values()
							.forEach(media -> media.setSchema(replaced(media.getSchema())));
				}
				if (operation.getResponses() != null) {
					operation.getResponses().values().stream()
							.filter(response -> response.getContent() != null)
							.forEach(response -> response.getContent().values()
									.forEach(media -> media.setSchema(replaced(media.getSchema()))));
				}
			}));
		}
	}

	/** 자유 형식 JSON 객체. 순서가 생길 자리가 없다. */
	private static Schema<?> freeFormObject() {
		ObjectSchema schema = new ObjectSchema();
		schema.setAdditionalProperties(Boolean.TRUE);
		return schema;
	}

	private static Schema<?> replaced(Schema<?> schema) {
		if (schema == null) {
			return null;
		}
		if (REF.equals(schema.get$ref())) {
			return freeFormObject();
		}
		replaceRefs(schema);
		return schema;
	}

	/** 중첩된 자리({@code items}·{@code properties})의 참조도 바꾼다. */
	private static void replaceRefs(Schema<?> schema) {
		if (schema == null) {
			return;
		}
		if (schema.getItems() != null) {
			schema.setItems(replaced(schema.getItems()));
		}
		if (schema.getProperties() != null) {
			schema.getProperties().replaceAll((name, property) -> replaced(property));
		}
	}
}
