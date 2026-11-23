package com.ssafy.apseogage.financial.anomaly.application;

import com.ssafy.apseogage.financial.anomaly.domain.AnomalyRules;
import com.ssafy.apseogage.financial.anomaly.infrastructure.*;
import com.ssafy.apseogage.financial.anomaly.infrastructure.AnomalyEvidenceReader.*;
import com.ssafy.apseogage.financial.anomaly.infrastructure.AnomalyStore.Policy;
import com.ssafy.apseogage.financial.outbox.application.OutboxAppender;
import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.PosObservation;
import java.math.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Pure source-based rules with evidence+outbox atomic with their originating Twin. */
@Service
public class AnomalyDetectionService {
    private final AnomalyEvidenceReader reader;
    private final AnomalyStore store;
    private final OutboxAppender outbox;
    public AnomalyDetectionService(AnomalyEvidenceReader reader,AnomalyStore store,OutboxAppender outbox){this.reader=reader;this.store=store;this.outbox=outbox;}
    @Transactional(propagation=Propagation.MANDATORY)
    public void capture(TwinScope scope,long version,long number,Instant now) {
        if(scope.isShared())return;
        var facts=reader.read(scope,version,now); var policies=store.policies(scope,now);
        LocalDate day=now.atZone(AnomalyEvidenceReader.KST).toLocalDate().minusDays(1);
        YearMonth month=YearMonth.from(day.plusDays(1)).minusMonths(1);
        var days=posDays(facts.pos()); var current=days.get(day);
        Policy sales=policies.get("SALES_DROP");
        if(current!=null && current.open()) {
            var samples=new ArrayList<Long>(); var past=new ArrayList<Map.Entry<LocalDate,Long>>();
            for(int i=1;i<=4;i++){var prior=days.get(day.minusWeeks(i));if(prior!=null&&prior.open()&&prior.channels().equals(current.channels())){samples.add(prior.amount());past.add(Map.entry(day.minusWeeks(i),prior.amount()));}}
            if(samples.size()>=sales.samples() && AnomalyRules.sales(samples,current.amount(),sales.threshold())) {
                long mean=AnomalyRules.mean(samples).setScale(0,RoundingMode.HALF_UP).longValueExact();
                post(scope,version,number,now,sales,"sales","매출이 평소보다 줄었어요","최근 4주 같은 요일의 동일 POS 채널과 비교했어요.",
                  "SALES_AMOUNT","KRW",mean,current.amount(),"LESS_THAN_OR_EQUAL",sales.threshold(),"RATIO",samples.size(),"RECENT_4W_SAME_WEEKDAY",List.of(),Map.of("date",day,"samples",samples,"current",current.amount()),series(past,day,current.amount()));
            }
        }
        Policy large=policies.get("LARGE_EXPENSE");
        var merchantDetected=new HashSet<String>();
        for(var c:facts.merchantExpenses()) if(c.date().equals(day)) {
            var prior=facts.merchantExpenses().stream()
                .filter(p->p.merchant().equals(c.merchant())&&p.date().isBefore(day)&&!p.date().isBefore(day.minusDays(28))).toList();
            var samples=prior.stream().map(MerchantExpense::amount).toList();
            if(samples.size()>=large.samples()&&AnomalyRules.large(samples,c.amount(),large.threshold())) {
                merchantDetected.add(c.id());
                String title=(c.merchant().length()<=160?c.merchant():"거래처")+" 출금이 평소보다 컸어요";
                post(scope,version,number,now,large,"expense:"+c.id(),title,
                  c.date()+" · 계좌 출금 · 같은 거래처의 직전 28일 출금 중앙값과 비교했어요.",
                  "EXPENSE_AMOUNT","KRW",AnomalyRules.median(samples).setScale(0,RoundingMode.HALF_UP).longValueExact(),c.amount(),"GREATER_THAN_OR_EQUAL",large.threshold(),"RATIO",
                  samples.size(),"PREVIOUS_28D_MERCHANT",List.of(c.id()),Map.of("date",day,"merchant",c.merchant(),"samples",samples,"current",c.amount(),"sourceId",c.id(),"minimumAmount",100000),
                  series(prior.stream().map(p->Map.entry(p.date(),p.amount())).toList(),day,c.amount()));
            }
        }
        for(var c:facts.cash()) if(!merchantDetected.contains(c.id())&&c.date().equals(day)&&c.direction().equals("OUT")&&c.category()!=null&&!Set.of("UNCLASSIFIED","UNKNOWN").contains(c.category())) {
            var prior=facts.cash().stream().filter(p->p.direction().equals("OUT")&&Objects.equals(p.category(),c.category())&&p.date().isBefore(day)&&!p.date().isBefore(day.minusDays(28))).toList();
            var samples=prior.stream().map(Cash::amount).toList();
            if(samples.size()>=large.samples()&&AnomalyRules.large(samples,c.amount(),large.threshold()))
                post(scope,version,number,now,large,"expense:"+c.id(),"평소보다 큰 지출이 있었어요","같은 분류의 직전 28일 지출 중앙값과 비교했어요.",
                  "EXPENSE_AMOUNT","KRW",AnomalyRules.median(samples).setScale(0,RoundingMode.HALF_UP).longValueExact(),c.amount(),"GREATER_THAN_OR_EQUAL",large.threshold(),"RATIO",
                  samples.size(),"PREVIOUS_28D_CATEGORY",List.of(c.id()),Map.of("date",day,"category",c.category(),"samples",samples,"current",c.amount(),"sourceId",c.id(),"minimumAmount",100000),
                  series(prior.stream().map(p->Map.entry(p.date(),p.amount())).toList(),day,c.amount()));
        }
        Policy recurring=policies.get("RECURRING_COST_CHANGED");
        for(var r:facts.recurring())if(recurring.samples()<=2&&AnomalyRules.increased(r.before(),r.current(),recurring.threshold()))
            post(scope,version,number,now,recurring,"recurring:"+r.id(),"확인한 고정비가 늘었어요","같은 반복 항목의 이전 확정 금액과 비교했어요.",
              "RECURRING_COST","KRW",r.before(),r.current(),"GREATER_THAN_OR_EQUAL",recurring.threshold(),"RATIO",2,"PREVIOUS_CONFIRMED_VERSION",List.of(),r,List.of());
        for(var s:facts.settlements()) {
            long paid=s.matched()==null?0:s.matched(); long lag=ChronoUnit.DAYS.between(s.due(),day.plusDays(1));
            Policy delay=policies.get("SETTLEMENT_DELAY");
            if(delay.samples()<=1 && s.expected()>paid && lag>=1 && BigDecimal.valueOf(lag).compareTo(delay.threshold())>=0)
                post(scope,version,number,now,delay,"settlement:"+s.id(),"정산 입금 확인이 늦어지고 있어요","예정일을 지났지만 대사로 확인된 입금이 부족해요.",
                  "SETTLEMENT_DELAY_DAYS","DAYS",0L,lag,"GREATER_THAN_OR_EQUAL",delay.threshold().longValueExact(),"DAYS",1,"SETTLEMENT_DUE_DATE",List.of(s.cashId()),s,List.of());
            Policy mismatch=policies.get("SETTLEMENT_AMOUNT_MISMATCH");
            if(mismatch.samples()<=1 && s.status().equals("AMOUNT_MISMATCH") && s.matched()!=null && s.expected()!=s.matched())
                post(scope,version,number,now,mismatch,"settlement:"+s.id(),"정산 예정액과 입금액이 달라요","기존 정산 대사에서 확인된 금액 차이예요.",
                  "SETTLEMENT_AMOUNT","KRW",s.expected(),s.matched(),"NOT_EQUAL",0L,"KRW",1,"SETTLEMENT_RECONCILIATION",List.of(s.cashId()),s,List.of());
        }
        material(scope,version,number,now,month,facts,days,policies.get("MATERIAL_COST_RATIO_SPIKE"));
        Policy forecast=policies.get("FORECAST_DEVIATION");
        if(forecast.samples()<=1&&facts.currentMonthCovered()&&facts.priorForecast()!=null) {
            long net=0; for(var c:facts.cash())if(YearMonth.from(c.date()).equals(month))net=Math.addExact(net,c.direction().equals("IN")?c.amount():Math.negateExact(c.amount()));
            if(AnomalyRules.forecast(facts.priorForecast(),net,forecast.threshold()))
                post(scope,version,number,now,forecast,"forecast","실제 현금흐름이 예상보다 낮아요","월 시작 전에 저장된 기본 예상과 완료 월 실적을 비교했어요.",
                  "NET_CASHFLOW","KRW",facts.priorForecast(),net,"LESS_THAN_OR_EQUAL",forecast.threshold().negate(),"RATIO",1,"PREMONTH_FROZEN_BASELINE",List.of(),Map.of("month",month,"expected",facts.priorForecast(),"actual",net),List.of());
        }
    }
    private void material(TwinScope scope,long version,long number,Instant now,YearMonth month,Facts facts,Map<LocalDate,Sales> days,Policy policy) {
        if(policy.samples()>2||!facts.currentMonthCovered()||!facts.previousMonthCovered())return;
        Long sales=monthSales(days,month),oldSales=monthSales(days,month.minusMonths(1));if(sales==null||oldSales==null)return;
        if(!days.get(month.atDay(1)).channels().equals(days.get(month.minusMonths(1).atDay(1)).channels()))return;
        long cost=0,oldCost=0;
        for(var c:facts.cash())if(c.direction().equals("OUT")&&"MATERIAL_COST".equals(c.category())) {
            if(YearMonth.from(c.date()).equals(month))cost=Math.addExact(cost,c.amount());
            if(YearMonth.from(c.date()).equals(month.minusMonths(1)))oldCost=Math.addExact(oldCost,c.amount());
        }
        if(AnomalyRules.material(oldCost,oldSales,cost,sales,policy.threshold()))
            post(scope,version,number,now,policy,"material","재료비 비중이 높아졌어요","확인된 재료비 지출과 POS 매출의 완료 월 비중을 비교했어요.",
              "MATERIAL_COST_RATIO","RATIO",BigDecimal.valueOf(oldCost).divide(BigDecimal.valueOf(oldSales),8,RoundingMode.HALF_UP),
              BigDecimal.valueOf(cost).divide(BigDecimal.valueOf(sales),8,RoundingMode.HALF_UP),"GREATER_THAN_OR_EQUAL",policy.threshold(),"RATIO",2,"PREVIOUS_COMPLETE_MONTH",List.of(),
              Map.of("month",month,"previousMonth",month.minusMonths(1),"previousMaterial",oldCost,"previousSales",oldSales,"material",cost,"sales",sales),List.of());
    }
    /**
     * 판정에 쓴 표본을 날짜와 함께 근거 뒤에 붙인다 — 화면이 꺾은선으로 그린다 (Spec 2026-09-28-demo-summary-and-anomaly-chart).
     * 라벨이 계약이다: "평소 YYYY-MM-DD"(날짜 오름차순, 같은 날 여러 건이면 여러 번) 다음 "이번 YYYY-MM-DD".
     */
    static List<Map<String,Object>> series(List<Map.Entry<LocalDate,Long>> past,LocalDate day,long current) {
        var out=new ArrayList<Map<String,Object>>();
        past.stream().sorted(Map.Entry.comparingByKey()).forEach(p->out.add(Map.of("label","평소 "+p.getKey(),"amount",p.getValue())));
        out.add(Map.of("label","이번 "+day,"amount",current));
        return List.copyOf(out);
    }
    private record Sales(long amount,boolean open,Set<String> channels) {}
    private Map<LocalDate,Sales> posDays(List<PosObservation> rows) {
        Map<LocalDate,List<PosObservation>> grouped=new TreeMap<>(); for(var r:rows)grouped.computeIfAbsent(r.date(),k->new ArrayList<>()).add(r);
        Map<LocalDate,Sales> out=new TreeMap<>();
        for(var e:grouped.entrySet()) {
            if(e.getValue().stream().anyMatch(p->p.excluded()||p.oneTime()))continue;
            Map<String,PosObservation> unique=new TreeMap<>(); boolean conflict=false;
            for(var row:e.getValue()) {var prior=unique.putIfAbsent(row.paymentMethod(),row);if(prior!=null&&(prior.revenue()!=row.revenue()||prior.open()!=row.open()))conflict=true;}
            if(conflict)continue;
            long amount=0;boolean open=false;for(var row:unique.values()){amount=Math.addExact(amount,row.revenue());open|=row.open();}
            out.put(e.getKey(),new Sales(amount,open,Set.copyOf(unique.keySet())));
        } return out;
    }
    private Long monthSales(Map<LocalDate,Sales> days,YearMonth month) {
        long sum=0;Set<String> channels=null;
        for(int i=1;i<=month.lengthOfMonth();i++){var day=days.get(month.atDay(i));if(day==null)return null;
            if(channels!=null&&!channels.equals(day.channels()))return null;channels=day.channels();sum=Math.addExact(sum,day.amount());}
        return sum;
    }
    private void post(TwinScope scope,long version,long number,Instant now,Policy policy,String subject,String title,String body,
        String metric,String unit,Object before,Object after,String operator,Object threshold,String thresholdUnit,int samples,String window,List<String> causes,Object evidence,List<Map<String,Object>> series) {
        if(!policy.enabled())return;
        String id="ano_"+com.github.f4b6a3.ulid.UlidCreator.getUlid();
        var payload=new LinkedHashMap<String,Object>();
        payload.put("anomalyId",id);payload.put("storeId",scope.storeId());payload.put("twinVersion",number);payload.put("alertType",policy.type());payload.put("severity","WARNING");
        payload.put("dedupKey","ANOMALY:"+id);payload.put("scopeKey",subject);payload.put("title",title);payload.put("body",body);
        payload.put("previousValue",unit.equals("KRW")?Map.of("label","비교 기준","amount",before):null);
        payload.put("currentValue",unit.equals("KRW")?Map.of("label","현재 값","amount",after):null);
        payload.put("changeRate",unit.equals("KRW")?AnomalyRules.change(((Number)before).longValue(),((Number)after).longValue()):null);
        payload.put("causeEventIds",causes);payload.put("relatedRef",null);
        payload.put("detector",Map.of("detectorVersion",AnomalyStore.VERSION,"baselineWindow",window,"minimumSamples",policy.samples(),"sampleCount",samples,
          "exceptionRule",List.of("자료 부족·미완료 기간·공용 귀속 자료 제외")));
        var items=new ArrayList<Map<String,Object>>();
        if(unit.equals("KRW")){items.add(Map.of("label","비교 기준","amount",before));items.add(Map.of("label","현재 값","amount",after));}
        items.addAll(series);
        payload.put("evidence",List.copyOf(items));
        payload.put("changes",List.of(Map.of("metric",metric,"unit",unit,"before",before,"after",after)));
        var conditions=new ArrayList<>(List.of(Map.of("metric",metric,"operator",operator,"value",threshold,"unit",thresholdUnit)));
        if(policy.type().equals("LARGE_EXPENSE"))conditions.add(Map.of("metric",metric,"operator","GREATER_THAN_OR_EQUAL","value",100000,"unit","KRW"));
        payload.put("appliedRule",Map.of("version",AnomalyStore.VERSION,"conditions",conditions));
        if(store.save(scope,version,policy,payload,evidence,now))outbox.append("ANOMALY",id,"ANOMALY_DETECTED",scope.businessId(),payload,now);
    }
}
