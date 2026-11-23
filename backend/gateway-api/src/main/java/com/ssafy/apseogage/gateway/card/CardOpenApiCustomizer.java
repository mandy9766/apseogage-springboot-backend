package com.ssafy.apseogage.gateway.card;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.stereotype.Component;

/**
 * Public CARD wire schemas only. Runtime bodies remain JsonNode pass-through and Simulation owns
 * business validation. Keep these declarations aligned with card.md, card-effect.md and the
 * approved decisions in 2026-09-15-card-public-api-and-editor-fe010.md; REVIEW remains REVIEW.
 * CARD-05 and the unapproved industry proposal are deliberately absent.
 */
@Component
public class CardOpenApiCustomizer implements OpenApiCustomizer {
    private static final String BASE = "/api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}";

    @Override public void customise(OpenAPI api) {
        if (api.getPaths() == null || api.getPaths().get(BASE + "/cards") == null) return;
        schemas(api);
        Operation presets = api.getPaths().get("/api/v1/card-presets").getGet();
        responses(presets, "200", response("Preset catalog (REVIEW)", "CardPresetPage"));
        errors(presets, false);
        presets.getParameters().stream().filter(p -> "category".equals(p.getName()))
                .forEach(p -> p.setSchema(text("ALL", "STAFF", "FACILITY", "MARKETING", "FINANCE", "OPERATION", "EXTERNAL")));

        Operation create = api.getPaths().get(BASE + "/cards").getPost();
        request(create, "CardCreateRequest");
        requiredHeader(create, "If-Match");
        requiredHeader(create, "Idempotency-Key");
        responses(create, "201", entityResponse("Created", true), "200", entityResponse("Idempotent replay; current ETag", true));
        errors(create, true);

        var card = api.getPaths().get(BASE + "/cards/{cardId}");
        request(card.getPatch(), "CardPatchRequest");
        requiredHeader(card.getPatch(), "If-Match");
        responses(card.getPatch(), "200", entityResponse("Updated", false));
        errors(card.getPatch(), true);
        requiredHeader(card.getDelete(), "If-Match");
        responses(card.getDelete(), "204", response("Deleted; no body", null).addHeaderObject("ETag", header("New scenario version")));
        errors(card.getDelete(), true);

        Operation profile = api.getPaths().get(BASE + "/operating-profile").getPost();
        request(profile, "CardOperatingProfileRequest");
        Schema<?> profileResult = new Schema<>().oneOf(List.of(ref("CardOperatingProfileResult"), ref("CardAcceptedJob")));
        responses(profile, "200", response("Synchronous PREVIEW or idempotent accepted Job replay", null).content(json(profileResult)),
                "202", response("Job accepted", "CardAcceptedJob").addHeaderObject("Location", header("Public Job status URL")));
        errors(profile, true);

        Operation optimization = api.getPaths().get("/api/v1/businesses/{businessId}/stores/{storeId}/optimizations/{optimizationId}").getGet();
        responses(optimization, "200", response("Persisted search result; INFEASIBLE is a normal result (REVIEW)", "CardOptimizationResult"));
        errors(optimization, false);
        optimization.getResponses().addApiResponse("404", response("OPTIMIZATION_NOT_FOUND or RESOURCE_NOT_FOUND (inaccessible scope)", "ErrorResponse"));
        optimization.getParameters().stream().filter(p -> "optimizationId".equals(p.getName()))
                .forEach(p -> p.setSchema(text().pattern("^opt_[A-Za-z0-9]+$")));

        Operation cancel = api.getPaths().get("/api/v1/businesses/{businessId}/jobs/{jobId}/cancel").getPost();
        responses(cancel, "200", response("Simulation Job cancelled", "SimulationJobCancellation"),
                "202", response("Cancellation requested; poll JOB-01 until confirmed", "SimulationJobCancellation"));
        errors(cancel, false);
        cancel.getResponses().addApiResponse("404", response("JOB_NOT_FOUND or RESOURCE_NOT_FOUND", "ErrorResponse"));
        cancel.getResponses().addApiResponse("409", response("JOB_ALREADY_FINISHED", "ErrorResponse"));

        Operation timeline = api.getPaths().get(BASE + "/timeline").getPatch();
        request(timeline, "CardTimelineRequest");
        responses(timeline, "200", response("Approved schedule; no calculation", "CardTimelineResponse"));
        errors(timeline, true);
        Operation preview = api.getPaths().get(BASE + "/preview").getPost();
        request(preview, "CardPreviewRequest");
        responses(preview, "200", response("Unsaved monthly PREVIEW; echoes inputVersion", "CardPreviewResponse"));
        errors(preview, true);
    }

    private static void schemas(OpenAPI api) {
        add(api, "CardNull", type("null"));
        add(api, "CardEffectScope", object("type", nullable("string"), "referenceKey", nullable("string")));
        add(api, "CardCostLink", object("driver", text("VOLUME", "REVENUE", "FIXED"),
                "referenceBasis", text(), "referenceMonth", month()));
        add(api, "CardPaymentTerms", object("mode", text("LUMP_SUM", "INSTALLMENT"),
                "installmentMonths", integer(), "upfrontRate", type("number")));
        // Metadata may be absent in a partial draft. Known value/unit/type format errors still fail.
        add(api, "CardEffect", required(object(
                "effectId", text(), "effectRole", nullable("string"), "effectType", text(),
                "enabled", nullable("boolean"), "inputMode", text("DIRECT", "RANGE"),
                "value", nullable("number"), "valueUnit", text("KRW", "RATE"),
                "rangeMin", nullable("number"), "rangeMax", nullable("number"),
                "direction", nullable("string"), "valueOperation", nullable("string"), "rateBasis", nullable("string"),
                "scope", nullableRef("CardEffectScope"), "changeCause", nullable("string"),
                "costLink", nullableRef("CardCostLink"), "periodAnchor", nullable("string"),
                "startOffsetMonths", nullable("integer"), "durationMonths", nullable("integer"),
                "recurrence", text("NONE", "WEEKLY", "MONTHLY"), "paymentTerms", nullableRef("CardPaymentTerms"),
                "source", text(), "confirmedByUser", type("boolean")), "effectType", "inputMode", "valueUnit")
                .description("Public effect vocabulary. Missing metadata/value may persist as INCOMPLETE. New effects omit effectId; retained PATCH effects include it. SETTLEMENT_DELAY/DAY are not supported by this CRUD adapter."));

        add(api, "CardCreateRequest", required(object("kind", text("DECISION", "SHOCK"),
                "actionType", text(), "presetId", nullable("string"), "title", text(),
                "effects", array(ref("CardEffect")).minItems(1), "scheduleMode", scheduleMode(),
                "executionMonths", months(), "allowedMonths", months(), "runDurationMonths", duration(true),
                "locked", type("boolean")), "kind", "actionType", "title", "effects", "scheduleMode")
                .description("Selection draft may omit schedule arrays (treated as empty) and use runDurationMonths=null. No default monetary assumptions."));
        add(api, "CardPatchRequest", object("title", text(), "status", text("READY", "INACTIVE"),
                "locked", type("boolean"), "effects", array(ref("CardEffect")).minItems(1),
                "scheduleMode", scheduleMode(), "executionMonths", months(), "allowedMonths", months(),
                "runDurationMonths", duration(true))
                .description("All fields optional: omission preserves existing values. effects replaces the entire array. Only runDurationMonths can be cleared with null; READY is recalculated by Simulation."));
        add(api, "CardResponse", required(object("cardId", text(), "presetId", nullable("string"),
                "kind", text("DECISION", "SHOCK"), "actionType", text(), "title", text(),
                "status", text("INCOMPLETE", "READY", "INACTIVE"), "locked", type("boolean"),
                "effects", array(ref("CardEffect")), "scheduleMode", scheduleMode(),
                "executionMonths", months(), "allowedMonths", months(), "runDurationMonths", duration(true),
                "missingFields", strings(), "scenarioVersion", integer()),
                "cardId", "kind", "actionType", "title", "status", "locked", "effects", "scheduleMode",
                "executionMonths", "allowedMonths", "missingFields", "scenarioVersion"));
        presetSchemas(api);
        calculationSchemas(api);
        optimizationSchemas(api);
    }

    private static void optimizationSchemas(OpenAPI api) {
        add(api, "SimulationJobCancellation", required(object("jobId", text(), "status", text("RUNNING", "CANCELLED"),
                "cancelRequestedAt", nullable("string").format("date-time"), "cancelledAt", nullable("string").format("date-time")),
                "jobId", "status", "cancelRequestedAt", "cancelledAt"));
        add(api, "CardOptimizationApproval", required(object("source", ref("CardSource"),
                "operatingPolicy", ref("CardOperatingPolicy"), "moves", array(ref("CardTimelineMove"))),
                "source", "operatingPolicy", "moves")
                .description("Snapshot-based CARD-07 approval payload. Includes full execution rounds; never reconstruct moves from modifiedConditions."));
        add(api, "CardOptimizationCandidate", required(object("candidateId", text(), "rank", integer(),
                "selected", type("boolean"), "modifiedConditions", type("object").additionalProperties(month())),
                "candidateId", "rank", "selected", "modifiedConditions"));
        add(api, "CardOptimizationPlan", required(object("planId", text(), "perspective", text("KEEP_RESERVE", "MAX_REVENUE"),
                "duplicateAcrossProfiles", type("boolean"), "selectionReason", nullable("string"), "rank", integer(),
                "title", text(), "changes", array(required(object("field", text(), "from", months(), "to", months(), "label", text()),
                        "field", "from", "to", "label")),
                "kept", array(required(object("cardId", text(), "label", text()), "cardId", "label")),
                "simulationResultId", nullable("string"), "metrics", type("object").additionalProperties(true),
                "tradeOff", nullable("string"), "actions", strings(), "approval", nullableRef("CardOptimizationApproval")),
                "planId", "perspective", "duplicateAcrossProfiles", "rank", "title", "changes", "kept", "metrics", "actions")
                .description("Ranked candidate. plans[] holds up to 10 per perspective (rank 1–10, KEEP_RESERVE first); rank 1 is the recommendation. "
                        + "duplicateAcrossProfiles can be true only on rank 1. "
                        + "Approval may be absent/null for historical results without sufficient persisted snapshot metadata; such plans cannot be approved."));
        add(api, "CardOptimizationResult", required(object("optimizationId", text(), "scenarioId", text(),
                "scenarioVersion", integer(), "twinVersion", integer(),
                "resultState", text("OPTIMAL", "BEST_IN_REDUCED", "BEST_SO_FAR", "INFEASIBLE"), "feasible", type("boolean"),
                "generatedCandidates", integer(), "evaluatedCandidates", integer(), "rejectedByConstraint", integer(),
                "retryCount", integer(), "candidates", array(ref("CardOptimizationCandidate")), "plans", array(ref("CardOptimizationPlan")),
                "conflicts", array(required(object("constraints", strings(), "reason", text()), "constraints", "reason")),
                "minimumRelaxations", array(required(object("constraint", text(), "suggestedValue", text(), "expectedEffect", text()),
                        "constraint", "suggestedValue", "expectedEffect")),
                "goalEvaluation", nullableRef("CardGoalEvaluation"), "notice", text()),
                "optimizationId", "scenarioId", "scenarioVersion", "twinVersion", "resultState", "feasible",
                "generatedCandidates", "evaluatedCandidates", "rejectedByConstraint", "retryCount", "candidates", "plans",
                "conflicts", "minimumRelaxations", "notice"));
    }

    private static void presetSchemas(OpenAPI api) {
        add(api, "CardPresetDirectInput", required(object("effectType", text(), "valueUnit", text(),
                "amountBasis", text("TOTAL", "MONTHLY", "PER_EXECUTION", "UNRESOLVED"),
                "direction", text("INCREASE", "DECREASE", "NONE"), "rateBasis", nullable("string"),
                "required", type("boolean"), "min", nullable("integer").format("int64"), "max", nullable("integer").format("int64"),
                "defaultValue", type("null")), "effectType", "valueUnit", "amountBasis", "direction", "rateBasis", "required", "min", "max", "defaultValue")
                .description("Catalog meanings are preserved, including UNRESOLVED. null bounds are not an approved numerical range. defaultValue is always null, never an assumed user value."));
        add(api, "CardPresetEffect", required(object("effectRole", text("DIRECT", "BUTTERFLY"),
                "effectType", text(), "required", type("boolean"), "valueModes", array(text("DIRECT")),
                "valueUnit", text(), "rateBasis", nullable("string")), "effectRole", "effectType", "required", "valueModes", "valueUnit"));
        add(api, "CardPresetSchedule", required(object("modes", array(scheduleMode()),
                "monthFormat", text("YYYY-MM"), "nonContiguousAllowed", type("boolean"),
                "runDurationMonths", required(object("min", integer(), "max", integer()), "min", "max")),
                "modes", "monthFormat", "nonContiguousAllowed", "runDurationMonths"));
        add(api, "CardPreset", required(object("presetId", text(), "title", text(), "icon", text(),
                "category", text("STAFF", "FACILITY", "MARKETING", "FINANCE", "OPERATION", "EXTERNAL"),
                "kind", text("DECISION", "SHOCK"), "actionType", nullable("string"), "directInputSchema", ref("CardPresetDirectInput"),
                "effectSchemas", array(ref("CardPresetEffect")), "scheduleSchema", ref("CardPresetSchedule"),
                "relatedPresetIds", strings(), "conflictPresetIds", strings()),
                "presetId", "title", "icon", "category", "kind", "directInputSchema", "effectSchemas", "scheduleSchema", "relatedPresetIds", "conflictPresetIds"));
        add(api, "CardPresetPage", required(object("content", array(ref("CardPreset")), "page",
                required(object("number", integer(), "size", integer(), "totalElements", integer(), "totalPages", integer()),
                        "number", "size", "totalElements", "totalPages")), "content", "page"));
    }

    private static void calculationSchemas(OpenAPI api) {
        add(api, "CardOperatingPolicy", required(object("profileType", text("KEEP_RESERVE", "MAX_REVENUE"),
                "reserveRatio", nullable("number"), "basis", text("BASELINE_REVENUE", "BASELINE_NET_CASHFLOW"),
                "targetMetric", text("MONTH_END_CASH_BALANCE", "MONTH_NET_CASHFLOW"),
                "policyVersion", text("V6_20260908", "V7_20260921", "V8_20260924")),
                "profileType", "basis", "targetMetric", "policyVersion")
                .description("V8 requires reserveRatio 0.10–0.70 for both KEEP_RESERVE and MAX_REVENUE. "
                        + "V6/V7: KEEP_RESERVE requires reserveRatio 0.10–0.70; MAX_REVENUE requires null/omitted ratio. "
                        + "basis/targetMetric/policyVersion must all be V6 (BASELINE_REVENUE/MONTH_END_CASH_BALANCE/"
                        + "V6_20260908 — legacy, month-end cumulative balance) or V7/V8 (BASELINE_NET_CASHFLOW/"
                        + "MONTH_NET_CASHFLOW/V7_20260921 or V8_20260924 — monthly net cashflow reserve). New saves use V8."));
        add(api, "CardSource", required(object("scenarioVersion", integer(), "twinVersion", integer(),
                "engineVersion", text(), "policyVersion", text()), "scenarioVersion", "twinVersion", "engineVersion", "policyVersion"));
        add(api, "CardOperatingProfileRequest", required(object("operatingPolicy", ref("CardOperatingPolicy"),
                "autoPlace", type("boolean"), "expectedScenarioVersion", integer(), "expectedTwinVersion", integer()),
                "operatingPolicy", "autoPlace", "expectedScenarioVersion", "expectedTwinVersion"));
        add(api, "CardAcceptedJob", required(object("jobId", text(), "type", text("OPTIMIZATION"), "status", text()),
                "jobId", "type", "status").description("New acceptance is QUEUED; replay returns the existing Job status."));
        add(api, "CardPlacement", required(object("cardId", text(), "executionMonths", months(),
                "runDurationMonths", duration(false), "reason", text()), "cardId", "executionMonths", "runDurationMonths", "reason"));
        add(api, "CardSearchEvidence", required(object("generatedCandidates", integer(), "evaluatedCandidates", integer(),
                "rejectedByConstraint", integer(), "retryCount", integer(), "searchComplete", type("boolean"),
                "selectionBasis", text("KEEP_RESERVE", "MAX_REVENUE"),
                "resultState", text("OPTIMAL", "BEST_IN_REDUCED", "BEST_SO_FAR", "INFEASIBLE"), "reductionRounds", integer()),
                "generatedCandidates", "evaluatedCandidates", "rejectedByConstraint", "retryCount", "searchComplete", "selectionBasis", "resultState", "reductionRounds"));
        add(api, "CardGoalMonth", required(object("month", month(), "baselineRevenue", nullable("integer").format("int64"),
                "storeReserveWish", integer(), "targetBalance", integer(), "endingBalance", integer(), "shortfall", integer()),
                "month", "storeReserveWish", "targetBalance", "endingBalance", "shortfall"));
        add(api, "CardGoalEvaluation", required(object("monthly", array(ref("CardGoalMonth")), "shortfallMonthCount", integer(),
                "totalShortfall", integer(), "minimumGoalMargin", nullable("integer").format("int64"),
                "totalRevenue", nullable("integer").format("int64"), "totalOperatingResult", nullable("integer").format("int64"),
                "hardConstraintsSatisfied", nullable("boolean"), "status", text("MET", "TARGET_SHORTFALL", "INFEASIBLE", "NOT_EVALUABLE"),
                "riskResolution", text(), "limitations", strings()), "monthly", "shortfallMonthCount", "totalShortfall", "status", "riskResolution", "limitations"));
        add(api, "CardOperatingProfileResult", required(object("resultKind", text("PREVIEW"),
                "operatingPolicy", ref("CardOperatingPolicy"), "source", ref("CardSource"), "placements", array(ref("CardPlacement")),
                "goalEvaluation", ref("CardGoalEvaluation"), "searchEvidence", ref("CardSearchEvidence"),
                "scenarioVersion", integer(), "optimizationId", text()
                        .description("Present for a persisted search result; omitted when autoPlace=false evaluates the current placement.")),
                "resultKind", "operatingPolicy", "source", "placements", "goalEvaluation", "searchEvidence", "scenarioVersion"));
        add(api, "CardTimelineMove", required(object("cardId", text(), "scheduleMode", scheduleMode(),
                "executionMonths", months(), "allowedMonths", months(), "runDurationMonths", duration(false)),
                "cardId", "scheduleMode", "runDurationMonths"));
        add(api, "CardTimelineRequest", required(object("expectedScenarioVersion", integer(), "source", ref("CardSource"),
                "operatingPolicy", ref("CardOperatingPolicy"), "moves", array(ref("CardTimelineMove"))), "expectedScenarioVersion", "moves"));
        add(api, "CardTimelineCard", required(object("cardId", text(), "scheduleMode", scheduleMode(),
                "executionMonths", months(), "allowedMonths", months(), "runDurationMonths", duration(true),
                "locked", type("boolean"), "status", text("INCOMPLETE", "READY", "INACTIVE")),
                "cardId", "scheduleMode", "executionMonths", "allowedMonths", "locked", "status"));
        add(api, "CardTimelineResponse", required(object("scenarioVersion", integer(), "cards", array(ref("CardTimelineCard")),
                "missingFields", type("object").additionalProperties(strings())), "scenarioVersion", "cards", "missingFields"));
        add(api, "CardPreviewRequest", required(object("inputVersion", integer().minimum(BigDecimal.ZERO),
                "scenarioVersion", nullable("integer").minimum(BigDecimal.ONE),
                "twinVersion", nullable("integer").minimum(BigDecimal.ONE)), "inputVersion"));
        // 매출 축 두 칸은 분모가 없으면 응답에서 빠진다 — 필수가 아니다 (Spec 2026-09-27 placement-chart-tabs).
        add(api, "CardPreviewMonth", required(object("month", month(), "endingBalance", integer(), "netCashFlow", integer(),
                "baselineRevenue", nullable("integer").format("int64"), "plannedRevenue", nullable("integer").format("int64")),
                "month", "endingBalance", "netCashFlow"));
        add(api, "CardPreviewSummary", required(object("minimumBalance", integer(), "safetyMargin", integer(), "endingBalance", integer(),
                "firstCashGapAt", nullable("string"), "firstReserveBreachAt", nullable("string"), "recoveryAt", nullable("string")),
                "minimumBalance", "safetyMargin", "endingBalance")
                .description("Monthly resolution; daily date fields are unavailable and omitted."));
        add(api, "CardPreviewResponse", required(object("resultKind", text("PREVIEW"), "previewStatus", text("READY", "STALE"),
                "inputVersion", integer(), "monthly", array(ref("CardPreviewMonth")), "scenarioVersion", integer(),
                "twinVersion", integer(), "engineVersion", text(), "operatingPolicy", nullableRef("CardOperatingPolicy"),
                "goalEvaluation", nullableRef("CardGoalEvaluation"), "summary", ref("CardPreviewSummary"),
                "diffFromBaseline", required(object("minimumBalance", integer(), "endingBalance", integer()), "minimumBalance", "endingBalance"),
                "notice", text(), "computedAt", text().format("date-time")),
                "resultKind", "previewStatus", "inputVersion", "monthly", "scenarioVersion", "twinVersion", "engineVersion", "summary", "diffFromBaseline", "notice", "computedAt"));
    }

    private static void add(OpenAPI api, String name, Schema<?> schema) { api.getComponents().addSchemas(name, schema); }
    // springdoc uses OpenAPI 3.1: the serializer reads types, not the OpenAPI 3.0 type field.
    private static Schema<Object> type(String type) {
        Schema<Object> schema = new Schema<>();
        schema.setTypes(new LinkedHashSet<>(List.of(type)));
        return schema;
    }
    private static Schema<Object> nullable(String type) {
        Schema<Object> schema = new Schema<>();
        schema.setTypes(new LinkedHashSet<>(List.of(type, "null")));
        return schema;
    }
    private static Schema<String> text(String... values) {
        Schema<String> schema = new Schema<>();
        schema.setTypes(new LinkedHashSet<>(List.of("string")));
        if (values.length > 0) schema.setEnum(Arrays.asList(values));
        return schema;
    }
    private static Schema<Object> integer() { return type("integer").format("int64"); }
    private static Schema<?> ref(String name) { return new Schema<>().$ref("#/components/schemas/" + name); }
    private static Schema<?> nullableRef(String name) { return new Schema<>().anyOf(List.of(ref(name), ref("CardNull"))); }
    private static ArraySchema array(Schema<?> item) {
        ArraySchema schema = new ArraySchema().items(item);
        schema.setTypes(new LinkedHashSet<>(List.of("array")));
        return schema;
    }
    private static ArraySchema strings() { return array(text()); }
    private static Schema<String> month() { return text().pattern("^[0-9]{4}-(0[1-9]|1[0-2])$"); }
    private static ArraySchema months() { return array(month()); }
    private static Schema<String> scheduleMode() { return text("USER_SELECTED", "AUTO_PLACED"); }
    private static Schema<Object> duration(boolean nullable) {
        return (nullable ? nullable("integer") : type("integer")).minimum(BigDecimal.ONE).maximum(BigDecimal.valueOf(12));
    }
    private static Schema<Object> object(Object... entries) {
        Schema<Object> schema = type("object");
        for (int i = 0; i < entries.length; i += 2) schema.addProperty((String) entries[i], (Schema<?>) entries[i + 1]);
        return schema;
    }
    private static Schema<Object> required(Schema<Object> schema, String... names) {
        schema.setRequired(Arrays.asList(names)); return schema;
    }
    private static Content json(Schema<?> schema) { return new Content().addMediaType("application/json", new MediaType().schema(schema)); }
    private static void request(Operation operation, String schema) { operation.setRequestBody(new RequestBody().required(true).content(json(ref(schema)))); }
    private static Header header(String description) { return new Header().description(description).schema(text()); }
    private static ApiResponse response(String description, String schema) {
        ApiResponse response = new ApiResponse().description(description).addHeaderObject("X-Request-Id", header("Request trace ID"));
        if (schema != null) response.content(json(ref(schema)));
        return response;
    }
    private static ApiResponse entityResponse(String description, boolean location) {
        ApiResponse response = response(description, "CardResponse").addHeaderObject("ETag", header("Current scenario version"));
        if (location) response.addHeaderObject("Location", header("Public card URL"));
        return response;
    }
    private static void responses(Operation operation, Object... entries) {
        ApiResponses responses = new ApiResponses();
        for (int i = 0; i < entries.length; i += 2) responses.addApiResponse((String) entries[i], (ApiResponse) entries[i + 1]);
        operation.setResponses(responses);
    }
    private static void errors(Operation operation, boolean scoped) {
        operation.getResponses().addApiResponse("400", response("VALIDATION_ERROR", "ErrorResponse"));
        operation.getResponses().addApiResponse("401", response("UNAUTHORIZED", "ErrorResponse"));
        if (scoped) {
            operation.getResponses().addApiResponse("404", response("RESOURCE_NOT_FOUND (including inaccessible resources)", "ErrorResponse"));
            operation.getResponses().addApiResponse("409", response("VERSION_CONFLICT; CARD-02 may also return IDEMPOTENCY_KEY_REUSED", "ErrorResponse"));
            operation.getResponses().addApiResponse("422", response("Invalid/incomplete card inputs or placement constraints; details identify fields", "ErrorResponse"));
        }
        operation.getResponses().addApiResponse("503", response("SERVICE_UNAVAILABLE (including internal upstream 5xx)", "ErrorResponse"));
    }
    private static void requiredHeader(Operation operation, String name) {
        operation.getParameters().stream().filter(p -> "header".equals(p.getIn()) && name.equals(p.getName()))
                .forEach(p -> { p.setRequired(true); if ("Idempotency-Key".equals(name)) p.setSchema(text().format("uuid")); });
    }
}
