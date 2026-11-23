package com.ssafy.apseogage.financial.twin.application;

import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.Coverage;
import com.ssafy.apseogage.financial.twin.domain.BaselineProjection;
import com.ssafy.apseogage.financial.twin.domain.RecurringNextExpectedAt;
import com.ssafy.apseogage.financial.twin.infrastructure.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Explicit public allowlist over frozen rows. Reading never captures or backfills inputs. */
@Service
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class TwinViewService {
    private static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    private final JdbcClient jdbc;
    private final TwinSnapshotReader snapshots;
    private final TwinBaselineRepository baselines;
    private final PlannedCashSnapshotReader planned;
    public TwinViewService(JdbcClient jdbc,TwinSnapshotReader snapshots,TwinBaselineRepository baselines,PlannedCashSnapshotReader planned) {
        this.jdbc=jdbc;this.snapshots=snapshots;this.baselines=baselines;this.planned=planned;
    }
    private record Frozen(TwinSnapshotReader.VersionHeader header,BaselineProjection projection,String publicId,Instant from,Instant to,
            com.ssafy.apseogage.financial.twin.domain.FrozenApprovedBaseline approved,
            com.ssafy.apseogage.financial.twin.domain.FrozenEstimatedBaseline estimated) {}
    private Frozen read(InternalContext context,Long version) {
        TwinBuildService.requireStore(context);
        if(version!=null && version<=0)throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        long number=version!=null?version:jdbc.sql("""
                SELECT v.version_no FROM financial.financial_twin t JOIN financial.financial_twin_version v USING(financial_twin_id)
                WHERE t.business_id=:b AND t.store_id=:s ORDER BY v.version_no DESC LIMIT 1
                """).param("b",context.businessId()).param("s",context.storeId()).query(Long.class).optional()
                .orElseThrow(()->new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
        var header=snapshots.findVersion(context.businessId(),context.storeId(),number)
                .orElseThrow(()->new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
        var projection=baselines.find(header.twinVersionId()).orElseThrow(()->new BusinessException(ErrorCode.TWIN_NOT_READY));
        return jdbc.sql("""
                SELECT b.public_id,v.data_start_at,v.data_end_at FROM financial.financial_twin_baseline b
                JOIN financial.financial_twin_version v USING(twin_version_id) WHERE b.twin_version_id=:id
                """).param("id",header.twinVersionId()).query((rs,n)->new Frozen(header,projection,rs.getString(1),instant(rs.getObject(2,OffsetDateTime.class)),instant(rs.getObject(3,OffsetDateTime.class)),baselines.approved(header.twinVersionId()).orElse(null),baselines.estimated(header.twinVersionId()).orElse(null))).single();
    }
    public Map<String,Object> twin(InternalContext context,Long version) {
        var f=read(context,version);var p=f.projection();var h=f.header();var result=common(f);
        result.put("createdAt",h.asOf());result.put("currentCash",p.diagnostic().cashBalanceCoverage()==Coverage.AVAILABLE?p.diagnostic().currentCashBalance():null);
        Long months=f.from()==null || f.to()==null?null:java.time.temporal.ChronoUnit.MONTHS.between(YearMonth.from(f.from().atZone(SEOUL)),YearMonth.from(f.to().atZone(SEOUL)))+1;
        result.put("dataRange",map("from",date(f.from()),"to",date(f.to()),"months",months));
        result.put("confidence",map("level",h.confidenceLevel(),"reason","동결된 관측 기간에 따른 신뢰 수준이며 전체 비용·현금의 완전성을 뜻하지 않습니다.","insufficientAreas",limitations(p)));
        var recurring=snapshots.recurringFlows(h.twinVersionId());
        result.put("recurringOutflows",recurring.stream().filter(r->r.direction().equals("OUT")).map(r->recurring(r,h.asOf())).toList());
        result.put("recurringInflows",recurring.stream().filter(r->r.direction().equals("IN")).map(r->recurring(r,h.asOf())).toList());
        // displayName·description 은 화면 표기용이다 (S15P21A308-492). 계산 입력(BaselineInput)은 읽지 않는다.
        var scheduled=new ArrayList<>(snapshots.expectedFlows(h.twinVersionId()).stream().map(r->map("scheduledCashflowId",r.publicId(),
                "direction",r.direction(),"category",r.category(),"amount",r.amount(),"expectedAt",r.expectedAt(),
                "source",r.sourceType(),"reconciliationStatus",r.reconciliationStatus(),
                "displayName",r.displayName(),"description",r.description(),"paymentChannel",r.paymentChannel())).toList());
        scheduled.addAll(planned.details(h.twinVersionId(),h.asOf()).stream().map(pf->{var r=pf.cash();return map(
                "scheduledCashflowId",r.sourceKey(),"direction",r.direction(),"category",pf.category(),"amount",r.amount(),
                "expectedAt",r.dueAt(),"source","USER","reconciliationStatus",r.reconciliation().name(),
                "displayName",pf.displayName(),"description",pf.description(),"paymentChannel",null);}).toList());
        result.put("scheduledCashflows",scheduled);
        // 공개 ID 가 없는 엔진 예정 항목이라 cfe_ 배열과 섞지 않는다 (S15P21A308-493). 일별 준비 전이면 빈 배열.
        var future=f.estimated()!=null?(f.estimated().readiness().daily()?f.estimated().futureCash():null)
                :f.approved()!=null && f.approved().readiness().daily()?f.approved().futureCash():null;
        result.put("upcomingEstimatedCashflows",future==null?List.of():UpcomingEstimatedCash.of(future,date(h.asOf())).stream()
                .map(r->map("date",r.date(),"direction",r.direction(),"amount",r.amount(),"kind",r.kind(),"label",r.label())).toList());
        result.put("settlementPattern",null);result.put("assumptions",f.approved()==null?null:f.approved().assumptions());
        result.put("versions",map("classificationVersion",null,"patternVersion",null,"forecastVersion",null,"schemaVersion",null));
        result.put("sourceWatermark",h.sourceSyncedAt());result.put("diagnostic",diagnostic(p));
        return result;
    }
    public Map<String,Object> baseline(InternalContext context,Long version,Set<String> include) {
        var f=read(context,version);var p=f.projection();var result=common(f);var ids=new LinkedHashMap<String,String>();
        // These are snapshot-local references, never wrapped database primary keys.
        for(var component:p.costComponents())ids.putIfAbsent(component.componentId(),"component_"+(ids.size()+1));
        result.put("baselineId",f.publicId());result.put("baseMonth",p.forecastBasis().baseMonth());
        var basis=p.forecastBasis();
        result.put("forecastBasis",map("asOf",basis.asOf(),"baseMonth",basis.baseMonth(),"modelVersion",basis.modelVersion(),
                "assumptionVersion",basis.assumptionVersion(),"trainingPeriod",map("from",basis.trainingPeriod().from(),"through",basis.trainingPeriod().through()),
                "model",basis.model(),"validation",basis.validation(),"selectionReason",basis.selectionReason(),"sourceScope",basis.sourceScope(),
                "dataQuality",basis.dataQuality(),"limitations",basis.limitations(),"dataProvenance",basis.dataProvenance(),"heldCardEvidence",basis.heldCardEvidence()));
        Long minimumReserveAmount=null;
        if(f.estimated()!=null)minimumReserveAmount=f.estimated().minimumReserveAmount();
        else if(f.approved()!=null)minimumReserveAmount=f.approved().minimumReserveAmount();
        result.put("engineVersion",null);result.put("minimumReserveAmount",minimumReserveAmount);
        result.put("assumptions",f.approved()==null?null:f.approved().assumptions());
        result.put("summary",map("endingBalance",null));result.put("dailyRisk",null);result.put("monthlyRisk",null);
        result.put("costComponents",p.costComponents().stream().map(c->map("componentId",ids.get(c.componentId()),"driver",c.driver(),"category",c.category(),
                "amount",c.amount(),"rate",c.rate(),"effectiveFrom",c.effectiveFrom(),"effectiveTo",c.effectiveTo(),"source",c.source())).toList());
        var rows=new ArrayList<Map<String,Object>>();var expenses=new ArrayList<Map<String,Object>>();
        YearMonth base=YearMonth.parse(p.forecastBasis().baseMonth());
        for(int i=0;i<12;i++) {
            String month=base.plusMonths(i).toString();var m=p.monthlyBaseline()==null?null:p.monthlyBaseline().get(i);
            rows.add(map("month",month,"revenue",m==null?null:m.revenue(),"cost",m==null?null:m.cost(),"cashIn",m==null?null:m.cashIn(),
                    "cashOut",m==null?null:m.cashOut(),"netCashFlow",m==null?null:m.netCashFlow(),"endingBalance",null,"dataStatus",m==null?
                    map("revenue","INCOMPLETE","cost","INCOMPLETE","cash","INCOMPLETE"):m.dataStatus(),
                    "confidence",m==null?"LOW":m.confidence(),"assumptions",m==null?List.of():references(m.assumptions(),ids)));
            var expense=p.baselineOperatingExpenseMonthly().stream().filter(e->e.month().equals(month)).findFirst().orElse(null);
            expenses.add(map("month",month,"amount",expense==null?null:expense.amount(),"dataStatus",expense==null?"INCOMPLETE":expense.dataStatus(),
                    "componentIds",expense==null?List.of():references(expense.componentIds(),ids),
                    "excludedComponentIds",expense==null?List.of():references(expense.excludedComponentIds(),ids)));
        }
        result.put("baselineOperatingExpenseMonthly",expenses);
        if(include.contains("monthly"))result.put("monthly",rows);
        if(include.contains("daily"))result.put("daily",null);
        var first=p.monthlyBaseline()==null?null:p.monthlyBaseline().getFirst();
        var current=currentCashMonth(p);boolean known=hasCashEvidence(current);
        result.put("currentMonthBasis",map("month",base.toString(),"monthStartBalance",null,"actualThrough",f.header().asOf(),
                "actualCashIn",known?current.cashIn():null,"actualCashOut",known?current.cashOut():null,
                "expectedCashIn",first==null?null:first.remainingCashIn(),"expectedCashOut",first==null?null:first.remainingCashOut(),"dataStatus",p.forecastBasis().dataQuality().cashCoverage()));
        result.put("notice",f.estimated()!=null && f.estimated().readiness().monthly()?
                "최근 자료로 기본 예상 입력을 만들었습니다. 실제 계산 완료 상태와 추정 근거를 함께 확인해 주세요.":
                "관측 자료와 가정에 따른 부분 예상입니다. 현금 흐름과 위험 계산은 준비되지 않았습니다.");
        return result;
    }
    /* label 은 동결된 거래처 정규화명이고 nextExpectedAt 은 기준일 다음 첫 발생일이다 (S15P21A308-492).
       규칙은 REC-01 과 같은 NextOccurrence(FR-NORM-004) 하나만 쓴다 — 화면마다 다른 날짜가 나오지 않게.
       둘 다 조회 안내용이며 scheduledCash 계산 입력에는 들어가지 않는다. */
    private Map<String,Object> recurring(TwinSnapshotReader.RecurringFlow r,Instant asOf) {
        return map("patternId",r.publicId(),"label",r.merchantName(),"category",r.category(),"amount",r.amount(),"averageAmount",r.amount(),
                "frequency",map("type",r.frequency(),"dayOfMonth",r.dayOfMonth(),"intervalValue",r.intervalValue()),
                "effectiveFrom",r.effectiveFrom(),"effectiveTo",r.effectiveTo(),"source","CONFIRMED_RECURRING",
                "nextExpectedAt",RecurringNextExpectedAt.of(r.frequency(),r.dayOfMonth(),r.lastOccurredOn(),r.effectiveTo(),asOf));
    }
    private static Map<String,Object> common(Frozen f) {
        var result=map("twinVersion",f.header().versionNo(),"asOf",f.header().asOf(),"baseDate",date(f.header().asOf()),
                "availability","INCOMPLETE","simulationReady",f.estimated()!=null?f.estimated().readiness().monthly():simulationReady(f.projection()),"limitations",limitations(f.projection()));
        result.put("readiness",f.estimated()!=null?f.estimated().readiness():f.approved()==null?map("monthly",false,"daily",false,"limitations",limitations(f.projection())):f.approved().readiness());
        result.put("inputVersion",f.estimated()!=null?3:f.approved()!=null?2:1);
        if(f.estimated()!=null) {
            var e=f.estimated();result.put("assumptionVersion",e.assumptionVersion());
            result.put("estimatedAssumptions",e.assumptions());
            String mode=e.evidence().stream().anyMatch(item->item.itemId().equals("source-schedules") && item.origin()==com.ssafy.apseogage.financial.twin.domain.FrozenEstimatedBaseline.Origin.SOURCE_DOCUMENTED)
                    ?"SOURCE_DOCUMENTED":"UNKNOWN";
            result.put("estimationProvenance",map("inputVersion",3,"origin",e.origin(),"evidence",e.evidence(),"scheduleMode",mode));
            result.put("limitations",limitations(f.projection()).stream().filter(s->!s.equals("ASSUMPTIONS_UNAVAILABLE")
                    && !s.equals("SCHEDULE_PUBLIC_IDENTIFIERS_UNAVAILABLE")).toList());
        }
        if(f.approved()!=null) {
            result.put("assumptionVersion",f.approved().assumptionVersion());
            result.put("limitations",limitations(f.projection()).stream().filter(s->!s.equals("ASSUMPTIONS_UNAVAILABLE") && !s.equals("SCHEDULE_PUBLIC_IDENTIFIERS_UNAVAILABLE")).toList());
        }
        return result;
    }
    /**
     * 새 시뮬레이션을 시작할 수 있는가.
     *
     * <p>직전까지 {@code false} 가 박혀 있어 어떤 자료를 넣어도 버튼이 열리지
     * 않았다. 화면은 twin·baseline 의 {@code simulationReady} 를 둘 다 보는데
     * 둘 다 이 메서드에서 나온다.
     *
     * <p>기준은 <b>예상 비용과 순현금흐름이 계산된 달이 하나라도 있는가</b> 다.
     * 12개월 전부를 요구하지 않는다 — 반복 비용이 달 중간에 시작하면 첫 달은
     * 집계에서 빠지며(일할 정책 미승인), 그 한 달 때문에 나머지 11개월로 할 수 있는
     * 시뮬레이션을 막을 이유가 없다.
     *
     * <p>전부 비어 있으면 {@code false} 다. 그때는 진짜로 계산할 것이 없다.
     */
    private static boolean simulationReady(BaselineProjection p) {
        var monthly = p.monthlyBaseline();
        return monthly != null && monthly.stream()
                .anyMatch(m -> m.cost() != null && m.netCashFlow() != null);
    }

    private static List<String> limitations(BaselineProjection p) {
        var result=new LinkedHashSet<>(p.forecastBasis().limitations());
        result.add("COMPLETE_ENGINE_RESULT_UNAVAILABLE");result.add("SETTLEMENT_PATTERN_UNAVAILABLE");result.add("ASSUMPTIONS_UNAVAILABLE");
        result.add("SCHEDULE_PUBLIC_IDENTIFIERS_UNAVAILABLE");return List.copyOf(result);
    }
    private static Map<String,Object> diagnostic(BaselineProjection p) {
        var d=p.diagnostic();var current=currentCashMonth(p);boolean known=hasCashEvidence(current);
        return map("analysisStart",d.analysisStart(),"analysisEnd",d.analysisEnd(),"transactionCount",d.transactionCount(),
                "recurringPatternCount",d.recurringPatternCount(),"unclassifiedCount",d.unclassifiedCount(),
                "actualCashIn",known?current.cashIn():null,"actualCashOut",known?current.cashOut():null,"actualNetCashFlow",known?current.netCashFlow():null,
                "monthlyAverageCashIn",d.monthlyAverageCashIn(),"monthlyAverageCashOut",d.monthlyAverageCashOut(),
                "monthlyAverageNetCashFlow",d.monthlyAverageNetCashFlow(),"eligibleMonthCount",d.eligibleMonthCount(),
                "monthlyAverageCashOutByCategory",d.monthlyAverageCashOutByCategory()==null?null:d.monthlyAverageCashOutByCategory().stream()
                        .map(c->map("category",c.category(),"monthlyAverage",c.monthlyAverage(),"transactionCount",c.transactionCount())).toList(),
                "currentCashBalance",d.cashBalanceCoverage()==Coverage.AVAILABLE?d.currentCashBalance():null,"cashBalanceCoverage",d.cashBalanceCoverage(),
                "remainingFixedCost",d.remainingFixedCost(),"taxReserve",d.taxReserve(),"availableCash",d.availableCash(),
                "analyzedMonths",d.analyzedMonths().stream().map(TwinViewService::actualMonth).toList(),
                "completedComparisonMonths",d.completedComparisonMonths().stream().map(TwinViewService::actualMonth).toList(),
                "availability",map("actualCashFlow",p.forecastBasis().dataQuality().cashCoverage(),"currentCashBalance",d.cashBalanceCoverage(),
                        "remainingFixedCost",d.remainingFixedCost()==null?"INCOMPLETE":"AVAILABLE","taxReserve",d.taxReserve()==null?"INCOMPLETE":"AVAILABLE","availableCash",d.availableCash()==null?"INCOMPLETE":"AVAILABLE"));
    }
    private static Map<String,Object> actualMonth(BaselineProjection.ActualMonth m) {
        boolean known=hasCashEvidence(m);
        return map("month",m.month(),"cashIn",known?m.cashIn():null,"cashOut",known?m.cashOut():null,
                "netCashFlow",known?m.netCashFlow():null,"dataStatus",m.dataStatus());
    }
    /** Window-wide transaction counts cannot attest current-month observations. */
    private static BaselineProjection.ActualMonth currentCashMonth(BaselineProjection p) {
        return p.diagnostic().analyzedMonths().stream().filter(m->m.month().equals(p.forecastBasis().baseMonth())).findFirst().orElse(null);
    }
    private static boolean hasCashEvidence(BaselineProjection.ActualMonth month) {
        return month!=null && (month.dataStatus()==Coverage.AVAILABLE || month.cashIn()!=0 || month.cashOut()!=0);
    }
    private static List<String> references(List<String> raw,Map<String,String> ids){return raw.stream().map(ids::get).filter(Objects::nonNull).toList();}
    private static LocalDate date(Instant value){return value==null?null:value.atZone(SEOUL).toLocalDate();}
    private static Instant instant(OffsetDateTime value){return value==null?null:value.toInstant();}
    /** Service-wide NON_NULL must not turn an unknown amount into a missing contract field. */
    public static final class NullableFields extends LinkedHashMap<String,Object> {
        @Override public Object put(String key,Object value) {
            return super.put(key,value==null?tools.jackson.databind.node.NullNode.getInstance():value);
        }
    }
    private static Map<String,Object> map(Object... values){var result=new NullableFields();for(int i=0;i<values.length;i+=2)result.put((String)values[i],values[i+1]);return result;}
}
