package com.ssafy.apseogage.financial.twin.infrastructure;

import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Runs only during explicit version creation in its repeatable-read transaction. */
@Repository
public class BaselineInputReader {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    /** 평균 창 base-12 .. base-1 의 길이. cashCoverage 판정과 후보 순회가 같은 값을 써야 한다. */
    private static final int AVERAGING_MONTHS = 12;
    private final JdbcClient jdbc;
    private final TwinSnapshotReader snapshots;
    private final PlannedCashSnapshotReader planned;
    private final BaselineEvidenceReader evidence;
    public BaselineInputReader(JdbcClient jdbc, TwinSnapshotReader snapshots, PlannedCashSnapshotReader planned, BaselineEvidenceReader evidence) {
        this.jdbc = jdbc; this.snapshots = snapshots; this.planned = planned; this.evidence=evidence;
    }

    public BaselineInput read(long versionId, TwinScope scope, Instant asOf, long currentCash, boolean hasNoAccount) {
        return read(versionId,scope,asOf,currentCash,hasNoAccount,false);
    }

    public BaselineInput read(long versionId, TwinScope scope, Instant asOf, long currentCash, boolean hasNoAccount,boolean approved) {
        var limitations = new LinkedHashSet<String>(List.of("POS_ALL_CHANNEL_COVERAGE_UNKNOWN", "POS_DELIVERY_OVERLAP_UNPROVEN_POS_ONLY",
                "POS_DATE_IS_NOT_INTRADAY_COVERAGE", "OPERATING_COST_COVERAGE_UNKNOWN", "COST_PAYMENT_TERMS_UNKNOWN",
                "CASH_RECONCILIATION_AND_COVERAGE_UNKNOWN", "DEBT_AND_TAX_SCHEDULE_UNKNOWN"));
        if (hasNoAccount) limitations.add("NO_VERIFIED_CASH_ACCOUNT");
        var pos = pos(scope, asOf);
        var sourceEvidence=evidence.read(scope,asOf);
        var verifiedDays=new HashSet<>(sourceEvidence.posCompleteDays());
        Instant attestedAt=sourceEvidence.origins().stream().map(BaselineEvidence.Origin::observedAt).max(Instant::compareTo).orElse(Instant.MIN);
        // 사용자 POS 파일은 적재 완료(SUCCEEDED)가 그 행들의 진술이다 (Spec 2026-09-25-pos-file-revenue-coverage).
        var fileRows = posFileRows(scope, asOf);
        var fileRowIds = fileRows.stream().map(PosFileRow::posId).collect(java.util.stream.Collectors.toSet());
        var fileDays = pos.stream().filter(p -> fileRowIds.contains(p.id())).map(PosObservation::date).collect(java.util.stream.Collectors.toSet());
        var days = new ArrayList<>(normalize(pos, limitations).stream().map(day->new RevenueForecaster.SalesDay(day.date(),day.revenue(),
                verifiedDays.contains(day.date()) || fileDays.contains(day.date()),day.open(),day.knownAt().isAfter(attestedAt)?day.knownAt():attestedAt)).toList());
        days.addAll(closedFileDays(pos, fileRows, limitations));
        days.sort(Comparator.comparing(RevenueForecaster.SalesDay::date));
        var heldCards=heldCards(scope,asOf);
        if(heldCards.stream().anyMatch(HeldCardEvidence::unpaid)) limitations.add("HELD_CARD_RECONCILIATION_UNCONFIRMED");
        var origins=origins(pos,days);
        heldCards.stream().map(h->new com.ssafy.apseogage.financial.importfile.domain.ImportProvenance(
                h.provenance(),h.datasetVersion(),h.manifestHash())).distinct().forEach(origins::add);
        var assumptions = approved?List.<Assumption>of():assumptions(scope, versionId, asOf);
        var costs = new ArrayList<CostComponent>();
        var recurring = snapshots.recurringFlows(versionId);
        for (var row : recurring) {
            if (!"OUT".equals(row.direction()) || !"MONTHLY".equals(row.frequency()) || row.intervalValue() != 1
                    || row.effectiveFrom() == null || row.amount() < 0) { limitations.add("UNSUPPORTED_RECURRING_COST"); continue; }
            // A recurring payment does not attest supply consumption, lease principal, or total cost coverage.
            costs.add(new CostComponent(row.publicId(), Driver.FIXED, row.category(), row.amount(), null,
                    row.effectiveFrom(), row.effectiveTo(), "CONFIRMED_RECURRING"));
        }
        var material = assumptions.stream().filter(a -> "MATERIAL_COST_RATE".equals(a.type())
                && "RATE".equals(a.valueType()) && "USER_APPROVED".equals(a.source()) && a.createdBy() != null
                && a.rate() != null && a.rate().signum() >= 0 && a.rate().compareTo(java.math.BigDecimal.ONE) <= 0
                && a.effectiveFrom() != null && a.effectiveTo() != null && !a.effectiveTo().isBefore(a.effectiveFrom())).toList();
        for (var row : assumptions) if (!material.contains(row)) limitations.add("UNSUPPORTED_OR_UNAPPROVED_ASSUMPTION");
        for (var row : material) {
            boolean conflict = material.stream().anyMatch(other -> other.id() != row.id()
                    && !other.effectiveFrom().isAfter(row.effectiveTo()) && !row.effectiveFrom().isAfter(other.effectiveTo()));
            if (conflict) { limitations.add("CONFLICTING_MATERIAL_COST_ASSUMPTIONS"); continue; }
            costs.add(new CostComponent("assumption_" + row.id(), Driver.REVENUE, "MATERIAL_COST", null,
                    row.rate(), row.effectiveFrom().atZone(SEOUL).toLocalDate(), row.effectiveTo().atZone(SEOUL).toLocalDate(), row.source()));
        }
        var actual = jdbc.sql("""
                SELECT source_cash_flow_event_id,occurred_at,direction,amount,category,source_type,source_public_id
                FROM financial.financial_twin_cash_flow WHERE twin_version_id=:id AND flow_status='OBSERVED'
                  AND affects_cash_balance=true AND occurred_at <= :asOf
                  AND source_known_at <= :asOf
                  AND (category IS NULL OR category<>'INTERNAL_TRANSFER')
                ORDER BY occurred_at,source_cash_flow_event_id
                """).param("id", versionId).param("asOf", at(asOf)).query((rs,n) -> new ActualCash(
                        rs.getString(7), instant(rs.getObject(2, OffsetDateTime.class)), rs.getString(3), rs.getLong(4), rs.getString(5), rs.getString(6))).list();
        var expected = jdbc.sql("""
                SELECT source_cash_flow_event_id,direction,amount,expected_at,reconciliation_status,source_public_id
                FROM financial.financial_twin_cash_flow WHERE twin_version_id=:id AND flow_status='EXPECTED'
                  AND (:approved OR expected_at > :asOf) AND amount >= 0 AND affects_cash_balance=true
                  AND source_known_at <= :asOf
                  AND (category IS NULL OR category<>'INTERNAL_TRANSFER') ORDER BY expected_at,source_cash_flow_event_id
                """).param("id", versionId).param("asOf", at(asOf)).param("approved",approved).query((rs,n) -> new ScheduledCash(
                        rs.getString(6), rs.getString(2), rs.getLong(3), instant(rs.getObject(4, OffsetDateTime.class)),
                        rs.getString(5) == null ? Reconciliation.UNKNOWN : Reconciliation.valueOf(rs.getString(5)))).list();
        var scheduled = new ArrayList<>(expected);
        scheduled.addAll(planned.read(versionId, asOf));
        var completeCash = completeCashMonths(scope, asOf);
        // Coverage 는 출처의 진술이다 — 행이 존재한다는 사실로 판정하지 않는다 (BaselineInput 계약).
        //  매출: 예보기가 이미 내리는 판정(90일 이상 · 구간에 구멍 없음)을 그대로 쓴다. FR-TWIN-008 의 3개월 경계다.
        //  비용: 진술할 수집 구간이 없다. 사용자가 TWIN-04 로 가정을 확인 저장한 것을 그 진술로 본다
        //        (approved). 확인 전에는 비용을 안다고 말하지 않는다.
        //  현금: 평균 창 12개월이 전부 완전할 때만 인정한다. 부분 인정하지 않는다.
        return new BaselineInput(asOf, scope.businessId(), scope.storeId(), currentCash,
                hasNoAccount ? Coverage.INCOMPLETE : Coverage.AVAILABLE, pos, days, costs, assumptions, settlementTerms(scope, asOf),
                actual, scheduled,
                RevenueForecaster.sufficientHistory(asOf, days) ? Coverage.AVAILABLE : Coverage.INCOMPLETE,
                approved ? Coverage.AVAILABLE : Coverage.INCOMPLETE,
                completeCash.size() == AVERAGING_MONTHS ? Coverage.AVAILABLE : Coverage.INCOMPLETE,
                completeCash, recurring.size(), List.copyOf(limitations),DataProvenance.from(origins),heldCards);
    }

    /**
     * 월평균에 쓸 수 있는 달 — 수집 구간이 그 달을 <b>통째로</b> 덮은 달만 돌려준다.
     *
     * <p>거래가 있다는 사실로 판정하지 않는다. {@code BaselineInput} 이 요구하는 대로
     * 출처가 진술한 수집 구간({@code collection_start_at}/{@code collection_end_at})만 본다.
     * 그래서 조용한 달은 "누락" 이 아니라 "실제로 적었다" 로 남는다.
     *
     * <p>덮지 않은 달을 넣으면 평균이 실제보다 낮아진다 — 9월 9일부터 수집한 달을 한 달치로
     * 세면 8일치 매출이 빠진 채 분모만 1이 는다. 이 서비스는 "언제 돈이 부족한가" 를 계산하므로
     * 버는 돈이 낮게 잡히면 위험을 과장한다.
     *
     * <p>구간을 병합하지 않는다. 한 소스가 그 달을 통째로 덮어야 한다. 반쪽씩 가진 두 소스를
     * 합쳐 인정하는 쪽이 이론상 더 많은 달을 살리지만, 보수적으로 빼는 것은 남은 달의 평균을
     * 왜곡하지 않는다.
     */
    private List<YearMonth> completeCashMonths(TwinScope scope, Instant asOf) {
        var windows = jdbc.sql("""
                SELECT collection_start_at, collection_end_at
                  FROM financial.data_source
                 WHERE business_id = :businessId
                   AND store_id IS NOT DISTINCT FROM CAST(:storeId AS BIGINT)
                   AND source_type = 'BANK_ACCOUNT'
                   AND connection_status IN ('CONNECTED','PARTIAL')
                   AND collection_start_at IS NOT NULL AND collection_end_at IS NOT NULL
                """).param("businessId", scope.businessId()).param("storeId", scope.storeId())
                .query((rs, n) -> new Instant[] { instant(rs.getObject(1, OffsetDateTime.class)),
                        instant(rs.getObject(2, OffsetDateTime.class)) }).list();
        if (windows.isEmpty()) return List.of();

        var base = YearMonth.from(asOf.atZone(SEOUL));
        var complete = new ArrayList<YearMonth>();
        // base-12 .. base-1 — BaselineAssembler 가 평균에 쓰는 completed 창과 같은 범위다.
        // base(이번 달)는 아직 끝나지 않아 후보가 아니다.
        for (int i = AVERAGING_MONTHS; i >= 1; i--) {
            var month = base.minusMonths(i);
            Instant from = month.atDay(1).atStartOfDay(SEOUL).toInstant();
            Instant to = month.plusMonths(1).atDay(1).atStartOfDay(SEOUL).toInstant();
            // 아직 끝나지 않은 달은 애초에 후보가 아니다 (i>=1 이라 base 는 제외돼 있다).
            if (to.isAfter(asOf)) continue;
            for (var window : windows) {
                if (!window[0].isAfter(from) && !window[1].isBefore(to)) { complete.add(month); break; }
            }
        }
        return List.copyOf(complete);
    }

    private List<com.ssafy.apseogage.financial.importfile.domain.ImportProvenance> origins(List<PosObservation> pos,List<RevenueForecaster.SalesDay> days) {
        var result=new ArrayList<com.ssafy.apseogage.financial.importfile.domain.ImportProvenance>();
        var usedDates=days.stream().map(RevenueForecaster.SalesDay::date).collect(java.util.stream.Collectors.toSet());
        var groups=pos.stream().collect(java.util.stream.Collectors.groupingBy(r->r.storeId()+":"+r.date()+":"+r.paymentMethod()));
        var used=groups.values().stream().filter(g->{var r=g.getFirst();return !r.excluded() && usedDates.contains(r.date())
            && g.stream().allMatch(x->x.revenue()==r.revenue() && x.open()==r.open() && x.excluded()==r.excluded() && x.oneTime()==r.oneTime());})
            .flatMap(Collection::stream).toList();
        if(used.stream().anyMatch(p->p.sourceRecordId()==null)) result.add(com.ssafy.apseogage.financial.importfile.domain.ImportProvenance.unknown());
        var ids=used.stream().map(PosObservation::sourceRecordId).filter(Objects::nonNull).distinct().toList();
        if(!ids.isEmpty()) result.addAll(jdbc.sql("""
            SELECT COALESCE(f.provenance_kind,'UNKNOWN'),f.dataset_version,f.manifest_hash
            FROM financial.source_record s LEFT JOIN financial.import_file f ON f.import_file_id=s.import_file_id
              AND f.business_id=s.business_id AND f.store_id=s.store_id
            WHERE s.source_record_id IN (:ids)
            """).param("ids",ids).query((rs,n)->new com.ssafy.apseogage.financial.importfile.domain.ImportProvenance(rs.getString(1),rs.getString(2),rs.getString(3))).list());
        return result;
    }

    List<HeldCardEvidence> heldCards(TwinScope scope,Instant asOf) {
        return jdbc.sql("""
            SELECT r.evidence_public_id,d.public_id,s.record_type,
              COALESCE(r.projection->>'amount',r.projection->>'totalAmount')::bigint amount,
              COALESCE(r.projection->>'date',r.projection->>'billingDate')::date evidence_date,
              r.projection->>'status' status,COALESCE((r.projection->>'billed')::boolean,false) billed,
              COALESCE(r.projection->>'paymentStatus',r.projection->>'status') payment_status,
              l.provenance,l.dataset_version,l.manifest_hash
            FROM financial.source_record s JOIN financial.data_source d ON d.data_source_id=s.data_source_id
            JOIN financial.held_card_link l ON l.data_source_id=d.data_source_id AND l.business_id=d.business_id
            JOIN LATERAL (SELECT * FROM financial.held_card_evidence_revision h
              WHERE h.source_record_id=s.source_record_id AND h.data_source_id=s.data_source_id AND h.observed_at<=:asOf
              ORDER BY h.observed_at DESC,h.revision_id DESC LIMIT 1) r ON true
            WHERE s.business_id=:business AND d.business_id=:business AND s.store_id=d.store_id
              AND (CAST(:store AS BIGINT) IS NULL OR s.store_id=:store)
              AND s.record_type IN ('HELD_CARD_TRANSACTION','HELD_CARD_BILL')
            ORDER BY r.evidence_public_id
            """).param("business",scope.businessId()).param("store",scope.storeId()).param("asOf",at(asOf))
            .query((rs,n)->new HeldCardEvidence(rs.getString(1),rs.getString(2),"HELD_CARD_BILL".equals(rs.getString(3))?"BILL":"TRANSACTION",
                rs.getLong(4),rs.getObject(5,LocalDate.class),rs.getString(6),rs.getBoolean(7),rs.getString(8),
                rs.getString(9),rs.getString(10),rs.getString(11))).list();
    }

    private List<PosObservation> pos(TwinScope scope, Instant asOf) {
        return jdbc.sql("""
                SELECT p.pos_daily_sales_id,p.data_source_id,p.source_record_id,p.store_id,p.sales_date,p.payment_method,
                    p.net_sales_amount,p.is_business_day,COALESCE(e.is_excluded,false) excluded,COALESCE(e.is_one_time,false) one_time,
                    GREATEST(p.created_at,p.updated_at,s.received_at,s.updated_at,e.created_at,e.updated_at) known_at
                FROM financial.pos_daily_sales p LEFT JOIN financial.source_record s ON s.source_record_id=p.source_record_id
                LEFT JOIN financial.cash_flow_event e ON e.source_record_id=p.source_record_id AND e.event_type='POS_SALE'
                    AND e.business_id=p.business_id AND e.store_id=p.store_id
                WHERE p.business_id=:business AND (CAST(:store AS BIGINT) IS NULL OR p.store_id=:store)
                  AND p.sales_date <= :today AND p.sales_date >= :from
                  AND GREATEST(p.created_at,p.updated_at,s.received_at,s.updated_at,e.created_at,e.updated_at) <= :asOf
                ORDER BY p.sales_date,p.store_id,p.payment_method,p.pos_daily_sales_id
                """).param("business", scope.businessId()).param("store", scope.storeId()).param("asOf", at(asOf))
                .param("today", asOf.atZone(SEOUL).toLocalDate()).param("from", YearMonth.from(asOf.atZone(SEOUL)).minusMonths(24).atDay(1))
                .query((rs,n) -> new PosObservation(rs.getLong(1),rs.getLong(2),(Long)rs.getObject(3),rs.getLong(4),rs.getObject(5,LocalDate.class),
                        rs.getString(6),rs.getLong(7),rs.getBoolean(8),rs.getBoolean(9),rs.getBoolean(10),instant(rs.getObject(11,OffsetDateTime.class)))).list();
    }

    private record PosFileRow(long posId, long fileId, boolean clean, Instant completedAt) {}

    /** 적재가 끝난 사용자 POS 파일의 행. TEST_FIXTURE 는 시드 대조(BaselineEvidenceReader)가 판정한다. */
    private List<PosFileRow> posFileRows(TwinScope scope, Instant asOf) {
        return jdbc.sql("""
                SELECT p.pos_daily_sales_id,f.import_file_id,f.invalid_row_count=0,f.completed_at
                FROM financial.pos_daily_sales p
                JOIN financial.source_record s ON s.source_record_id=p.source_record_id AND s.business_id=p.business_id
                JOIN financial.import_file f ON f.import_file_id=s.import_file_id AND f.business_id=p.business_id
                    AND f.store_id IS NOT DISTINCT FROM p.store_id
                WHERE p.business_id=:business AND (CAST(:store AS BIGINT) IS NULL OR p.store_id=:store)
                  AND f.file_type='POS_SALES' AND f.provenance_kind IN ('USER_FILE','UNKNOWN')
                  AND f.status='SUCCEEDED' AND f.completed_at<=:asOf
                ORDER BY p.pos_daily_sales_id
                """).param("business", scope.businessId()).param("store", scope.storeId()).param("asOf", at(asOf))
                .query((rs,n) -> new PosFileRow(rs.getLong(1), rs.getLong(2), rs.getBoolean(3), instant(rs.getObject(4, OffsetDateTime.class)))).list();
    }

    /**
     * 오류 행 없는 파일의 기간(첫 날~마지막 날) 안에서 POS 행이 하나도 없는 날은 휴무다.
     * 원본 행이 있는 날(충돌·제외로 정규화에서 빠진 날 포함)은 채우지 않는다. 기간 밖은 여전히 모르는 날이다.
     */
    private List<RevenueForecaster.SalesDay> closedFileDays(List<PosObservation> pos, List<PosFileRow> fileRows, Set<String> limitations) {
        var dates = pos.stream().collect(java.util.stream.Collectors.toMap(PosObservation::id, PosObservation::date));
        var observed = new HashSet<>(dates.values());
        var closed = new TreeMap<LocalDate,Instant>();
        var byFile = fileRows.stream().filter(PosFileRow::clean).filter(r -> dates.containsKey(r.posId()))
                .collect(java.util.stream.Collectors.groupingBy(PosFileRow::fileId));
        for (var rows : byFile.values()) {
            var first = rows.stream().map(r -> dates.get(r.posId())).min(Comparator.naturalOrder()).orElseThrow();
            var last = rows.stream().map(r -> dates.get(r.posId())).max(Comparator.naturalOrder()).orElseThrow();
            var completedAt = rows.getFirst().completedAt();
            for (var date = first; !date.isAfter(last); date = date.plusDays(1))
                if (!observed.contains(date)) closed.merge(date, completedAt, (a, b) -> a.isAfter(b) ? a : b);
        }
        if (!closed.isEmpty()) limitations.add("POS_FILE_GAP_ASSUMED_CLOSED");
        return closed.entrySet().stream().map(e -> new RevenueForecaster.SalesDay(e.getKey(), 0, true, false, e.getValue())).toList();
    }

    private List<RevenueForecaster.SalesDay> normalize(List<PosObservation> rows, Set<String> limitations) {
        var grouped = new LinkedHashMap<String,List<PosObservation>>();
        for (var row : rows) grouped.computeIfAbsent(row.storeId() + ":" + row.date() + ":" + row.paymentMethod(), k -> new ArrayList<>()).add(row);
        var days = new TreeMap<LocalDate,List<PosObservation>>();
        for (var group : grouped.values()) {
            var row = group.getFirst();
            boolean conflict = group.stream().anyMatch(r -> r.revenue()!=row.revenue() || r.open()!=row.open()
                    || r.excluded()!=row.excluded() || r.oneTime()!=row.oneTime());
            if (conflict) { limitations.add("AMBIGUOUS_DUPLICATE_POS_DAY_CHANNEL"); continue; }
            if (group.size()>1) limitations.add("DUPLICATE_POS_DAY_CHANNEL_COLLAPSED");
            if (row.excluded()) { limitations.add("EXCLUDED_POS_OBSERVATIONS"); continue; }
            days.computeIfAbsent(row.date(), k -> new ArrayList<>()).add(row);
        }
        var out = new ArrayList<RevenueForecaster.SalesDay>();
        for (var entry : days.entrySet()) {
            long amount=0; boolean open=false, oneTime=false; Instant known=Instant.MIN;
            for (var row : entry.getValue()) {
                amount=Math.addExact(amount,row.revenue()); open |= row.open(); oneTime |= row.oneTime();
                if (row.knownAt().isAfter(known)) known=row.knownAt();
            }
            // Preserve observed actuals; exclude the entire contaminated day from training conservatively.
            if (oneTime) limitations.add("ONE_TIME_POS_DAY_EXCLUDED_FROM_TRAINING");
            out.add(new RevenueForecaster.SalesDay(entry.getKey(),amount,false,open && !oneTime,known));
        }
        return List.copyOf(out);
    }

    private List<Assumption> assumptions(TwinScope scope, long current, Instant asOf) {
        return jdbc.sql("""
                SELECT a.* FROM financial.financial_twin_assumption a
                JOIN financial.financial_twin_version v ON v.twin_version_id=a.twin_version_id
                JOIN financial.financial_twin t ON t.financial_twin_id=v.financial_twin_id
                WHERE t.business_id=:business AND t.store_id IS NOT DISTINCT FROM CAST(:store AS BIGINT)
                  AND a.twin_version_id<>:current AND v.as_of_at<=:asOf AND a.created_at<=:asOf
                ORDER BY a.twin_assumption_id
                """).param("business",scope.businessId()).param("store",scope.storeId()).param("current",current).param("asOf",at(asOf))
                .query((rs,n)->new Assumption(rs.getLong("twin_assumption_id"),rs.getLong("twin_version_id"),rs.getString("assumption_type"),
                        rs.getString("value_type"),(Long)rs.getObject("amount_value"),rs.getBigDecimal("rate_value"),rs.getString("text_value"),instant(rs.getObject("effective_from",OffsetDateTime.class)),
                        instant(rs.getObject("effective_to",OffsetDateTime.class)),rs.getString("assumption_source"),instant(rs.getObject("created_at",OffsetDateTime.class)),
                        (Long)rs.getObject("created_by_user_id"))).list();
    }
    private List<SettlementTerms> settlementTerms(TwinScope scope, Instant asOf) {
        return jdbc.sql("""
                SELECT store_id,pos_source_id,bank_source_id,version,status,approved_rate,approved_lag_days,decided_at,decided_by
                FROM financial.settlement_assumption WHERE business_id=:business
                  AND (CAST(:store AS BIGINT) IS NULL OR store_id=:store) AND decided_at<=:asOf
                ORDER BY store_id,pos_source_id,bank_source_id
                """).param("business",scope.businessId()).param("store",scope.storeId()).param("asOf",at(asOf))
                .query((rs,n)->new SettlementTerms(rs.getLong(1),rs.getLong(2),rs.getLong(3),rs.getLong(4),rs.getString(5),rs.getBigDecimal(6),
                        (Integer)rs.getObject(7),instant(rs.getObject(8,OffsetDateTime.class)),(Long)rs.getObject(9))).list();
    }
    static OffsetDateTime at(Instant instant) { return instant.atOffset(ZoneOffset.UTC); }
    static Instant instant(OffsetDateTime at) { return at == null ? null : at.toInstant(); }
}
