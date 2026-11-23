package com.ssafy.apseogage.simulation.card.domain;

import java.time.*;
import java.util.List;
import lombok.Builder;

/** Internal storage snapshot, using explicit database codes. Never a public HTTP DTO. */
@Builder(toBuilder = true)
public record CardSnapshot(
        String cardId,
        String presetId,
        String category,
        String kind,
        String actionType,
        String title,
        String status,
        String source,
        boolean locked,
        boolean enabled,
        boolean userConfirmed,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        String scheduleMode,
        String creationMethod,
        String aiImpactSummary,
        String aiSummaryStatus,
        LocalDate allowedMonthStart,
        LocalDate allowedMonthEnd,
        String guidanceSnapshot,
        Integer runDurationMonths,
        List<CardEffectSnapshot> effects, List<ExecutionMonth> executionMonths, List<AllowedMonth> allowedMonths) {
    public CardSnapshot {
        effects = effects == null ? List.of() : List.copyOf(effects);
        executionMonths = executionMonths == null ? List.of() : List.copyOf(executionMonths);
        allowedMonths = allowedMonths == null ? List.of() : List.copyOf(allowedMonths);
    }
    /**
     * 중복을 없애고 정렬한 실행 월. 카드 효과 전개의 앵커가 된다.
     *
     * <p>정렬·중복 제거를 호출자마다 따로 하면 순서가 갈려 결정론(NFR-001)이 깨진다.
     */
    public List<YearMonth> distinctExecutionMonths() {
        return executionMonths.stream().map(ExecutionMonth::month).distinct().sorted().toList();
    }

    /**
     * <b>이 카드를 계산에 넣는가</b> — 편집기 미리보기(CARD-08)와 최종 실행(SIM-01)이
     * <b>반드시 같은 판정을 써야 한다.</b> 두 경로가 다른 카드를 고르면 사장님이 편집기에서 본
     * 12개월과 실행 결과 숫자가 갈린다 (FR-SIM-019, BR-028).
     *
     * <p>규칙은 둘뿐이다.
     * <ul>
     *   <li>{@code enabled=false}(사용자가 꺼 둔 카드)는 뺀다 — "값 보존·계산 제외"(FR-SCN-009)
     *   <li>확정된 실행 월이 하나도 없으면 뺀다 — 월을 임의로 고르지 않는다(BR-047)
     * </ul>
     *
     * <p><b>이 판정을 호출자 쪽에 복사해 쓰지 않는다.</b> 실제로 그렇게 갈라져 사고가 났다
     * (BE-025-1 REVIEW HIGH-1): 최종 실행에만 {@code enabled} 필터가 있어 꺼 둔 카드가
     * 미리보기 그래프에만 반영됐다. 기준을 바꿀 일이 생기면 <b>여기 한 곳만</b> 고친다.
     */
    public boolean executableInCalculation() {
        return enabled && !distinctExecutionMonths().isEmpty();
    }

    /** Optimization may assign a month to an active delegated card before it has a saved execution month. */
    public boolean eligibleForOptimization() {
        return executableInCalculation() || (enabled && !locked && "AUTO_PLACED".equals(scheduleMode));
    }

    public record ExecutionMonth(YearMonth month, String selectionSource, boolean confirmed,
            OffsetDateTime confirmedAt, String placementReason, int displayOrder, OffsetDateTime createdAt) {}
    public record AllowedMonth(YearMonth month, OffsetDateTime createdAt) {}
}
