package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.twin.application.*;
import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.domain.ApprovedBaselineAssumptions.*;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinBaselineRepository;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class,RedisTestSupport.class})
class ApprovedBaselineStorageTest {
    @Autowired com.ssafy.apseogage.financial.anomaly.application.AnomalyDetectionService anomalies;
    @Autowired TwinVersionWriter writer;
    @Autowired TwinAssumptionService service;
    @Autowired TwinBaselineRepository baselines;
    @Autowired TwinSnapshotService snapshots;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;
    @Autowired TwinBuildService builds;
    @Autowired com.ssafy.apseogage.financial.twin.infrastructure.TwinBuildRepository jobs;
    @Autowired tools.jackson.databind.ObjectMapper json;
    @Autowired com.ssafy.apseogage.financial.twin.infrastructure.TwinRepository twinRepository;
    @Autowired com.ssafy.apseogage.financial.twin.infrastructure.CashBalanceReader cashReader;
    @Autowired com.ssafy.apseogage.financial.twin.infrastructure.DebtBalanceReader debtReader;
    @Autowired com.ssafy.apseogage.financial.twin.infrastructure.TwinCoverageReader coverageReader;
    @Autowired com.ssafy.apseogage.financial.twin.infrastructure.TwinInputStateReader inputReader;
    @Autowired com.ssafy.apseogage.financial.twin.infrastructure.TwinAssumptionRepository approvalRepository;
    @Autowired com.ssafy.apseogage.financial.outbox.application.OutboxAppender outbox;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    @Autowired TwinBaselineWriter baselineWriter;
    @Autowired TwinViewService views;
    private TwinScope scope() { long id=800000+Math.floorMod(UUID.randomUUID().getMostSignificantBits(),100000000);return new TwinScope(id,id); }
    ApprovedBaselineAssumptions assumptions() {
        var month=YearMonth.from(clock.instant().atZone(ZoneId.of("Asia/Seoul")));
        return new ApprovedBaselineAssumptions(1,month.atDay(1),month.plusMonths(11).atEndOfMonth(),
                new Revenue(SourceScope.POS_ONLY,true,null,Map.of(),List.of(),null),List.of(),List.of(),List.of(),
                new Confirmations(Confirmation.NONE,Confirmation.NONE,Confirmation.NONE,Confirmation.NONE,Confirmation.NONE,
                        Confirmation.CONFIRMED,Confirmation.CONFIRMED),123L);
    }
    @Test void estimatedStoragePreservesObservationAndSeparatesPublicAssumptions() {
        var s=scope();var created=writer.create(s,"INITIAL_SYNC");
        long id=created.twinVersionId();
        var input=json.readValue(jdbc.queryForObject("SELECT input_snapshot::text FROM financial.financial_twin_baseline WHERE twin_version_id=?",String.class,id),BaselineInput.class);
        var projection=baselines.find(id).orElseThrow();var basis=projection.forecastBasis();
        var hash="a".repeat(64);var model=basis.modelVersion();var base=YearMonth.from(input.asOf().atZone(ZoneId.of("Asia/Seoul")));
        var calculation=new CalculationBaselineAssumptions(1,base.atDay(1),base.plusMonths(11).atEndOfMonth(),
                new CalculationBaselineAssumptions.Revenue(SourceScope.POS_ONLY,null,Map.of(),List.of(),null),
                List.of(),List.of(),List.of(),null);
        var estimate=new FrozenEstimatedBaseline(3,calculation,hash,model,input.asOf(),FrozenEstimatedBaseline.Origin.SYSTEM_ESTIMATED,
                7,"estimated-storage",999,new ApprovedBaselineProjection.Readiness(false,false,List.of("UNKNOWN_TAX")),List.of(),
                List.of(new FrozenEstimatedBaseline.ItemEvidence("revenue",FrozenEstimatedBaseline.Origin.SYSTEM_ESTIMATED,"OBSERVATIONS",
                        List.of(new FrozenEstimatedBaseline.SourceReference("public_source",input.asOf())),List.of("ESTIMATE"))));
        var newBasis=new BaselineProjection.ForecastBasis(basis.asOf(),basis.baseMonth(),model,hash,basis.trainingPeriod(),basis.model(),
                basis.validation(),basis.selectionReason(),basis.sourceScope(),basis.dataQuality(),basis.limitations(),basis.dataProvenance(),basis.heldCardEvidence());
        var estimatedProjection=new BaselineProjection(newBasis,projection.monthlyBaseline(),projection.costComponents(),
                projection.baselineOperatingExpenseMonthly(),projection.profitabilityMonthly(),projection.diagnostic());
        jdbc.update("DELETE FROM financial.financial_twin_baseline WHERE twin_version_id=?",id);
        baselines.insertEstimated(id,input,estimatedProjection,estimate);
        assertThat(baselines.estimated(id)).contains(estimate);assertThat(baselines.approved(id)).isEmpty();
        assertThat(baselines.find(id)).contains(estimatedProjection);
        var snapshot=snapshots.find(s.businessId(),s.storeId(),created.versionNo()).orElseThrow();
        assertThat(snapshot.estimatedBaseline()).isEqualTo(estimate);assertThat(snapshot.approvedBaseline()).isNull();
        var view=views.baseline(new com.ssafy.apseogage.financial.common.web.InternalContext(7,s.businessId(),s.storeId(),"gateway-api"),
                created.versionNo(),Set.of("monthly"));
        assertThat(view).containsEntry("inputVersion",3).containsEntry("estimatedAssumptions",calculation);
        assertThat(json.valueToTree(view).path("assumptions").isNull()).isTrue();
        assertThat(json.writeValueAsString(view)).doesNotContain("approvedByUserId","confirmedAt","confirmations");
        assertThatThrownBy(()->baselines.insertEstimated(id,input,estimatedProjection,estimate)).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    }
    /** 돈 흐름 "나갈 돈·들어올 돈" 은 동결된 futureCash 의 주요 예정만 받는다 (S15P21A308-493). */
    @Test void twinViewListsFrozenMajorEstimatedCashOnlyWhenDailyReady() {
        for(boolean daily:new boolean[]{true,false}) {
            var s=scope();var created=writer.create(s,"INITIAL_SYNC");long id=created.twinVersionId();
            var input=json.readValue(jdbc.queryForObject("SELECT input_snapshot::text FROM financial.financial_twin_baseline WHERE twin_version_id=?",String.class,id),BaselineInput.class);
            var projection=baselines.find(id).orElseThrow();var base=YearMonth.from(input.asOf().atZone(ZoneId.of("Asia/Seoul")));
            var today=input.asOf().atZone(ZoneId.of("Asia/Seoul")).toLocalDate();
            var calculation=new CalculationBaselineAssumptions(1,base.atDay(1),base.plusMonths(11).atEndOfMonth(),
                    new CalculationBaselineAssumptions.Revenue(SourceScope.POS_ONLY,null,Map.of(),List.of(),null),List.of(),List.of(),List.of(),null);
            var future=List.of(
                    new ApprovedBaselineProjection.FutureCash("cash-sales:"+today.plusDays(1),today.plusDays(1),"IN",300,"SALES"),
                    new ApprovedBaselineProjection.FutureCash("loan-principal:loan-1",today.plusDays(10),"OUT",1000,"LOAN_PRINCIPAL"),
                    new ApprovedBaselineProjection.FutureCash("loan-interest:loan-1",today.plusDays(10),"OUT",25,"LOAN_INTEREST"),
                    new ApprovedBaselineProjection.FutureCash("settlement:stl-1",today.plusDays(3),"IN",700,"SALES"),
                    new ApprovedBaselineProjection.FutureCash("tax:tax-1",today.plusDays(31),"OUT",500,"TAX"));
            var basis=projection.forecastBasis();var hash="b".repeat(64);
            var estimatedProjection=new BaselineProjection(new BaselineProjection.ForecastBasis(basis.asOf(),basis.baseMonth(),basis.modelVersion(),hash,
                    basis.trainingPeriod(),basis.model(),basis.validation(),basis.selectionReason(),basis.sourceScope(),basis.dataQuality(),basis.limitations(),
                    basis.dataProvenance(),basis.heldCardEvidence()),projection.monthlyBaseline(),projection.costComponents(),
                    projection.baselineOperatingExpenseMonthly(),projection.profitabilityMonthly(),projection.diagnostic());
            var estimate=new FrozenEstimatedBaseline(3,calculation,hash,basis.modelVersion(),input.asOf(),
                    FrozenEstimatedBaseline.Origin.SYSTEM_ESTIMATED,7,"estimated-upcoming",999,
                    new ApprovedBaselineProjection.Readiness(daily,daily,List.of()),future,
                    List.of(new FrozenEstimatedBaseline.ItemEvidence("revenue",FrozenEstimatedBaseline.Origin.SYSTEM_ESTIMATED,"OBSERVATIONS",
                            List.of(new FrozenEstimatedBaseline.SourceReference("public_source",input.asOf())),List.of("ESTIMATE"))));
            jdbc.update("DELETE FROM financial.financial_twin_baseline WHERE twin_version_id=?",id);
            baselines.insertEstimated(id,input,estimatedProjection,estimate);
            var view=json.valueToTree(views.twin(new com.ssafy.apseogage.financial.common.web.InternalContext(7,s.businessId(),s.storeId(),"gateway-api"),created.versionNo()));
            var upcoming=view.path("upcomingEstimatedCashflows");
            assertThat(upcoming.isArray()).isTrue();
            if(!daily){assertThat(upcoming).isEmpty();continue;}
            assertThat(upcoming.toString()).isEqualTo("[{\"date\":\""+today.plusDays(3)+"\",\"direction\":\"IN\",\"amount\":700,\"kind\":\"SETTLEMENT\",\"label\":\"카드·배달 정산 입금\"},"
                    +"{\"date\":\""+today.plusDays(10)+"\",\"direction\":\"OUT\",\"amount\":1025,\"kind\":\"LOAN_REPAYMENT\",\"label\":\"대출 상환\"}]");
            // 같은 버전은 같은 목록이다 — 조회 시점에 다시 계산하지 않는다.
            assertThat(json.valueToTree(views.twin(new com.ssafy.apseogage.financial.common.web.InternalContext(7,s.businessId(),s.storeId(),"gateway-api"),created.versionNo()))
                    .path("upcomingEstimatedCashflows")).isEqualTo(upcoming);
        }
    }
    @Test void saveAndExactReplayFreezeFirstReserveAndActorAndReturnBeforeVersionCheck() {
        var s=scope();writer.create(s,"INITIAL_SYNC");var key=UUID.randomUUID();
        var first=service.save(s,7,1,key,100,assumptions(),"first");
        var replay=service.save(s,7,1,key,999,assumptions(),"retry");
        assertThat(replay).isEqualTo(first);assertThat(first.twinVersion()).isEqualTo(2);
        assertThat(first.calculation().status()).isEqualTo("NOT_REQUESTED");
        assertThat(first.readiness().monthly()).isFalse();
        assertThat(count("financial_twin_version",s)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.outbox_event WHERE business_id=?",Long.class,s.businessId())).isEqualTo(2);
        var frozen=snapshots.find(s.businessId(),s.storeId(),2).orElseThrow().approvedBaseline();
        assertThat(frozen.minimumReserveAmount()).isEqualTo(100);assertThat(frozen.userId()).isEqualTo(7);assertThat(frozen.requestId()).isEqualTo("first");
        assertThat(frozen.assumptionVersion()).matches("[a-f0-9]{64}");
        assertThat(snapshots.find(s.businessId(),s.storeId(),2).orElseThrow().forecastBasis().assumptionVersion()).isEqualTo(frozen.assumptionVersion());
        assertThatThrownBy(()->service.save(s,8,1,key,100,assumptions(),"other"))
                .isInstanceOfSatisfying(com.ssafy.apseogage.financial.common.error.BusinessException.class,
                        e->assertThat(e.errorCode()).isEqualTo(com.ssafy.apseogage.financial.common.error.ErrorCode.IDEMPOTENCY_KEY_REUSED));
        assertThatThrownBy(()->service.save(s,7,1,UUID.randomUUID(),100,assumptions(),"stale")).isInstanceOf(com.ssafy.apseogage.financial.common.error.BusinessException.class);
        assertThat(writer.refresh(s)).isEmpty();
    }
    @Test void twoConcurrentDifferentKeysCannotBothReplaceSameVersion() throws Exception {
        var s=scope();writer.create(s,"INITIAL_SYNC");var input=assumptions();var start=new CountDownLatch(1);
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            Callable<Boolean> save=()->{start.await();try{service.save(s,7,1,UUID.randomUUID(),100,input,"race");return true;}
                catch(com.ssafy.apseogage.financial.common.error.BusinessException e){return false;}};
            var a=executor.submit(save);var b=executor.submit(save);start.countDown();
            assertThat(List.of(a.get(),b.get())).containsExactlyInAnyOrder(true,false);
        }
        assertThat(count("financial_twin_version",s)).isEqualTo(2);
    }
    @Test void explicitBuildInheritsApprovalAndFirstTrustedContextWhileRefreshRemainsContextless() {
        var s=scope();writer.create(s,"INITIAL_SYNC");service.save(s,7,1,UUID.randomUUID(),100,assumptions(),"approval");
        var c=new com.ssafy.apseogage.financial.common.web.InternalContext(9,s.businessId(),s.storeId(),"gateway-api");
        var key=UUID.randomUUID().toString();
        var job=builds.accept(c,new TwinBuildService.Request("NEW_DATA",null,222L),key,"build-first").job();
        builds.accept(c,new TwinBuildService.Request("NEW_DATA",null,999L),key,"build-retry");
        var worker=new TwinBuildWorker(jobs,writer,json,clock,org.mockito.Mockito.mock(com.ssafy.apseogage.financial.pattern.application.RecurringDetectionPipeline.class),org.mockito.Mockito.mock(com.ssafy.apseogage.financial.transaction.application.BulkClassificationPass.class));
        worker.process(new com.ssafy.apseogage.financial.common.event.EventEnvelope(job.eventId(),"FINANCIAL_SYNC_REQUESTED",1,
                job.createdAt(),s.businessId(),Map.of("jobId",job.jobId(),"jobType","TWIN_BUILD","storeId",s.storeId())));
        var frozen=snapshots.find(s.businessId(),s.storeId(),3).orElseThrow().approvedBaseline();
        assertThat(frozen.approvedByUserId()).isEqualTo(7);assertThat(frozen.userId()).isEqualTo(9);
        assertThat(frozen.minimumReserveAmount()).isEqualTo(222);assertThat(frozen.requestId()).isEqualTo("build-first");
        assertThat(writer.refresh(s)).isEmpty();
        var automatic=writer.create(s,"INCREMENTAL_SYNC");
        assertThat(snapshots.find(s.businessId(),s.storeId(),automatic.versionNo()).orElseThrow().approvedBaseline().userId()).isNull();
    }
    @Test void readyApprovalEmitsOneCalculationAndKeepsObservedQualityAndDiagnosticProvenance() {
        var s=scope();seed(s);writer.create(s,"INITIAL_SYNC");var a=ready();
        var saved=service.save(s,7,1,UUID.randomUUID(),999,a,"ready");
        assertThat(saved.readiness().monthly()).as(saved.readiness().limitations().toString()).isTrue();
        assertThat(saved.calculation().status()).isEqualTo("PENDING");
        var snapshot=snapshots.find(s.businessId(),s.storeId(),2).orElseThrow();
        var p=baselines.find(snapshot.twinVersionId()).orElseThrow();
        assertThat(p.forecastBasis().dataQuality().cashCoverage()).isEqualTo(BaselineInput.Coverage.INCOMPLETE);
        assertThat(p.diagnostic().remainingFixedCost()).isEqualTo(2000);assertThat(p.diagnostic().taxReserve()).isEqualTo(123);
        assertThat(p.diagnostic().availableCash()).isEqualTo(7877);
        var payload=jdbc.queryForObject("SELECT payload::text FROM financial.outbox_event WHERE business_id=? AND payload->>'changeReason'='ASSUMPTION_CHANGE'",String.class,s.businessId());
        assertThat(json.readTree(payload).path("baselineCalculation").path("userId").asLong()).isEqualTo(7);
        assertThat(snapshot.approvedBaseline().futureCash()).anyMatch(f->f.direction().equals("OUT") && f.amount()==2000);
        jdbc.update("UPDATE financial.financial_account SET current_balance=999999 WHERE business_id=?",s.businessId());
        jdbc.update("UPDATE financial.pos_daily_sales SET net_sales_amount=999999 WHERE business_id=?",s.businessId());
        assertThat(baselines.find(snapshot.twinVersionId()).orElseThrow()).isEqualTo(p);
        writer.refresh(s).orElseThrow();assertThat(writer.refresh(s)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.outbox_event WHERE business_id=? AND jsonb_exists(payload,'baselineCalculation')",Long.class,s.businessId())).isEqualTo(1);
    }
    @Test void failedOutboxRollsBackApprovalVersionAndRequestTogether() {
        var s=scope();writer.create(s,"INITIAL_SYNC");var key=UUID.randomUUID();
        jdbc.execute("CREATE FUNCTION financial.fail_approved_outbox() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.business_id="+s.businessId()+" THEN RAISE EXCEPTION 'test failure'; END IF; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER fail_approved_outbox BEFORE INSERT ON financial.outbox_event FOR EACH ROW EXECUTE FUNCTION financial.fail_approved_outbox()");
        try {assertThatThrownBy(()->service.save(s,7,1,key,100,assumptions(),"rollback")).isInstanceOf(org.springframework.dao.DataAccessException.class);}
        finally {jdbc.execute("DROP TRIGGER fail_approved_outbox ON financial.outbox_event");jdbc.execute("DROP FUNCTION financial.fail_approved_outbox()");}
        assertThat(count("financial_twin_version",s)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.twin_assumption_request r JOIN financial.financial_twin t USING(financial_twin_id) WHERE t.business_id=?",Long.class,s.businessId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.twin_approved_assumption a JOIN financial.financial_twin_version v USING(twin_version_id) JOIN financial.financial_twin t USING(financial_twin_id) WHERE t.business_id=?",Long.class,s.businessId())).isZero();
        assertThat(service.save(s,7,1,key,100,assumptions(),"retry").twinVersion()).isEqualTo(2);
    }
    @Test void nextMonthInheritanceBecomesPartialWithoutExtendingApprovalButNewSaveRejectsExpiredPeriod() {
        var s=scope();seed(s);writer.create(s,"INITIAL_SYNC");service.save(s,7,1,UUID.randomUUID(),100,ready(),"approve");
        var next=Clock.fixed(clock.instant().atZone(ZoneId.of("Asia/Seoul")).plusMonths(1).toInstant(),ZoneOffset.UTC);
        var nextWriter=new TwinVersionWriter(twinRepository,cashReader,debtReader,coverageReader,next,inputReader,outbox,transactions,baselineWriter,approvalRepository,anomalies);
        var inherited=nextWriter.create(s,"USER_CORRECTION",UUID.randomUUID(),new TwinCaptureContext(9,"later",999));
        var frozen=snapshots.find(s.businessId(),s.storeId(),inherited.versionNo()).orElseThrow();
        assertThat(frozen.approvedBaseline().readiness().monthly()).isFalse();
        assertThat(frozen.approvedBaseline().readiness().limitations()).contains("APPROVAL_PERIOD_EXPIRED");
        assertThat(frozen.approvedBaseline().futureCash()).isEmpty();assertThat(frozen.approvedBaseline().assumptions()).isEqualTo(ready());
        assertThat(baselines.find(frozen.twinVersionId()).orElseThrow().diagnostic().taxReserve()).isNull();
        assertThatThrownBy(()->new TwinAssumptionService(nextWriter).save(s,7,inherited.versionNo(),UUID.randomUUID(),100,ready(),"invalid-period"))
                .isInstanceOf(com.ssafy.apseogage.financial.common.error.BusinessException.class);
        assertThat(count("financial_twin_version",s)).isEqualTo(3);
    }
    @Test void replacementSetUsesFrozenOpaqueSourceAndReplacesOnlyCurrentSet() {
        var s=scope();seed(s);String publicId="cfe_"+UUID.randomUUID();
        long source=jdbc.queryForObject("""
                INSERT INTO financial.cash_flow_event(business_id,store_id,event_type,direction,amount,flow_status,expected_at,source_type,affects_cash_balance,
                is_excluded,is_one_time,created_at,updated_at,classification_source,user_confirmed,review_status,public_id,category)
                VALUES(?,?,'BANK_TRANSACTION','OUT',500,'EXPECTED',now()+interval '1 day','BANK',true,false,false,now()-interval '1 day',now()-interval '1 day',
                'UNCLASSIFIED',true,'NEEDS_REVIEW',?,'UNKNOWN') RETURNING cash_flow_event_id
                """,Long.class,s.businessId(),s.storeId(),publicId);
        writer.create(s,"INITIAL_SYNC");var a=ready();
        var payment=new Payment("other",PaymentCategory.OTHER,500,clock.instant().atZone(ZoneId.of("Asia/Seoul")).toLocalDate().plusDays(1),PaymentState.PENDING,publicId);
        var selected=new ApprovedBaselineAssumptions(1,a.effectiveFrom(),a.effectiveTo(),a.revenue(),a.costs(),a.receipts(),List.of(payment),
                new Confirmations(Confirmation.CONFIRMED,Confirmation.CONFIRMED,Confirmation.NONE,Confirmation.NONE,Confirmation.CONFIRMED,Confirmation.CONFIRMED,Confirmation.CONFIRMED),123L);
        var saved=service.save(s,7,1,UUID.randomUUID(),100,selected,"source");assertThat(saved.readiness().monthly()).isTrue();
        var frozen=snapshots.find(s.businessId(),s.storeId(),2).orElseThrow();
        assertThat(frozen.approvedBaseline().futureCash().stream().filter(r->r.sourceKey().equals(publicId)).toList()).hasSize(1);
        assertThat(frozen.expectedFlows().getFirst().publicId()).isEqualTo(publicId);
        jdbc.update("UPDATE financial.cash_flow_event SET public_id=?,amount=900 WHERE cash_flow_event_id=?","cfe_"+UUID.randomUUID(),source);
        assertThat(snapshots.find(s.businessId(),s.storeId(),2).orElseThrow()).isEqualTo(frozen);
        var unmatched=new Cost("bad","RENT",BaselineInput.Driver.FIXED,1L,null,a.effectiveFrom(),a.effectiveTo(),"rec_missing",31,0,PaymentState.PENDING,CashTreatment.SEPARATE_PAYMENT);
        var bad=new ApprovedBaselineAssumptions(1,a.effectiveFrom(),a.effectiveTo(),a.revenue(),List.of(unmatched),a.receipts(),List.of(),a.confirmations(),0L);
        assertThatThrownBy(()->service.save(s,7,2,UUID.randomUUID(),100,bad,"missing-link")).isInstanceOf(com.ssafy.apseogage.financial.common.error.BusinessException.class);
        jdbc.update("UPDATE financial.cash_flow_event SET is_excluded=true WHERE cash_flow_event_id=?",source);
        var replacement=service.save(s,7,2,UUID.randomUUID(),222,assumptions(),"replace");
        var next=snapshots.find(s.businessId(),s.storeId(),replacement.twinVersion()).orElseThrow().approvedBaseline();
        assertThat(next.assumptions().costs()).isEmpty();assertThat(next.assumptions().otherPayments()).isEmpty();
        assertThat(next.assumptionVersion()).isNotEqualTo(frozen.approvedBaseline().assumptionVersion());assertThat(writer.refresh(s)).isEmpty();
    }
    @Test void canonicalHashIgnoresOrderAndDecimalScaleAndRejectsChangedContents() {
        var s=scope();seed(s);writer.create(s,"INITIAL_SYNC");var base=ready();var key=UUID.randomUUID();
        var a=new ApprovedBaselineAssumptions(1,base.effectiveFrom(),base.effectiveTo(),base.revenue(),base.costs(),
                List.of(new ReceiptTerm("cash",new java.math.BigDecimal(".25"),0,java.math.BigDecimal.ZERO),
                        new ReceiptTerm("card",new java.math.BigDecimal(".75"),1,java.math.BigDecimal.ZERO)),List.of(),base.confirmations(),123L);
        var first=service.save(s,7,1,key,100,a,"canonical");
        var equivalent=new ApprovedBaselineAssumptions(1,a.effectiveFrom(),a.effectiveTo(),a.revenue(),a.costs(),
                List.of(new ReceiptTerm("card",new java.math.BigDecimal(".750"),1,new java.math.BigDecimal("0.00")),
                        new ReceiptTerm("cash",new java.math.BigDecimal(".250"),0,new java.math.BigDecimal("0.00"))),List.of(),a.confirmations(),123L);
        assertThat(service.save(s,7,1,key,999,equivalent,"another")).isEqualTo(first);
        var changed=new ApprovedBaselineAssumptions(1,a.effectiveFrom(),a.effectiveTo(),a.revenue(),a.costs(),a.receipts(),List.of(),a.confirmations(),124L);
        assertThatThrownBy(()->service.save(s,7,1,key,100,changed,"changed")).isInstanceOf(com.ssafy.apseogage.financial.common.error.BusinessException.class);
    }
    @Test void overdueFixedPaymentDoesNotBecomeKnownZeroInAvailableCash() {
        var s=scope();seed(s);writer.create(s,"INITIAL_SYNC");var a=ready();
        var overdue=new Cost("rent","RENT",BaselineInput.Driver.FIXED,2000L,null,a.effectiveFrom(),a.effectiveTo(),null,1,0,PaymentState.PENDING,CashTreatment.SEPARATE_PAYMENT);
        var selected=new ApprovedBaselineAssumptions(1,a.effectiveFrom(),a.effectiveTo(),a.revenue(),List.of(overdue),a.receipts(),List.of(),a.confirmations(),123L);
        var monthEnd=Clock.fixed(a.effectiveFrom().withDayOfMonth(YearMonth.from(a.effectiveFrom()).lengthOfMonth())
                .atTime(12,0).atZone(ZoneId.of("Asia/Seoul")).toInstant(),ZoneOffset.UTC);
        var monthEndWriter=new TwinVersionWriter(twinRepository,cashReader,debtReader,coverageReader,monthEnd,inputReader,outbox,transactions,baselineWriter,approvalRepository,anomalies);
        var saved=new TwinAssumptionService(monthEndWriter).save(s,7,1,UUID.randomUUID(),999,selected,"overdue");
        assertThat(saved.readiness().monthly()).isFalse();
        var snapshot=snapshots.find(s.businessId(),s.storeId(),saved.twinVersion()).orElseThrow();
        var d=baselines.find(snapshot.twinVersionId()).orElseThrow().diagnostic();
        assertThat(d.remainingFixedCost()).isNull();assertThat(d.availableCash()).isNull();assertThat(d.taxReserve()).isEqualTo(123);
    }
    @Test void confirmedFixedPaymentWithoutTrainableSalesStillReducesAvailableCash() {
        var s=scope();seed(s);jdbc.update("DELETE FROM financial.pos_daily_sales WHERE business_id=?",s.businessId());
        writer.create(s,"INITIAL_SYNC");
        var saved=service.save(s,7,1,UUID.randomUUID(),999,ready(),"no-pos-rent");
        assertThat(saved.readiness().monthly()).isFalse();assertThat(saved.readiness().limitations()).contains("NO_TRAINING_BASIS");
        var snapshot=snapshots.find(s.businessId(),s.storeId(),saved.twinVersion()).orElseThrow();
        assertThat(snapshot.approvedBaseline().futureCash()).isEmpty();
        var d=baselines.find(snapshot.twinVersionId()).orElseThrow().diagnostic();
        assertThat(d.remainingFixedCost()).isEqualTo(2000);assertThat(d.taxReserve()).isEqualTo(123);assertThat(d.availableCash()).isEqualTo(7877);
        baselineWriter.diagnose(snapshot.twinVersionId(),s,snapshot.asOf());
        assertThat(jdbc.queryForObject("SELECT remaining_fixed_cost FROM financial.diagnostic_snapshot WHERE twin_version_id=? AND snapshot_type='DIAGNOSIS'",Long.class,snapshot.twinVersionId())).isEqualTo(2000);
    }
    @Test void overlappingLegalCostIdsEachContributeOnlyTheirOwnFixedObligation() {
        var s=scope();seed(s);writer.create(s,"INITIAL_SYNC");var a=ready();
        var extra=new Cost("rent:extra","RENT",BaselineInput.Driver.FIXED,500L,null,a.effectiveFrom(),a.effectiveTo(),null,31,0,PaymentState.PENDING,CashTreatment.SEPARATE_PAYMENT);
        var selected=new ApprovedBaselineAssumptions(1,a.effectiveFrom(),a.effectiveTo(),a.revenue(),List.of(a.costs().getFirst(),extra),a.receipts(),List.of(),a.confirmations(),123L);
        var saved=service.save(s,7,1,UUID.randomUUID(),999,selected,"overlapping-cost-ids");
        var snapshot=snapshots.find(s.businessId(),s.storeId(),saved.twinVersion()).orElseThrow();
        var d=baselines.find(snapshot.twinVersionId()).orElseThrow().diagnostic();
        assertThat(d.remainingFixedCost()).isEqualTo(2500);assertThat(d.availableCash()).isEqualTo(7377);
        assertThat(snapshot.approvedBaseline().futureCash()).anyMatch(r->r.sourceKey().equals("cost:rent:"+YearMonth.from(a.effectiveFrom())) && r.amount()==2000)
                .anyMatch(r->r.sourceKey().equals("cost:rent:extra:"+YearMonth.from(a.effectiveFrom())) && r.amount()==500);
    }
    @Test void fixedDiagnosticWithoutSalesPreservesPaymentStateMonthClampingAndEffectivePeriod() {
        record PaymentCase(String name,PaymentState state,int day,int offset,int startMonth,boolean partial,Long fixed) {}
        var a=ready();var base=YearMonth.from(a.effectiveFrom());
        var endClock=Clock.fixed(base.atEndOfMonth().atTime(12,0).atZone(ZoneId.of("Asia/Seoul")).toInstant(),ZoneOffset.UTC);
        var endWriter=new TwinVersionWriter(twinRepository,cashReader,debtReader,coverageReader,endClock,inputReader,outbox,transactions,baselineWriter,approvalRepository,anomalies);
        var cases=List.of(new PaymentCase("month-end",PaymentState.PENDING,31,0,0,false,2000L),
                new PaymentCase("paid",PaymentState.PAID,31,0,0,false,0L),
                new PaymentCase("unknown",PaymentState.UNKNOWN,31,0,0,false,null),
                new PaymentCase("overdue",PaymentState.PENDING,1,0,0,false,null),
                new PaymentCase("next-payment-month",PaymentState.PENDING,31,1,0,false,0L),
                new PaymentCase("not-effective-yet",PaymentState.PENDING,31,0,1,false,0L),
                new PaymentCase("unsupported-partial-period",PaymentState.PENDING,31,0,0,true,null));
        for(var test:cases) {
            var s=scope();seed(s);jdbc.update("DELETE FROM financial.pos_daily_sales WHERE business_id=?",s.businessId());writer.create(s,"INITIAL_SYNC");
            var cost=new Cost("rent","RENT",BaselineInput.Driver.FIXED,2000L,null,base.plusMonths(test.startMonth()).atDay(test.partial()?2:1),a.effectiveTo(),
                    null,test.day(),test.offset(),test.state(),CashTreatment.SEPARATE_PAYMENT);
            var selected=new ApprovedBaselineAssumptions(1,a.effectiveFrom(),a.effectiveTo(),a.revenue(),List.of(cost),a.receipts(),List.of(),a.confirmations(),123L);
            var saved=new TwinAssumptionService(endWriter).save(s,7,1,UUID.randomUUID(),999,selected,test.name());
            var snapshot=snapshots.find(s.businessId(),s.storeId(),saved.twinVersion()).orElseThrow();
            var d=baselines.find(snapshot.twinVersionId()).orElseThrow().diagnostic();
            assertThat(d.remainingFixedCost()).as(test.name()).isEqualTo(test.fixed());
            assertThat(d.availableCash()).as(test.name()).isEqualTo(test.fixed()==null?null:test.fixed()==2000?7877L:9877L);
        }
    }
    @Test void fixedObligationSumWithoutSalesStillRejectsUnsafeIntegerOutput() {
        var s=scope();seed(s);jdbc.update("DELETE FROM financial.pos_daily_sales WHERE business_id=?",s.businessId());writer.create(s,"INITIAL_SYNC");
        var a=ready();
        var huge=new Cost("huge","RENT",BaselineInput.Driver.FIXED,ApprovedBaselineAssumptions.MAX_SAFE_AMOUNT,null,a.effectiveFrom(),a.effectiveTo(),null,31,0,PaymentState.PENDING,CashTreatment.SEPARATE_PAYMENT);
        var selected=new ApprovedBaselineAssumptions(1,a.effectiveFrom(),a.effectiveTo(),a.revenue(),List.of(a.costs().getFirst(),huge),a.receipts(),List.of(),a.confirmations(),123L);
        assertThatThrownBy(()->service.save(s,7,1,UUID.randomUUID(),999,selected,"unsafe-fixed-sum"))
                .isInstanceOfSatisfying(com.ssafy.apseogage.financial.common.error.BusinessException.class,
                        e->assertThat(e.errorCode()).isEqualTo(com.ssafy.apseogage.financial.common.error.ErrorCode.VALIDATION_ERROR));
        assertThat(count("financial_twin_version",s)).isEqualTo(1);
    }
    @Test void availableCashRejectsSignedSafeUnderflowAndRollsBackEveryApprovalWrite() {
        var s=scope();seed(s);
        jdbc.update("UPDATE financial.financial_account SET current_balance=0 WHERE business_id=?",s.businessId());
        writer.create(s,"INITIAL_SYNC");var a=ready();var key=UUID.randomUUID();
        var unsafe=new ApprovedBaselineAssumptions(1,a.effectiveFrom(),a.effectiveTo(),a.revenue(),a.costs(),a.receipts(),a.otherPayments(),a.confirmations(),9007199254740991L);
        // 0 - 2000 - 9007199254740991 = -9007199254742991: valid long, unsafe JS integer.
        assertThatThrownBy(()->service.save(s,7,1,key,999,unsafe,"unsafe-available-cash"))
                .isInstanceOfSatisfying(com.ssafy.apseogage.financial.common.error.BusinessException.class,
                        e->assertThat(e.errorCode()).isEqualTo(com.ssafy.apseogage.financial.common.error.ErrorCode.VALIDATION_ERROR));
        assertThat(count("financial_twin_version",s)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.twin_assumption_request r JOIN financial.financial_twin t USING(financial_twin_id) WHERE t.business_id=?",Long.class,s.businessId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.twin_approved_assumption a JOIN financial.financial_twin_version v USING(twin_version_id) JOIN financial.financial_twin t USING(financial_twin_id) WHERE t.business_id=?",Long.class,s.businessId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.outbox_event WHERE business_id=?",Long.class,s.businessId())).isEqualTo(1);
        var boundary=new ApprovedBaselineAssumptions(1,a.effectiveFrom(),a.effectiveTo(),a.revenue(),a.costs(),a.receipts(),a.otherPayments(),a.confirmations(),9007199254738991L);
        var saved=service.save(s,7,1,key,999,boundary,"safe-negative-boundary");
        var snapshot=snapshots.find(s.businessId(),s.storeId(),saved.twinVersion()).orElseThrow();
        assertThat(baselines.find(snapshot.twinVersionId()).orElseThrow().diagnostic().availableCash()).isEqualTo(-9007199254740991L);
    }
    @Test void availableCashAcceptsExactPositiveSafeBoundary() {
        var s=scope();seed(s);
        jdbc.update("DELETE FROM financial.pos_daily_sales WHERE business_id=?",s.businessId());
        jdbc.update("UPDATE financial.financial_account SET current_balance=9007199254740991 WHERE business_id=?",s.businessId());
        writer.create(s,"INITIAL_SYNC");var a=assumptions();
        var selected=new ApprovedBaselineAssumptions(1,a.effectiveFrom(),a.effectiveTo(),a.revenue(),a.costs(),a.receipts(),a.otherPayments(),a.confirmations(),0L);
        var saved=service.save(s,7,1,UUID.randomUUID(),999,selected,"safe-positive-boundary");
        var snapshot=snapshots.find(s.businessId(),s.storeId(),saved.twinVersion()).orElseThrow();
        assertThat(baselines.find(snapshot.twinVersionId()).orElseThrow().diagnostic().availableCash()).isEqualTo(9007199254740991L);
    }
    @Test void positiveObservedDebtCannotBeConfirmedNone() {
        var s=scope();seed(s);
        long source=jdbc.queryForObject("""
                INSERT INTO financial.data_source(business_id,source_type,connection_status,is_mock,public_id,provides_item_level_sales,provider,created_at,updated_at)
                VALUES(?,'LOAN','CONNECTED',true,?,false,'MOCK',now(),now()) RETURNING data_source_id
                """,Long.class,s.businessId(),"ds_"+UUID.randomUUID());
        jdbc.update("INSERT INTO financial.loan_account(business_id,data_source_id,external_loan_id,product_name,outstanding_balance,created_at,updated_at) VALUES(?,?,'test-loan','Loan',100,now(),now())",s.businessId(),source);
        writer.create(s,"INITIAL_SYNC");
        assertThatThrownBy(()->service.save(s,7,1,UUID.randomUUID(),100,ready(),"debt-none"))
                .isInstanceOfSatisfying(com.ssafy.apseogage.financial.common.error.BusinessException.class,e->assertThat(e.errorCode()).isEqualTo(com.ssafy.apseogage.financial.common.error.ErrorCode.VALIDATION_ERROR));
        assertThat(count("financial_twin_version",s)).isEqualTo(1);
    }
    @Test void sourceKnownAfterAsOfIsExcludedFromFrozenObservationAndPublicMetadataStaysPrivate() {
        var s=scope();seed(s);
        jdbc.update("""
                INSERT INTO financial.cash_flow_event(business_id,store_id,event_type,direction,amount,flow_status,occurred_at,source_type,affects_cash_balance,
                is_excluded,is_one_time,created_at,updated_at,classification_source,user_confirmed,review_status,public_id,category)
                VALUES(?,?,'BANK_TRANSACTION','IN',500,'OBSERVED',now()-interval '1 minute','BANK',true,false,false,now()+interval '1 day',now()+interval '1 day',
                'UNCLASSIFIED',true,'NEEDS_REVIEW',?,'UNKNOWN')
                """,s.businessId(),s.storeId(),"cfe_"+UUID.randomUUID());
        writer.create(s,"INITIAL_SYNC");service.save(s,7,1,UUID.randomUUID(),100,ready(),"known-cutoff");
        var frozen=snapshots.find(s.businessId(),s.storeId(),2).orElseThrow();
        assertThat(baselines.find(frozen.twinVersionId()).orElseThrow().diagnostic().actualCashIn()).isZero();
        assertThat(frozen.monthToDate().actualCashIn()).isZero();assertThat(frozen.monthToDate().monthStartBalance()).isEqualTo(10000);
        String observation=jdbc.queryForObject("SELECT input_snapshot #>> '{observation,actualCash}' FROM financial.financial_twin_baseline WHERE twin_version_id=?",String.class,frozen.twinVersionId());
        assertThat(json.readTree(observation).size()).isZero();
        var context=new com.ssafy.apseogage.financial.common.web.InternalContext(7,s.businessId(),s.storeId(),"gateway-api");
        String publicView=json.writeValueAsString(views.twin(context,2L));
        assertThat(publicView).contains("\"readiness\"","\"assumptions\"").doesNotContain("approvedByUserId","userId","known-cutoff","source_record_id","pos_daily_sales_id");
        var auto=writer.create(s,"INCREMENTAL_SYNC");
        var autoWire=json.valueToTree(com.ssafy.apseogage.financial.twin.presentation.TwinSnapshotResponse.from(s.businessId(),snapshots.find(s.businessId(),s.storeId(),auto.versionNo()).orElseThrow()));
        assertThat(autoWire.path("approvedBaseline").has("userId")).isFalse();
        assertThat(autoWire.path("approvedBaseline").has("requestId")).isFalse();
        assertThat(autoWire.path("approvedBaseline").has("minimumReserveAmount")).isFalse();
    }
    private ApprovedBaselineAssumptions ready() {
        var a=assumptions();var today=clock.instant().atZone(ZoneId.of("Asia/Seoul")).toLocalDate();
        return new ApprovedBaselineAssumptions(1,a.effectiveFrom(),a.effectiveTo(),
                new Revenue(SourceScope.POS_ONLY,true,null,Map.of(),List.of(),new CurrentDay(today,0L)),
                List.of(new Cost("rent","RENT",BaselineInput.Driver.FIXED,2000L,null,a.effectiveFrom(),a.effectiveTo(),null,31,0,PaymentState.PENDING,CashTreatment.SEPARATE_PAYMENT)),
                List.of(new ReceiptTerm("cash",java.math.BigDecimal.ONE,0,java.math.BigDecimal.ZERO)),List.of(),
                new Confirmations(Confirmation.CONFIRMED,Confirmation.CONFIRMED,Confirmation.NONE,Confirmation.NONE,Confirmation.NONE,Confirmation.CONFIRMED,Confirmation.CONFIRMED),123L);
    }
    private void seed(TwinScope s) {
        long source=jdbc.queryForObject("""
                INSERT INTO financial.data_source(business_id,store_id,source_type,connection_status,is_mock,public_id,provides_item_level_sales,provider,created_at,updated_at)
                VALUES(?,?,'POS','DISCONNECTED',true,?,false,'TOSS_PLACE',now(),now()) RETURNING data_source_id
                """,Long.class,s.businessId(),s.storeId(),"ds_"+UUID.randomUUID());
        jdbc.update("INSERT INTO financial.financial_account(business_id,store_id,data_source_id,current_balance,is_primary,verification_status,created_at,updated_at) VALUES(?,?,?,10000,false,'VERIFIED',now(),now())",s.businessId(),s.storeId(),source);
        var yesterday=clock.instant().atZone(ZoneId.of("Asia/Seoul")).toLocalDate().minusDays(1);
        jdbc.update("""
                INSERT INTO financial.pos_daily_sales(sales_date,day_of_week,is_business_day,payment_method,gross_sales_amount,cancel_amount,refund_amount,net_sales_amount,order_count,
                created_at,updated_at,business_id,data_source_id,store_id) VALUES(?,'MONDAY',true,'CARD',1000,0,0,1000,1,now()-interval '1 day',now()-interval '1 day',?,?,?)
                """,yesterday,s.businessId(),source,s.storeId());
    }
    private long count(String table,TwinScope s) {
        return jdbc.queryForObject("SELECT count(*) FROM financial."+table+" v JOIN financial.financial_twin t USING(financial_twin_id) WHERE t.business_id=?",Long.class,s.businessId());
    }
}
