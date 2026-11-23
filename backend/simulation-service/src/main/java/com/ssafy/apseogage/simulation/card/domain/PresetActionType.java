package com.ssafy.apseogage.simulation.card.domain;

/** Existing ERD action types. Unknown meanings stay unavailable, never CUSTOM by default. */
public final class PresetActionType {
    private PresetActionType() {}
    public static String of(String presetId) {
        if (presetId == null) return null;
        return switch (presetId) {
            case "hire-staff", "hire-part-timer" -> "EMPLOYEE_HIRING";
            case "buy-coffee-machine" -> "EQUIPMENT_PURCHASE";
            case "interior-renovation" -> "INTERIOR";
            case "run-ads" -> "ADVERTISING";
            case "repay-loan" -> "LOAN_PREPAYMENT";
            case "take-loan" -> "LOAN_DRAWDOWN";
            case "raise-price" -> "PRICE_CHANGE";
            case "renegotiate-rent", "change-supplier", "raise-pay", "use-outsourcing",
                 "rent-equipment", "tidy-insurance-tax", "bulk-purchase", "improve-inventory" -> "COST_STRUCTURE_CHANGE";
            case "change-work-hours" -> "OPERATING_HOURS";
            case "expand-store", "maintenance" -> "INTERIOR";
            case "join-delivery-app" -> "ADVERTISING";
            case "launch-new-menu" -> "CUSTOM";
            case "membership-coupon" -> "PRICE_CHANGE";
            case "revenue-drop" -> "SALES_DROP";
            case "material-price-rise" -> "MATERIAL_COST_RISE";
            case "settlement-delay" -> "SETTLEMENT_DELAY";
            case "sudden-expense" -> "EMERGENCY_EXPENSE";
            default -> null;
        };
    }
}
