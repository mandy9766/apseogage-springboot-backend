package com.ssafy.apseogage.gateway.twin;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Public input allowlist. Domain validation remains Financial's responsibility. */
@JsonInclude(JsonInclude.Include.ALWAYS)
@Schema(name="TwinBaselineAssumptions",requiredProperties={"schemaVersion","effectiveFrom","effectiveTo","revenue","costs","receipts","otherPayments","confirmations"},additionalProperties=Schema.AdditionalPropertiesValue.FALSE)
public record BaselineAssumptions(Integer schemaVersion, LocalDate effectiveFrom, LocalDate effectiveTo,
        Revenue revenue, List<Cost> costs, List<Receipt> receipts, List<Payment> otherPayments,
        Confirmations confirmations, @Schema(types={"integer","null"},format="int64") Long taxReserveAmount) {
    public enum SourceScope { POS_ONLY }
    public enum Driver { FIXED, REVENUE }
    public enum State { UNKNOWN, PAID, PENDING }
    public enum Confirmation { UNKNOWN, CONFIRMED, NONE }
    public enum CashTreatment { SEPARATE_PAYMENT, WITHHELD_FROM_REVENUE }
    public enum PaymentCategory { LOAN, TAX, OTHER }
    public enum HeldCardPaymentTreatment { REPLACES_COST_OCCURRENCE, ADDITIONAL_OBLIGATION }
    public record CostOccurrence(String costId,@Schema(type="string",pattern="^[0-9]{4}-[0-9]{2}$") java.time.YearMonth accrualMonth) {}
    @Schema(name="TwinApprovedRevenue",requiredProperties={"sourceScope","acceptedPartialHistory","seasonality","confirmedClosedDates"},additionalProperties=Schema.AdditionalPropertiesValue.FALSE)
    public record Revenue(SourceScope sourceScope, Boolean acceptedPartialHistory, @Schema(types={"number","null"}) BigDecimal monthlyGrowthRate,
        Map<Integer,BigDecimal> seasonality, List<LocalDate> confirmedClosedDates,
        @Schema(implementation=Object.class,anyOf={CurrentDay.class,TwinResponses.NullValue.class}) CurrentDay currentDay) {}
    @Schema(name="TwinCurrentDayApproval",requiredProperties={"date","remainingRevenue"},additionalProperties=Schema.AdditionalPropertiesValue.FALSE)
    public record CurrentDay(LocalDate date, Long remainingRevenue) {}
    @Schema(name="TwinApprovedCost",requiredProperties={"id","category","driver","effectiveFrom","effectiveTo","paymentDay","paymentMonthOffset","currentMonthPayment","cashTreatment"},additionalProperties=Schema.AdditionalPropertiesValue.FALSE)
    public record Cost(String id,String category,Driver driver,@Schema(types={"integer","null"},format="int64") Long amount,
        @Schema(types={"number","null"}) BigDecimal rate,LocalDate effectiveFrom,
        LocalDate effectiveTo,@Schema(types={"string","null"}) String replacesRecurringPatternId,Integer paymentDay,Integer paymentMonthOffset,
        State currentMonthPayment,CashTreatment cashTreatment) {}
    @Schema(name="TwinApprovedReceipt",requiredProperties={"id","share","delayDays","feeRate"},additionalProperties=Schema.AdditionalPropertiesValue.FALSE)
    public record Receipt(String id,BigDecimal share,Integer delayDays,BigDecimal feeRate) {}
    @Schema(name="TwinApprovedPayment",requiredProperties={"id","category","amount","dueDate","state"},additionalProperties=Schema.AdditionalPropertiesValue.FALSE)
    public record Payment(String id,PaymentCategory category,Long amount,LocalDate dueDate,State state,
        @Schema(types={"string","null"}) String replacesSourceKey,
        @Schema(types={"string","null"}) String heldCardEvidenceKey,
        @Schema(implementation=Object.class,anyOf={CostOccurrence.class,TwinResponses.NullValue.class}) CostOccurrence replacesCostOccurrence,
        HeldCardPaymentTreatment heldCardPaymentTreatment) {
        public Payment(String id,PaymentCategory category,Long amount,LocalDate dueDate,State state,String replacesSourceKey) {
            this(id,category,amount,dueDate,state,replacesSourceKey,null,null,null);
        }
    }
    @Schema(name="TwinApprovalConfirmations",requiredProperties={"operatingCosts","receipts","debtPayments","taxPayments","otherPayments","cashScope","reconciliation"},additionalProperties=Schema.AdditionalPropertiesValue.FALSE)
    public record Confirmations(Confirmation operatingCosts,Confirmation receipts,Confirmation debtPayments,
        Confirmation taxPayments,Confirmation otherPayments,Confirmation cashScope,Confirmation reconciliation) {}
}
