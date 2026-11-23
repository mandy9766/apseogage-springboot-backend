package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.integration.domain.NormalizedPosDailySales;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.PosPaymentMethod;
import com.ssafy.apseogage.financial.settlement.infrastructure.JdbcPosImportRepository;
import com.ssafy.apseogage.financial.twin.application.TwinSnapshotService;
import com.ssafy.apseogage.financial.twin.application.TwinVersionWriter;
import com.ssafy.apseogage.financial.twin.application.TwinBaselineWriter;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinBaselineRepository;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.Coverage;
import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import com.ssafy.apseogage.financial.twin.presentation.TwinSnapshotResponse;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class TwinBaselineIntegrationTest {
    @Autowired TwinVersionWriter writer;
    @Autowired TwinSnapshotService service;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired Clock clock;
    @Autowired TwinBaselineWriter baselines;
    @Autowired TwinBaselineRepository repository;
    @Autowired PlatformTransactionManager transactions;
    @Autowired JdbcPosImportRepository posImporter;
    static final long BUSINESS = 259020;
    static final long STORE = 259021;

    @BeforeEach @AfterEach void clean() {
        for (String table : new String[]{"diagnostic_snapshot","financial_twin_baseline","financial_twin_assumption","financial_twin_pattern","financial_twin_cash_flow"})
            jdbc.update("DELETE FROM financial."+table+" WHERE twin_version_id IN (SELECT v.twin_version_id FROM financial.financial_twin_version v JOIN financial.financial_twin t USING(financial_twin_id) WHERE t.business_id=?)",BUSINESS);
        jdbc.update("DELETE FROM financial.financial_twin_version WHERE financial_twin_id IN (SELECT financial_twin_id FROM financial.financial_twin WHERE business_id=?)",BUSINESS);
        for (String table : new String[]{"financial_twin","outbox_event","cash_flow_event","pos_daily_sales","source_record","financial_account","loan_account","data_source"})
            jdbc.update("DELETE FROM financial."+table+" WHERE business_id=?",BUSINESS);
    }

    @Test void sameVersionRetriesReadFrozenInputsAndDiagnosticsAreIdempotent() {
        insertSale(100);
        var version = writer.create(new TwinScope(BUSINESS, STORE), "INITIAL_SYNC");
        var projection = repository.find(version.twinVersionId()).orElseThrow();
        jdbc.update("UPDATE financial.pos_daily_sales SET net_sales_amount=99999 WHERE business_id=?", BUSINESS);
        var retried=new TransactionTemplate(transactions).execute(status -> baselines.create(version.twinVersionId(), new TwinScope(BUSINESS, STORE), projection.forecastBasis().asOf(),
                "INITIAL_SYNC", 9999, false));
        assertThat(retried).isEqualTo(projection);
        baselines.diagnose(version.twinVersionId(), new TwinScope(BUSINESS, STORE), projection.forecastBasis().asOf());
        baselines.diagnose(version.twinVersionId(), new TwinScope(BUSINESS, STORE), projection.forecastBasis().asOf());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.diagnostic_snapshot WHERE twin_version_id=?", Integer.class,
                version.twinVersionId())).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT available_cash FROM financial.diagnostic_snapshot WHERE twin_version_id=? AND snapshot_type='INITIAL_REPORT'",
                Long.class, version.twinVersionId())).isNull();
        assertThat(projection.diagnostic().eligibleMonthCount()).isZero();
        assertThat(projection.diagnostic().analyzedMonths()).hasSize(12);
        assertThat(projection.diagnostic().completedComparisonMonths()).hasSize(12);
        assertThat(projection.diagnostic().cashBalanceCoverage().name()).isEqualTo("INCOMPLETE");
        assertThatThrownBy(() -> baselines.diagnose(version.twinVersionId(), TwinScope.shared(BUSINESS), projection.forecastBasis().asOf()))
                .hasMessageContaining("scope mismatch");
    }

    @Test void debtAndBaselineShareOneFrozenVersionAcrossIdempotentRetriesAndSourceChanges() {
        insertSale(100);
        String sourcePublicId = PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
        long source = jdbc.queryForObject("""
                INSERT INTO financial.data_source(business_id,source_type,connection_status,is_mock,
                    public_id,provides_item_level_sales,provider,created_at,updated_at)
                VALUES (?,'LOAN','CONNECTED',true,?,false,'MOCK',now(),now()) RETURNING data_source_id
                """, Long.class, BUSINESS, sourcePublicId);
        jdbc.update("""
                INSERT INTO financial.loan_account(business_id,data_source_id,external_loan_id,product_name,
                    outstanding_balance,repayment_amount,last_synced_at,created_at,updated_at)
                VALUES (?,?,'frozen-loan','Frozen loan',28400000,300000,now(),now(),now())
                """, BUSINESS, source);
        var scope = new TwinScope(BUSINESS, STORE);
        var key = java.util.UUID.randomUUID();
        var version = writer.create(scope, "INITIAL_SYNC", key);
        var projection = repository.find(version.twinVersionId()).orElseThrow();
        var first = mapper.valueToTree(TwinSnapshotResponse.from(BUSINESS,
                service.find(BUSINESS, STORE, version.versionNo()).orElseThrow()));
        assertThat(first.path("debtSchedule").size()).isEqualTo(1);
        assertThat(first.path("debtSchedule").get(0).path("outstandingBalance").asLong()).isEqualTo(28_400_000);
        assertThat(first.path("debtBalance").asLong()).isEqualTo(28_400_000);
        assertThat(first.path("monthlyBaseline").size()).isEqualTo(12);
        assertThat(first.path("monthToDate").path("monthStartBalance").asLong()).isZero();
        assertThat(first.path("monthToDate").path("actualCashIn").asLong()).isZero();
        assertThat(first.path("monthToDate").path("actualCashOut").asLong()).isZero();
        assertThat(projection.monthlyBaseline().get(1).revenue())
                .isEqualTo(java.time.YearMonth.parse(projection.monthlyBaseline().get(1).month()).lengthOfMonth() * 100L);
        assertThat(first.path("monthlyBaseline").get(0).path("dataStatus").path("cash").asString())
                .isEqualTo("INCOMPLETE");
        assertThat(first.path("monthlyBaseline").get(0).path("cashIn").isMissingNode()).isTrue();
        jdbc.update("UPDATE financial.loan_account SET outstanding_balance=27000000,product_name='Changed loan' WHERE business_id=?", BUSINESS);
        jdbc.update("UPDATE financial.pos_daily_sales SET net_sales_amount=9999 WHERE business_id=?", BUSINESS);
        assertThat(writer.create(scope, "INITIAL_SYNC", key)).isEqualTo(version);
        assertThat(repository.find(version.twinVersionId()).orElseThrow()).isEqualTo(projection);
        var replayed = mapper.valueToTree(TwinSnapshotResponse.from(BUSINESS,
                service.find(BUSINESS, STORE, version.versionNo()).orElseThrow()));
        assertThat(replayed).isEqualTo(first);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.outbox_event WHERE business_id=?", Integer.class, BUSINESS)).isEqualTo(1);
        var changed = writer.create(scope, "INCREMENTAL_SYNC");
        assertThat(changed.versionNo()).isEqualTo(2);
        var latest = service.find(BUSINESS, STORE, changed.versionNo()).orElseThrow();
        assertThat(latest.debtBalance()).isEqualTo(27_000_000);
        assertThat(latest.debtSchedule().getFirst().productName()).isEqualTo("Changed loan");
        assertThat(latest.monthlyBaseline().get(1).revenue())
                .isEqualTo(java.time.YearMonth.parse(latest.monthlyBaseline().get(1).month()).lengthOfMonth() * 9999L);
        var historical = mapper.valueToTree(TwinSnapshotResponse.from(BUSINESS,
                service.find(BUSINESS, STORE, version.versionNo()).orElseThrow()));
        assertThat(historical).isEqualTo(first);
    }

    @Test void sharedTwinHasNoInventedStoreDiagnostic() {
        insertSale(100);
        var version=writer.create(TwinScope.shared(BUSINESS),"INITIAL_SYNC");
        assertThat(repository.find(version.twinVersionId())).isPresent();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.diagnostic_snapshot WHERE twin_version_id=?",Integer.class,version.twinVersionId())).isZero();
    }

    @Test void actualZeroSalesProducesTwelveZeroEstimatesButNoEvidenceProducesNone() {
        insertSale(0);
        var zero=writer.create(new TwinScope(BUSINESS,STORE),"INITIAL_SYNC");
        assertThat(repository.find(zero.twinVersionId()).orElseThrow().monthlyBaseline()).hasSize(12)
                .allSatisfy(m -> assertThat(m.revenue()).isZero());
        var absent=writer.create(new TwinScope(BUSINESS,STORE+1),"INITIAL_SYNC");
        assertThat(repository.find(absent.twinVersionId()).orElseThrow().monthlyBaseline()).isNull();
    }

    @Test void ambiguousDuplicateSalesAreNotSummedAsExtraRevenue() {
        insertSale(100); insertSale(900);
        var version=writer.create(new TwinScope(BUSINESS,STORE),"INITIAL_SYNC");
        var result=repository.find(version.twinVersionId()).orElseThrow();
        assertThat(result.monthlyBaseline()).isNull();
        assertThat(result.forecastBasis().limitations()).contains("AMBIGUOUS_DUPLICATE_POS_DAY_CHANNEL");
    }

    @Test void differentPaymentMethodsAreSummedOnceAndBankCashIsNotSales() {
        insertSale(100); long second=insertSale(40);
        jdbc.update("UPDATE financial.pos_daily_sales SET payment_method='CASH' WHERE data_source_id=?",second);
        insertEvent("BANK_TRANSACTION","BANK",900000,true,null,false);
        var version=writer.create(new TwinScope(BUSINESS,STORE),"INITIAL_SYNC");
        var result=repository.find(version.twinVersionId()).orElseThrow();
        var next=result.monthlyBaseline().get(1);
        assertThat(next.revenue()).isEqualTo(java.time.YearMonth.parse(next.month()).lengthOfMonth()*140L);
        assertThat(result.diagnostic().actualCashIn()).isEqualTo(900000L);
        assertThat(result.monthlyBaseline().getFirst().cashIn()).isNull();
    }

    @Test void sourceTypeAndReconciliationAreFrozenAndRawDescriptionsAreNotTransported() {
        insertSale(100);
        long event=insertEvent("SETTLEMENT","CARD_SETTLEMENT",97,true,null,false);
        jdbc.update("UPDATE financial.cash_flow_event SET flow_status='EXPECTED',expected_at=now()+interval '2 days',description='raw merchant secret' WHERE cash_flow_event_id=?",event);
        var version=writer.create(new TwinScope(BUSINESS,STORE),"INITIAL_SYNC");
        jdbc.update("UPDATE financial.cash_flow_event SET source_type='CHANGED' WHERE cash_flow_event_id=?",event);
        var snapshot=service.find(BUSINESS,STORE,version.versionNo()).orElseThrow();
        assertThat(snapshot.expectedFlows().getFirst().sourceType()).isEqualTo("CARD_SETTLEMENT");
        var response=mapper.valueToTree(TwinSnapshotResponse.from(BUSINESS,snapshot));
        assertThat(response.path("expectedFlows").get(0).path("reconciliationStatus").asString()).isEqualTo("UNKNOWN");
        assertThat(response.toString()).doesNotContain("raw merchant secret", "posObservations", "createdBy");
    }

    @Test void oneTimePosIsPreservedInActualsButCannotTrainTheFuture() {
        long source=insertSale(100);
        long record=jdbc.queryForObject("""
                INSERT INTO financial.source_record(data_source_id,business_id,store_id,external_record_id,record_type,received_at,record_status,created_at,updated_at)
                VALUES (?,?,?,'be020-sale','POS_DAILY_SALES',now()-interval '1 day','NORMALIZED',now()-interval '1 day',now()-interval '1 day') RETURNING source_record_id
                """,Long.class,source,BUSINESS,STORE);
        jdbc.update("UPDATE financial.pos_daily_sales SET source_record_id=? WHERE data_source_id=?",record,source);
        insertEvent("POS_SALE","POS",100,false,record,true);
        var version=writer.create(new TwinScope(BUSINESS,STORE),"INITIAL_SYNC");
        var result=repository.find(version.twinVersionId()).orElseThrow();
        assertThat(result.monthlyBaseline()).isNull();
        assertThat(result.forecastBasis().limitations()).contains("ONE_TIME_POS_DAY_EXCLUDED_FROM_TRAINING");
        assertThat(jdbc.queryForObject("SELECT input_snapshot #>> '{salesDays,0,revenue}' FROM financial.financial_twin_baseline WHERE twin_version_id=?",
                String.class,version.twinVersionId())).isEqualTo("100");
    }

    @Test void approvedMaterialAssumptionsAreScopedFrozenAndNeverAttestAllCosts() {
        insertSale(100);
        var prior=writer.create(new TwinScope(BUSINESS,STORE),"INITIAL_SYNC");
        jdbc.update("""
                INSERT INTO financial.financial_twin_assumption(twin_version_id,assumption_type,value_type,rate_value,
                effective_from,effective_to,assumption_source,created_at,created_by_user_id)
                VALUES (?,'MATERIAL_COST_RATE','RATE',.35,'2026-01-01T00:00:00+09:00','2028-12-31T00:00:00+09:00','USER_APPROVED',now()-interval '1 day',7)
                """,prior.twinVersionId());
        var next=writer.create(new TwinScope(BUSINESS,STORE),"ASSUMPTION_CHANGE");
        var frozen=repository.find(next.twinVersionId()).orElseThrow();
        assertThat(frozen.costComponents()).hasSize(1);
        assertThat(frozen.costComponents().getFirst().rate()).isEqualByComparingTo(".35");
        /*
          확정된 항목이 하나라도 있으면 금액은 보여주되 완전하다고 말하지 않는다 (FR-TWIN-008,
          a7ddea4d). 이 테스트가 지키는 것은 "전부 확인했다고 주장하지 않는다" 이지 금액이
          비어 있다는 것이 아니다 — 그 보증은 dataStatus 가 진다.
        */
        assertThat(frozen.monthlyBaseline().getFirst().cost()).isNotNull();
        assertThat(frozen.monthlyBaseline().getFirst().dataStatus().cost()).isEqualTo(Coverage.INCOMPLETE);
        jdbc.update("UPDATE financial.financial_twin_assumption SET rate_value=.99 WHERE twin_version_id=?",prior.twinVersionId());
        assertThat(repository.find(next.twinVersionId()).orElseThrow()).isEqualTo(frozen);
        var changed=writer.create(new TwinScope(BUSINESS,STORE),"ASSUMPTION_CHANGE");
        assertThat(repository.find(changed.twinVersionId()).orElseThrow().forecastBasis().assumptionVersion())
                .isNotEqualTo(frozen.forecastBasis().assumptionVersion());
        var other=writer.create(new TwinScope(BUSINESS,STORE+1),"INITIAL_SYNC");
        assertThat(repository.find(other.twinVersionId()).orElseThrow().costComponents()).isEmpty();
    }

    @Test
    void freezesRealPosProjectionWithoutInventingUnknownCostsOrCoverage() {
        insertSale(100);
        var version = writer.create(new TwinScope(BUSINESS, STORE), "INITIAL_SYNC");
        var first = mapper.valueToTree(TwinSnapshotResponse.from(BUSINESS,
                service.find(BUSINESS, STORE, version.versionNo()).orElseThrow()));
        assertThat(first.path("monthlyBaseline").size()).isEqualTo(12);
        assertThat(first.path("monthlyBaseline").get(0).path("dataStatus").path("cost").asString())
                .isEqualTo("INCOMPLETE");
        assertThat(first.path("monthlyBaseline").get(0).path("cost").isMissingNode()).isTrue();
        jdbc.update("UPDATE financial.pos_daily_sales SET net_sales_amount=9999 WHERE business_id=?", BUSINESS);
        var after = mapper.valueToTree(TwinSnapshotResponse.from(BUSINESS,
                service.find(BUSINESS, STORE, version.versionNo()).orElseThrow()));
        assertThat(after).isEqualTo(first);
        assertThat(service.find(BUSINESS, STORE + 1, version.versionNo())).isEmpty();
        assertThat(service.find(BUSINESS + 1, STORE, version.versionNo())).isEmpty();
    }

    @Test void refreshDetectsRawPosAndOneTimeAndAssumptionChangesWithoutAdvancingOtherStore() {
        insertSale(100);
        var scope=new TwinScope(BUSINESS,STORE);
        var first=writer.refresh(scope).orElseThrow();
        assertThat(writer.refresh(scope)).isEmpty();
        jdbc.update("UPDATE financial.pos_daily_sales SET net_sales_amount=200 WHERE business_id=?",BUSINESS);
        assertThat(writer.refresh(scope).orElseThrow().versionNo()).isEqualTo(2);
        assertThat(repository.find(first.twinVersionId()).orElseThrow().monthlyBaseline().get(1).revenue())
                .isNotEqualTo(repository.find(service.find(BUSINESS,STORE,2).orElseThrow().twinVersionId()).orElseThrow().monthlyBaseline().get(1).revenue());
        long flow=insertEvent("POS_SALE","POS",100,false,null,false);
        writer.refresh(scope);
        jdbc.update("UPDATE financial.cash_flow_event SET is_one_time=true WHERE cash_flow_event_id=?",flow);
        assertThat(writer.refresh(scope)).isPresent();
        var other=new TwinScope(BUSINESS,STORE+1);
        writer.refresh(other);
        jdbc.update("""
                INSERT INTO financial.financial_twin_assumption(twin_version_id,assumption_type,value_type,rate_value,
                  effective_from,effective_to,assumption_source,created_at,created_by_user_id)
                VALUES (?,'MATERIAL_COST_RATE','RATE',.35,'2026-01-01T00:00:00+09:00','2028-12-31T00:00:00+09:00','USER_APPROVED',now(),7)
                """,first.twinVersionId());
        assertThat(writer.refresh(scope)).isPresent();
        assertThat(writer.refresh(other)).isEmpty();
        assertThat(writer.refresh(scope)).isEmpty();
    }

    @Test void unsupportedTextAssumptionIsFrozenExactlyWithoutLeakingIntoTransport() {
        insertSale(100);
        var prior = writer.create(new TwinScope(BUSINESS, STORE), "INITIAL_SYNC");
        insertTextAssumption(prior.twinVersionId(), "private original 가정");
        var frozen = writer.create(new TwinScope(BUSINESS, STORE), "ASSUMPTION_CHANGE");
        assertThat(jdbc.queryForObject("SELECT input_snapshot #>> '{assumptions,0,text}' FROM financial.financial_twin_baseline WHERE twin_version_id=?",
                String.class, frozen.twinVersionId())).isEqualTo("private original 가정");
        var projection = repository.find(frozen.twinVersionId()).orElseThrow();
        assertThat(projection.costComponents()).isEmpty();
        assertThat(projection.forecastBasis().limitations()).contains("UNSUPPORTED_OR_UNAPPROVED_ASSUMPTION");
        assertThat(mapper.writeValueAsString(TwinSnapshotResponse.from(BUSINESS,
                service.find(BUSINESS, STORE, frozen.versionNo()).orElseThrow()))).doesNotContain("private original 가정", "text_value");
    }

    @Test void textOnlyAssumptionEditCreatesNewVersionAndPreservesOriginalEvidence() {
        insertSale(100);
        var scope = new TwinScope(BUSINESS, STORE);
        var first = writer.refresh(scope).orElseThrow();
        insertTextAssumption(first.twinVersionId(), "original text");
        var original = writer.refresh(scope).orElseThrow();
        var before = repository.find(original.twinVersionId()).orElseThrow();
        jdbc.update("UPDATE financial.financial_twin_assumption SET text_value='changed text' WHERE twin_version_id=?", first.twinVersionId());
        var changed = writer.refresh(scope);
        assertThat(changed).isPresent();
        assertThat(repository.find(changed.orElseThrow().twinVersionId()).orElseThrow().forecastBasis().assumptionVersion())
                .isNotEqualTo(before.forecastBasis().assumptionVersion());
        assertThat(jdbc.queryForObject("SELECT input_snapshot #>> '{assumptions,0,text}' FROM financial.financial_twin_baseline WHERE twin_version_id=?",
                String.class, original.twinVersionId())).isEqualTo("original text");
        assertThat(repository.find(original.twinVersionId()).orElseThrow()).isEqualTo(before);
        assertThat(writer.refresh(scope)).isEmpty();
    }

    void insertTextAssumption(long version, String value) {
        jdbc.update("""
                INSERT INTO financial.financial_twin_assumption(twin_version_id,assumption_type,value_type,text_value,
                    assumption_source,created_at,created_by_user_id)
                VALUES (?,'SEASONALITY','TEXT',?,'USER_APPROVED',now(),7)
                """, version, value);
    }

    @Test void identicalImporterReplayDoesNotChangeKnownAtOrCreateANewVersion() {
        long source=insertSale(100);
        var scope=new TwinScope(BUSINESS,STORE);
        var first=writer.refresh(scope).orElseThrow();
        var before=jdbc.queryForMap("SELECT created_at,updated_at FROM financial.pos_daily_sales WHERE data_source_id=?",source);
        var row=new NormalizedPosDailySales(BUSINESS,ProviderCode.MOCK,"store",clock.instant().atZone(ZoneId.of("Asia/Seoul")).toLocalDate().minusDays(1),
                PosPaymentMethod.CARD,100,0,0,100,1,true);
        // Identical rows return before an import/source insert; this path does not need an import FK.
        var inserted=new TransactionTemplate(transactions).execute(status -> posImporter.insertIfNew(
                new JdbcPosImportRepository.FileContext(source,"POS","POS","SUCCEEDED","DISCONNECTED","hash","private"),
                BUSINESS,STORE,0,row,"fingerprint","payload",clock.instant().atOffset(java.time.ZoneOffset.UTC)));
        assertThat(inserted).isFalse();
        assertThat(jdbc.queryForMap("SELECT created_at,updated_at FROM financial.pos_daily_sales WHERE data_source_id=?",source)).isEqualTo(before);
        assertThat(writer.refresh(scope)).isEmpty();
        assertThat(repository.find(first.twinVersionId())).isPresent();
    }

    @Test void arithmeticFailureRollsBackVersionBaselineDiagnosticRequestAndOutbox() {
        insertSale(Long.MAX_VALUE);
        var key=java.util.UUID.randomUUID();
        assertThatThrownBy(() -> writer.create(new TwinScope(BUSINESS,STORE),"INITIAL_SYNC",key)).isInstanceOf(ArithmeticException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.financial_twin WHERE business_id=?",Integer.class,BUSINESS)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.diagnostic_snapshot WHERE business_id=?",Integer.class,BUSINESS)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.outbox_event WHERE business_id=?",Integer.class,BUSINESS)).isZero();
        jdbc.update("UPDATE financial.pos_daily_sales SET net_sales_amount=100 WHERE business_id=?",BUSINESS);
        assertThat(writer.create(new TwinScope(BUSINESS,STORE),"INITIAL_SYNC",key).versionNo()).isEqualTo(1);
    }

    long insertSale(long amount) {
        String id = PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
        jdbc.update("""
                INSERT INTO financial.data_source (business_id,store_id,source_type,connection_status,
                    is_mock,public_id,provides_item_level_sales,provider,created_at,updated_at)
                VALUES (?,?,'POS','DISCONNECTED',true,?,false,'TOSS_PLACE',now(),now())
                """, BUSINESS, STORE, id);
        long source = jdbc.queryForObject("SELECT data_source_id FROM financial.data_source WHERE public_id=?", Long.class, id);
        LocalDate date = clock.instant().atZone(ZoneId.of("Asia/Seoul")).toLocalDate().minusDays(1);
        jdbc.update("""
                INSERT INTO financial.pos_daily_sales (sales_date,day_of_week,is_business_day,payment_method,
                    gross_sales_amount,cancel_amount,refund_amount,net_sales_amount,order_count,
                    created_at,updated_at,business_id,data_source_id,store_id)
                VALUES (?,'MONDAY',true,'CARD',?,0,0,?,1,now()-interval '1 day',now()-interval '1 day',?,?,?)
                """, date, amount, amount, BUSINESS, source, STORE);
        return source;
    }

    long insertEvent(String type,String source,long amount,boolean affects,Long record,boolean oneTime) {
        return jdbc.queryForObject("""
                INSERT INTO financial.cash_flow_event(business_id,store_id,source_record_id,event_type,direction,amount,flow_status,occurred_at,
                  source_type,affects_cash_balance,is_excluded,is_one_time,created_at,updated_at,classification_source,user_confirmed,review_status,public_id)
                VALUES (?,?,?,?,'IN',?,'OBSERVED',now()-interval '1 day',?,?,false,?,now()-interval '1 day',now()-interval '1 day',
                  'UNCLASSIFIED',true,'NEEDS_REVIEW',?) RETURNING cash_flow_event_id
                """,Long.class,BUSINESS,STORE,record,type,amount,source,affects,oneTime,PublicId.generate(PublicId.Prefix.CASH_FLOW_EVENT).value());
    }
}
