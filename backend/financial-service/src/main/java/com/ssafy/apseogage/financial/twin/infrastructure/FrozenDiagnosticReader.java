package com.ssafy.apseogage.financial.twin.infrastructure;

import com.ssafy.apseogage.financial.twin.domain.*;
import java.util.Objects;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** Adds absent aggregates from this version's frozen observations, without changing persisted history. */
public final class FrozenDiagnosticReader {
    private final ObjectMapper mapper;
    public FrozenDiagnosticReader(ObjectMapper mapper) { this.mapper = mapper; }

    public BaselineProjection read(String forecast, String input, int schemaVersion) {
        var tree = mapper.readTree(forecast);
        var projection = mapper.treeToValue(tree, BaselineProjection.class);
        var diagnostic = tree.path("diagnostic");
        if (diagnostic.has("monthlyAverageNetCashFlow") && diagnostic.has("monthlyAverageCashOutByCategory"))
            return projection;
        if (input == null) return projection;
        try {
            var evidence = mapper.readTree(input);
            if (schemaVersion == 2 || schemaVersion == 3) evidence = evidence.path("observation");
            if (!evidence.path("actualCash").isArray() || !evidence.path("completeCashMonths").isArray()
                    || !evidence.path("asOf").isTextual()) return projection;
            var frozen = mapper.treeToValue(evidence, BaselineInput.class);
            if (!frozen.asOf().equals(projection.forecastBasis().asOf())) return projection;
            var derived = new BaselineAssembler().diagnostic(frozen);
            var saved = projection.diagnostic();
            // Never attach a differently scoped window or coverage to an existing report.
            if (!derived.completedComparisonMonths().equals(saved.completedComparisonMonths())
                    || derived.eligibleMonthCount() != saved.eligibleMonthCount()
                    || !Objects.equals(derived.monthlyAverageCashIn(), saved.monthlyAverageCashIn())
                    || !Objects.equals(derived.monthlyAverageCashOut(), saved.monthlyAverageCashOut())) return projection;
            var fields = (ObjectNode) diagnostic;
            if (!fields.has("monthlyAverageNetCashFlow"))
                fields.set("monthlyAverageNetCashFlow", mapper.valueToTree(derived.monthlyAverageNetCashFlow()));
            if (!fields.has("monthlyAverageCashOutByCategory"))
                fields.set("monthlyAverageCashOutByCategory", mapper.valueToTree(derived.monthlyAverageCashOutByCategory()));
            return mapper.treeToValue(tree, BaselineProjection.class);
        } catch (tools.jackson.core.JacksonException | IllegalArgumentException | ArithmeticException | NullPointerException unavailableEvidence) {
            // Legacy evidence may be incomplete. Preserve unknown values rather than infer zero.
            return projection;
        }
    }
}
