package com.ssafy.apseogage.gateway.twin;

import static com.ssafy.apseogage.gateway.twin.RestBaselineCalculationClient.require;
import com.ssafy.apseogage.gateway.twin.BaselineCalculationClient.Result;
import com.ssafy.apseogage.gateway.twin.TwinResponses.*;
import java.util.*;

/** Joins only immutable, matching inputs and results; never starts a calculation. */
final class BaselineComposition {
    private BaselineComposition() {}
    static boolean eligible(Baseline b){return b.readiness()!=null && b.readiness().monthly() && b.minimumReserveAmount()!=null;}
    static Readiness readiness(Readiness value,List<String> limitations){return value==null?new Readiness(false,false,limitations):value;}
    static Baseline compose(Baseline b,Result r) {
        boolean eligible=eligible(b);String status="NOT_REQUESTED";boolean retryable=false,ready=false;
        boolean estimated=b.estimationProvenance()!=null;
        int inputVersion=b.inputVersion()==null?2:b.inputVersion();
        require(estimated?(inputVersion==3 && b.assumptions()==null && b.estimatedAssumptions()!=null
                && b.estimationProvenance().inputVersion()==3):(inputVersion==1 || inputVersion==2) && b.estimatedAssumptions()==null);
        var limits=new LinkedHashSet<>(b.limitations());String engine=null;var monthly=b.monthly();
        MonthlyRisk monthlyRisk=null;DailyRisk dailyRisk=null;List<Daily> daily=null;Summary summary=b.summary();var current=b.currentMonthBasis();
        if(eligible) {
            require(r!=null);status=r.status().equals("NOT_REQUESTED")?"PENDING":r.status();retryable=r.retryable();
            require(b.forecastBasis().asOf()!=null && b.forecastBasis().asOf().toInstant().equals(b.asOf().toInstant()));
            if(r.asOf()!=null) {
                require(r.asOf().toInstant().equals(b.asOf().toInstant()) && Objects.equals(r.minimumReserveAmount(),b.minimumReserveAmount())
                    && Objects.equals(r.assumptionVersion(),b.forecastBasis().assumptionVersion())
                    && Objects.equals(r.modelVersion(),b.forecastBasis().modelVersion()) && Objects.equals(r.inputVersion(),inputVersion)
                    && Objects.equals(r.estimationProvenance(),b.estimationProvenance()));
            }
            limits.addAll(r.limitations());
            if(status.equals("SUCCEEDED")) {
                require(r.monthly()!=null && b.monthly()!=null && b.monthly().size()==12);
                require(b.readiness().daily()==(r.daily()!=null && r.dailyRisk()!=null));
                var composed=new ArrayList<Monthly>();
                for(int i=0;i<12;i++) {
                    var input=b.monthly().get(i);var output=r.monthly().get(i);
                    require(input.month().equals(output.month()) && Objects.equals(input.cashIn(),output.cashIn()) && Objects.equals(input.cashOut(),output.cashOut()));
                    long net=Math.subtractExact(output.cashIn(),output.cashOut());require(net>=-RestBaselineCalculationClient.MAX && net<=RestBaselineCalculationClient.MAX);
                    composed.add(new Monthly(input.month(),input.revenue(),input.cost(),input.cashIn(),input.cashOut(),net,output.endingBalance(),input.dataStatus(),output.confidence(),input.assumptions()));
                }
                monthly=List.copyOf(composed);monthlyRisk=r.monthlyRisk();daily=r.daily();dailyRisk=r.dailyRisk();engine=r.engineVersion();
                summary=new Summary(r.monthly().getLast().endingBalance());ready=true;
                current=new CurrentMonthBasis(current.month(),r.monthly().getFirst().startingBalance(),current.actualThrough(),current.actualCashIn(),
                    current.actualCashOut(),current.expectedCashIn(),current.expectedCashOut(),current.dataStatus());
                limits.remove("COMPLETE_ENGINE_RESULT_UNAVAILABLE");
            }
        }
        String notice=switch(status) {
            case "PENDING","RUNNING" -> "기본 예상 계산을 기다리고 있습니다. 지연되면 잠시 후 다시 조회해 주세요.";
            case "FAILED" -> "기본 예상 계산에 실패했습니다. 저장된 자료를 확인하고 계산을 다시 시도해 주세요.";
            case "SUCCEEDED" -> estimated?"최근 자료를 바탕으로 기본 예상을 만들었어요. 예상 근거와 한계를 확인해 주세요.":"승인한 가정과 동결된 자료를 사용한 예상입니다. 관측 범위와 예측 한계를 확인해 주세요.";
            default -> b.notice();
        };
        return new Baseline(b.businessId(),b.storeId(),b.twinVersion(),b.asOf(),b.baseDate(),b.availability(),ready,List.copyOf(limits),
            b.baselineId(),b.baseMonth(),b.forecastBasis(),engine,b.minimumReserveAmount(),summary,dailyRisk,monthlyRisk,b.costComponents(),
            b.baselineOperatingExpenseMonthly(),monthly,daily,current,notice,b.assumptions(),readiness(b.readiness(),b.limitations()),new Calculation(status,retryable),
            b.inputVersion(),b.estimatedAssumptions(),b.estimationProvenance());
    }
}
