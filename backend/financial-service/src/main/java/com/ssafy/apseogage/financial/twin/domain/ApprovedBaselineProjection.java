package com.ssafy.apseogage.financial.twin.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

public record ApprovedBaselineProjection(BaselineProjection projection, List<FutureCash> futureCash, Readiness readiness) {
    public ApprovedBaselineProjection {
        Objects.requireNonNull(projection); futureCash = List.copyOf(futureCash); Objects.requireNonNull(readiness);
    }
    /** Remaining at the frozen asOf, including confirmed pending payments on that local date. */
    public record FutureCash(String sourceKey, LocalDate dueDate, String direction, long amount, String category) {
        public FutureCash {
            Objects.requireNonNull(sourceKey); Objects.requireNonNull(dueDate); Objects.requireNonNull(category);
            ApprovedBaselineAssumptions.require("IN".equals(direction) || "OUT".equals(direction), "Invalid cash direction");
            ApprovedBaselineAssumptions.money(amount);
        }
    }
    public record Readiness(boolean monthly, boolean daily, List<String> limitations) {
        public Readiness { limitations = List.copyOf(limitations); }
    }
}
