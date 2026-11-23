package com.ssafy.apseogage.gateway.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.apseogage.gateway.RedisTestSupport;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * OpenAPI 명세를 파일로 뽑는다 — 프론트 타입 드리프트 검사의 입력 (체크리스트 §6).
 *
 * <p>왜 테스트로 뽑는가: CI 에서 명세를 얻으려면 gateway-api 를 기동해 {@code /v3/api-docs} 를
 * 읽어야 한다. 별도 job 에서 컨테이너를 띄우고 포트를 기다리는 대신, 이미 컨텍스트를
 * 올리는 테스트 단계에서 MockMvc 로 같은 엔드포인트를 읽는다. 서버 기동·포트 대기가 없다.
 *
 * <p>산출물: {@code build/openapi.json}. CI 의 `contract` job 이 이 파일로
 * {@code openapi-typescript} 를 돌려 {@code frontend/src/api/schema.d.ts} 를 재생성하고
 * {@code git diff --exit-code} 로 비교한다. Backend 가 API 를 바꿨는데 프론트 타입을
 * 갱신하지 않으면 그 시점에 CI 가 깨진다.
 *
 * <p>이 테스트는 명세의 <b>내용</b>을 단언하지 않는다. 무엇이 옳은 명세인지는 여기서 정하지
 * 않고, "Backend 와 Frontend 가 같은 명세를 보고 있는가" 만 CI 가 판정한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(RedisTestSupport.class)
class OpenApiSpecTest {

	/** CI 의 contract job 이 읽는 경로. Gradle 테스트 작업 디렉터리는 모듈 루트다. */
	private static final Path OUTPUT = Path.of("build", "openapi.json");

	@Autowired
	private MockMvc mockMvc;

	// 애플리케이션 빈을 주입받지 않는다. 여기서 필요한 것은 파싱과 정렬뿐이고,
	// spring.jackson 설정(예: non_null 제외)이 명세 출력에 섞이면 안 된다.
	private final ObjectMapper objectMapper = new ObjectMapper();

	@Test
	@DisplayName("/v3/api-docs 를 build/openapi.json 으로 뽑는다")
	void dumpOpenApiSpec() throws Exception {
		String body = mockMvc.perform(get("/v3/api-docs"))
				.andReturn()
				.getResponse()
				.getContentAsString(StandardCharsets.UTF_8);

		assertThat(body)
				.as("springdoc 이 명세를 반환해야 한다. 비어 있으면 test 프로파일에서 꺼진 것이다")
				.isNotBlank();

		ObjectNode spec = (ObjectNode) objectMapper.readTree(body);

		// servers 는 MockMvc 환경에서 http://localhost 로 채워진다. 실행 환경마다 달라지므로
		// 제거한다. 남겨두면 로컬과 CI 가 서로 다른 schema.d.ts 를 만들어 드리프트로 오판한다.
		spec.remove("servers");

		assertThat(spec.has("paths"))
				.as("명세에 paths 가 있어야 한다")
				.isTrue();

		var schemas = spec.path("components").path("schemas");
        String businessBase="/api/v1/businesses/{businessId}";
        var bankConnect=spec.path("paths").path(businessBase+"/data-sources").path("post")
            .path("requestBody").path("content").path("application/json").path("schema");
        var heldConnect=spec.path("paths").path(businessBase+"/held-card-connections").path("post")
            .path("requestBody").path("content").path("application/json").path("schema");
        String bankRef=bankConnect.path("$ref").asText(),heldRef=heldConnect.path("$ref").asText();
        assertThat(bankRef).startsWith("#/components/schemas/");
        assertThat(heldRef).startsWith("#/components/schemas/").isNotEqualTo(bankRef);
        var bankProperties=spec.at(bankRef.substring(1)).path("properties");
        assertThat(bankProperties.has("type")).isTrue();
        assertThat(bankProperties.has("adapterMode")).isTrue();
        assertThat(bankProperties.has("provider")).isTrue();
        assertThat(bankProperties.has("ownershipVerificationId")).isTrue();
        assertThat(bankProperties.has("selectionToken")).isFalse();
        var heldProperties=spec.at(heldRef.substring(1)).path("properties");
        assertThat(heldProperties.size()).isEqualTo(1);
        assertThat(heldProperties.has("selectionToken")).isTrue();
        var reconnectSchema=spec.path("paths").path(businessBase+"/data-sources/{sourceId}/held-card-reconnection").path("post")
            .path("requestBody").path("content").path("application/json").path("schema");
        assertThat(reconnectSchema.path("$ref").asText()).isEqualTo(heldRef);
        for(String[] route:new String[][]{{"/held-cards","get","HeldCardCandidates"},
                {"/held-card-connections","post","HeldCardConnection"},
                {"/data-sources/{sourceId}/held-card-transactions","get","HeldCardTransactions"},
                {"/data-sources/{sourceId}/held-card-bills","get","HeldCardBills"}}) {
            var content=spec.path("paths").path(businessBase+route[0]).path(route[1])
                .path("responses").path("200").path("content");
            assertThat(content.isEmpty()).as("response media type for %s",route[0]).isFalse();
            assertThat(content.elements().next().path("schema").path("$ref").asText())
                .isEqualTo("#/components/schemas/"+route[2]);
        }
        for(String[] list:new String[][]{{"HeldCardCandidates","cards","HeldCardCandidate","selectionToken"},
                {"HeldCardTransactions","items","HeldCardTransaction","transactionId"},
                {"HeldCardBills","items","HeldCardBill","billingDate"}}) {
            String itemRef=schemas.path(list[0]).path("properties").path(list[1]).path("items").path("$ref").asText();
            assertThat(itemRef).isEqualTo("#/components/schemas/"+list[2]);
            assertThat(spec.at(itemRef.substring(1)).path("properties").has(list[3])).isTrue();
        }
        var settlement = schemas.path("SettlementItem");
        assertThat(settlement.path("required").toString()).contains("settlementId", "actualDepositAmount");
        assertThat(settlement.path("properties").path("actualDepositAmount").path("anyOf").toString()).contains("\"null\"");
        var setPath = spec.path("paths").path("/api/v1/businesses/{businessId}/stores/{storeId}/reconciliations");
        assertThat(setPath.path("post").path("requestBody").toString()).contains("ReconciliationLinkRequest");
        assertThat(setPath.path("post").path("responses").has("201")).isTrue();
        assertThat(setPath.path("get").path("parameters").toString()).contains("status").doesNotContain("\"page\"");
		var transaction = schemas.path("TransactionItem");
		assertThat(transaction.path("required").toString()).contains("eventId", "sourceId", "twinVersion");
		assertThat(transaction.path("properties").path("twinVersion").path("anyOf").toString()).contains("\"null\"");
		assertThat(transaction.path("properties").path("eventType").path("enum").toString()).contains("LOAN_REPAYMENT", "BANK_TRANSACTION");
		assertThat(schemas.path("TransactionChangeRequest").path("properties").path("memo").path("maxLength").asInt()).isEqualTo(200);
		assertThat(schemas.path("ImportValidationResponse").path("required").toString())
				.contains("validationId", "totalRows", "expiresAt");
		assertThat(schemas.path("ImportAcceptanceResponse").path("required").toString())
				.contains("jobId", "status", "type");
		var result = schemas.path("ImportResultResponse");
		assertThat(result.path("properties").path("periodFrom").path("type").toString())
				.contains("string", "null");
		var job = schemas.path("ImportJobResponse").path("properties");
		for (String field : new String[]{"error", "resultRef"}) {
			assertThat(job.path(field).has("$ref")).as("nullable union must not also require an object ref").isFalse();
			assertThat(job.path(field).path("anyOf").toString()).contains("ImportNull");
		}
		assertThat(job.path("resultRef").path("anyOf").toString()).contains("#/components/schemas/ResultRef");
		assertThat(schemas.path("ResultRef").path("required").toString()).contains("type", "id");
		assertThat(schemas.path("ResultRef").path("properties").has("id")).isTrue();
		assertThat(schemas.path("ResultRef").path("properties").has("twinVersion")).isFalse();
		assertThat(job.path("error").path("anyOf").toString()).contains("#/components/schemas/JobError");
		assertThat(schemas.path("ImportNull").path("type").asText()).isEqualTo("null");
		var validate = spec.path("paths").path("/api/v1/businesses/{businessId}/stores/{storeId}/imports/validate").path("post");
		assertThat(validate.path("parameters").toString()).doesNotContain("importType", "platform", "requestId");
		assertThat(validate.path("requestBody").toString()).contains("multipart/form-data", "ImportValidationRequest");
		assertThat(schemas.path("ImportValidationRequest").path("required").toString()).contains("file", "importType", "platform");
		var upload = schemas.path("ImportValidationRequest").path("properties");
		assertThat(upload.path("importType").path("enum").toString()).contains("DELIVERY_SETTLEMENT", "POS_STANDARD");
		assertThat(upload.path("platform").path("enum").toString()).contains("COUPANG_EATS", "POS_STANDARD");
		assertThat(schemas.path("ImportValidationResponse").path("properties").path("importType").path("enum").toString())
				.contains("DELIVERY_SETTLEMENT", "POS_STANDARD");
		// 시연 가게 불러오기 — 본문 없음, Idempotency-Key 필수, 응답은 IMP-02 접수와 같다.
		for (String kind : new String[]{"pos-import", "settlement-import"}) {
			var seed = spec.path("paths").path("/api/v1/businesses/{businessId}/stores/{storeId}/demo-seed/" + kind).path("post");
			assertThat(seed.isMissingNode()).as(kind).isFalse();
			assertThat(seed.has("requestBody")).as(kind).isFalse();
			assertThat(seed.path("parameters").toString()).contains("Idempotency-Key").doesNotContain("X-Business-Id", "X-Store-Id", "X-User-Id");
			for (String status : new String[]{"202", "200"})
				assertThat(seed.path("responses").path(status).toString()).as(kind + " " + status).contains("ImportAcceptanceResponse");
		}
		var seedStatus = spec.path("paths").path("/api/v1/businesses/{businessId}/stores/{storeId}/demo-seed").path("get");
		assertThat(seedStatus.path("responses").path("200").toString()).contains("DemoSeedStatusResponse");
		assertThat(schemas.path("DemoSeedStatusResponse").path("required").toString()).contains("enabled", "seedVersion");
		assertThat(schemas.path("DemoSeedStatusResponse").path("properties").path("seedVersion").path("type").toString()).contains("string", "null");

        String notificationBase="/api/v1/businesses/{businessId}";
        var paths=spec.path("paths");
        var scenarioCopy=paths.path("/api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/copy").path("post");
        assertThat(scenarioCopy.isMissingNode()).isFalse();
        assertThat(scenarioCopy.path("responses").has("201")).isTrue();
        assertThat(scenarioCopy.path("responses").has("200")).isFalse();
        for(String[] route:new String[][]{{"/alerts","get"},{"/alerts/{alertId}","get"},{"/alerts/{alertId}","patch"},
            {"/alerts/read-all","post"},{"/notification-preferences","get"},{"/notification-preferences","put"}}) {
            var operation=paths.path(notificationBase+route[0]).path(route[1]);
            assertThat(operation.isMissingNode()).as("Notification route %s %s",route[1],route[0]).isFalse();
            assertThat(operation.path("parameters").toString()).doesNotContain("X-User-Id","X-Business-Id","X-Store-Id","X-Internal-Caller");
            assertThat(operation.path("responses").path("200").toString()).contains("Notification");
        }
        for(var parameter:paths.path(notificationBase+"/alerts").path("get").path("parameters")) {
            String name=parameter.path("name").asText();
            if(name.equals("page")||name.equals("size")) assertThat(parameter.path("schema").path("type").asText()).isEqualTo("integer");
            if(name.equals("read")) assertThat(parameter.path("schema").path("type").asText()).isEqualTo("boolean");
        }
        assertThat(paths.path(notificationBase+"/alerts/{alertId}/read").isMissingNode()).isTrue();
        for(String name:new String[]{"NotificationAlert","NotificationAlertDetail"}) {
            var alertSchema=schemas.path(name);
            assertThat(alertSchema.path("required").toString()).contains("alertId","causeEventIds","relatedRef","read","createdAt").doesNotContain("previousValue","currentValue","changeRate");
            var ref=alertSchema.path("properties").path("relatedRef");
            assertThat(ref.has("$ref")).isFalse();assertThat(ref.path("anyOf").toString()).contains("NotificationRelatedRef","NotificationNull");
        }
        assertThat(schemas.path("NotificationNull").path("type").asText()).isEqualTo("null");
        var detailProperties=schemas.path("NotificationAlertDetail").path("properties");
        assertThat(detailProperties.path("detector").has("$ref")).isFalse();
        assertThat(detailProperties.path("detector").path("anyOf").toString()).contains("NotificationDetector","NotificationNull");
        assertThat(detailProperties.path("twinVersion").path("type").toString()).contains("integer","null");
        assertThat(schemas.path("NotificationRelatedRef").path("properties").path("available").path("type").toString()).contains("boolean","null");
        assertThat(schemas.path("NotificationPreferences").path("properties").path("updatedAt").path("type").toString()).contains("string","null");
        assertThat(schemas.path("NotificationThresholds").path("properties").path("salesDropCritical").path("type").toString()).contains("number","null");
        assertThat(schemas.path("NotificationReadRequest").path("required").toString()).contains("read");
        assertThat(schemas.path("NotificationPreferenceRequest").path("additionalProperties").asBoolean(true)).isFalse();
        assertThat(schemas.path("NotificationPreferenceUpdate").path("required").toString()).contains("appliedFrom","updatedAt");
        for(String name:new String[]{"NotificationPreferenceRequest","NotificationPreferences","NotificationPreferenceUpdate"}) {
            var settings=schemas.path(name).path("properties").path("typeSettings");
            assertThat(settings.path("type").asText()).isEqualTo("object");
            assertThat(settings.path("additionalProperties").asBoolean(true)).isFalse();
            assertThat(settings.path("properties").size()).isEqualTo(9);
            for(var type:com.ssafy.apseogage.gateway.notification.NotificationResponses.AlertType.values())
                assertThat(settings.path("properties").path(type.name()).path("type").asText()).isEqualTo("boolean");
            assertThat(schemas.path(name).path("required").toString()).doesNotContain("typeSettings");
            assertThat(settings.path("required").size()).isEqualTo(name.equals("NotificationPreferenceRequest")?0:9);
            var allowed=schemas.path(name).path("properties").path("pushEnabled").path("enum");
            assertThat(allowed.get(0).isBoolean()).as("Boolean enums must never generate string literal types").isTrue();
            assertThat(allowed.get(0).booleanValue()).isFalse();
        }
        for(String name:new String[]{"NotificationReadRequest","NotificationReadResult"}) {
            var allowed=schemas.path(name).path("properties").path("read").path("enum");
            assertThat(allowed.get(0).isBoolean()).isTrue();assertThat(allowed.get(0).booleanValue()).isTrue();
        }
        assertThat(paths.path(notificationBase+"/alerts/read-all").path("post").path("requestBody").path("required").asBoolean()).isFalse();

        String twinBase=notificationBase+"/stores/{storeId}";
        for(String[] route:new String[][]{{"/twins","post"},{"/twins/build-job","get"},
                {"/twins/current","get"},{"/twins/{twinVersion}","get"},{"/baseline","get"},
                {"/twins/current/assumptions","put"},{"/baseline/retry","post"}}) {
            assertThat(paths.path(twinBase+route[0]).path(route[1]).isMissingNode())
                .as("public Twin route %s %s",route[1],route[0]).isFalse();
        }
        var sharedJob=paths.path(notificationBase+"/jobs/{jobId}").path("get").path("responses").path("200").toString();
        assertThat(sharedJob).contains("oneOf","ImportJobResponse","TwinJobResponse");
        var sharedRetry=paths.path(notificationBase+"/jobs/{jobId}/retry").path("post").path("responses").toString();
        assertThat(sharedRetry).contains("ImportRetryResponse","TwinAcceptanceResponse");
        var twinJob=schemas.path("TwinJobResponse").path("properties");
        for(String field:new String[]{"error","resultRef"})
            assertThat(twinJob.path(field).path("anyOf").toString()).as("nullable Twin Job %s",field)
                .contains("TwinNull");
        assertThat(twinJob.path("resultRef").path("anyOf").toString()).contains("#/components/schemas/TwinResultRef");
        assertThat(schemas.path("TwinResultRef").path("required").toString()).contains("type","twinVersion");
        assertThat(schemas.path("TwinResultRef").path("properties").has("twinVersion")).isTrue();
        assertThat(schemas.path("TwinResultRef").path("properties").has("id")).isFalse();
        assertThat(twinJob.path("error").path("anyOf").toString()).contains("#/components/schemas/TwinJobError");
        var baselineProperties=schemas.path("TwinBaselineResponse").path("properties");
        assertThat(baselineProperties.path("minimumReserveAmount").path("type").toString()).contains("integer","null");
        assertThat(baselineProperties.path("monthly").toString()).contains("TwinMonthly");
        for(String field:new String[]{"dailyRisk","monthlyRisk"})
            assertThat(baselineProperties.path(field).path("anyOf").toString()).as("nullable calculated risk %s",field).contains("TwinNull","Risk");
        assertThat(baselineProperties.path("daily").path("type").toString()).contains("array","null");
        assertThat(baselineProperties.path("calculation").toString()).contains("TwinBaselineCalculation");
        assertThat(schemas.path("TwinAssumptionSaveRequest").path("required").toString()).contains("userConfirmed","baselineAssumptions");
        assertThat(schemas.path("TwinAssumptionSaveRequest").path("properties").toString()).doesNotContain("minimumReserveAmount","actorId","userId");
        assertThat(schemas.path("TwinBaselineRetryRequest").path("required").toString()).contains("twinVersion");
        for(String[] nullable:new String[][]{{"TwinBaselineAssumptions","taxReserveAmount","integer"},
                {"TwinApprovedRevenue","monthlyGrowthRate","number"},{"TwinApprovedCost","amount","integer"},
                {"TwinApprovedCost","rate","number"},{"TwinApprovedCost","replacesRecurringPatternId","string"},
                {"TwinApprovedPayment","replacesSourceKey","string"}}) {
            assertThat(schemas.path(nullable[0]).path("properties").path(nullable[1]).path("type").toString())
                    .as("explicit null accepted by %s.%s",nullable[0],nullable[1]).contains(nullable[2],"null");
        }
        var currentDay=schemas.path("TwinApprovedRevenue").path("properties").path("currentDay");
        assertThat(currentDay.has("$ref")).isFalse();
        assertThat(currentDay.path("anyOf").toString()).contains("TwinCurrentDayApproval","TwinNull");
        for(String[] strict:new String[][]{{"TwinBaselineAssumptions","schemaVersion"},
                {"TwinApprovedRevenue","sourceScope"},{"TwinApprovedCost","driver"},
                {"TwinCurrentDayApproval","remainingRevenue"},{"TwinApprovedPayment","amount"},
                {"TwinApprovedReceipt","share"},{"TwinApprovalConfirmations","cashScope"}}) {
            assertThat(schemas.path(strict[0]).path("required").toString()).contains(strict[1]);
            assertThat(schemas.path(strict[0]).path("properties").path(strict[1]).toString()).doesNotContain("\"null\"","TwinNull");
        }
        assertThat(schemas.path("TwinAssumptionSaveResponse").path("properties").path("affectedScenarioIds").path("type").asText()).isEqualTo("null");
        var monthlyProperties=schemas.path("TwinMonthly").path("properties");
        for(String field:new String[]{"revenue","cost","cashIn","cashOut","netCashFlow","endingBalance"})
            assertThat(monthlyProperties.path(field).path("type").toString()).as("nullable %s",field).contains("integer","null");
        assertThat(schemas.path("TwinCostComponent").path("properties").path("amount").path("type").toString())
            .contains("integer","null");
        assertThat(schemas.path("TwinViewResponse").path("properties").path("diagnostic").toString()).contains("TwinDiagnostic");
        // 표시 전용 엔진 예정 항목 (S15P21A308-493): cfe_ 예정과 다른 스키마, 필드 전부 필수, kind 허용 목록.
        assertThat(schemas.path("TwinViewResponse").path("properties").path("upcomingEstimatedCashflows").path("items").path("$ref").asText())
            .endsWith("TwinUpcomingEstimatedCashflow");
        var upcoming=schemas.path("TwinUpcomingEstimatedCashflow");
        assertThat(upcoming.path("required").toString()).contains("date","direction","amount","kind","label");
        assertThat(upcoming.path("properties").path("amount").path("type").asText()).isEqualTo("integer");
        assertThat(upcoming.path("properties").path("date").path("format").asText()).isEqualTo("date");
        assertThat(upcoming.path("properties").path("kind").path("enum").toString())
            .contains("LOAN_REPAYMENT","CARD_BILL","TAX","SCHEDULED_EXPENSE","SETTLEMENT").doesNotContain("SALES","PURCHASE");
        assertThat(upcoming.path("properties").has("sourceKey")).isFalse();
        for(String field:new String[]{"actualCashIn","actualCashOut","actualNetCashFlow","currentCashBalance",
                "remainingFixedCost","taxReserve","availableCash"})
            assertThat(schemas.path("TwinDiagnostic").path("properties").path(field).path("type").toString())
                .as("nullable diagnostic %s",field).contains("integer","null");
        var monthBasis=schemas.path("TwinCurrentMonthBasis").path("properties");
        for(String field:new String[]{"monthStartBalance","actualCashIn","actualCashOut","expectedCashIn","expectedCashOut"})
            assertThat(monthBasis.path(field).path("type").toString()).as("nullable basis %s",field).contains("integer","null");

		Files.createDirectories(OUTPUT.getParent());
		Files.writeString(
				OUTPUT,
				objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(spec),
				StandardCharsets.UTF_8);

		assertThat(OUTPUT).exists();
	}
}
