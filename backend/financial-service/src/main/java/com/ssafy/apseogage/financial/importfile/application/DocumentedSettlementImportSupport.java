package com.ssafy.apseogage.financial.importfile.application;

import com.fasterxml.jackson.databind.*;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.importfile.domain.*;
import com.ssafy.apseogage.financial.importfile.infrastructure.DeliveryImportRepository;
import com.ssafy.apseogage.financial.importfile.infrastructure.DeliveryImportRepository.Row;
import com.ssafy.apseogage.financial.transaction.application.*;
import com.ssafy.apseogage.financial.transaction.domain.*;
import com.ssafy.apseogage.financial.transaction.domain.DocumentedSettlementNormalizer.Statement;
import com.ssafy.apseogage.financial.settlement.application.SettlementMatchWriter;
import com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule;
import com.ssafy.apseogage.financial.settlement.infrastructure.SettlementExpectationRepository;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import static com.ssafy.apseogage.financial.importfile.infrastructure.DeliveryImportRepository.time;

/** Narrow fixture statement import: authenticated by a previously collected, scoped provider document. */
@Component
public class DocumentedSettlementImportSupport {
    public static final String FORMAT="SEED_DOCUMENTED_V1";
    private static final ObjectMapper JSON=new ObjectMapper();
    private final DeliveryImportRepository repository;
    private final JdbcTemplate jdbc;
    private final CashFlowEventWriter events;
    private final SettlementExpectationRepository expectations;
    private final SettlementMatchWriter matches;
    public DocumentedSettlementImportSupport(DeliveryImportRepository repository,JdbcTemplate jdbc,CashFlowEventWriter events,
            SettlementExpectationRepository expectations,SettlementMatchWriter matches) {
        this.repository=repository;this.jdbc=jdbc;this.events=events;this.expectations=expectations;this.matches=matches;
    }
    public record Parsed(String fileHash,String digest,List<Statement> rows,JsonNode document) {
        public Parsed {rows=List.copyOf(rows);}
    }
    public Parsed parse(long business,long store,byte[] bytes,ImportProvenance origin) {
        if(!"TEST_FIXTURE".equals(origin.kind()))throw invalid();
        var docs=documents(business,store,origin);
        if(docs.isEmpty())throw invalid();
        JsonNode uploaded;
        try {uploaded=JSON.readTree(bytes);}catch(java.io.IOException e){throw invalid();}
        var declared=docs.getFirst().path("sourceLedger").path("settlements");
        // Exact raw source equality, not trust in user-supplied fixture/hash tags or amount-only matching.
        if(uploaded==null || !uploaded.isObject() || uploaded.size()!=1 || !declared.isArray() || declared.isEmpty()
            || !declared.equals(uploaded.path("rows")))throw invalid();
        var rows=new ArrayList<Statement>();var ids=new HashSet<String>();
        for(var r:declared) {
            String ref=r.path("sourceRecordId").asText(),channel=r.path("paymentChannel").asText();
            if(!ids.add(ref) || !Set.of("CARD","DELIVERY").contains(channel))throw invalid();
            rows.add(new Statement(ref,channel,date(r,"salesPeriodStart"),date(r,"salesPeriodEnd"),r.path("grossAmount").asLong(),
                r.path("deductionAmount").asLong(),r.path("expectedNetAmount").asLong(),date(r,"expectedSettlementDate"),origin.datasetVersion(),origin.manifestHash()));
        }
        String hash=ImportDigest.bytes(bytes);
        return new Parsed(hash,ImportDigest.framed(FORMAT,hash,origin.datasetVersion(),origin.manifestHash()),rows,docs.getFirst());
    }
    /** 시연 정산 불러오기의 사전 확인. {@link #parse} 와 같은 근거 조회라 두 판정이 어긋나지 않는다. */
    public boolean collected(long business,long store,ImportProvenance origin) {
        return !documents(business,store,origin).isEmpty();
    }
    private List<JsonNode> documents(long business,long store,ImportProvenance origin) {
        return jdbc.query("""
            SELECT b.document::text FROM financial.baseline_source_document b JOIN financial.data_source d USING(data_source_id)
            WHERE b.business_id=? AND b.store_id=? AND d.business_id=b.business_id AND d.store_id=b.store_id
              AND d.is_mock AND d.provider='MOCK' AND d.seed_version=b.dataset_version
              AND (d.connection_status='CONNECTED' OR (d.connection_status='PARTIAL' AND EXISTS (
                SELECT 1 FROM financial.financial_account a WHERE a.data_source_id=d.data_source_id
                  AND a.business_id=b.business_id AND a.store_id=b.store_id AND a.verification_status='VERIFIED')))
              AND b.dataset_version=? AND b.manifest_hash=? AND b.observed_at<=now()
            ORDER BY b.observed_at,b.baseline_source_document_id
            """,(rs,n)->parseJson(rs.getString(1)),business,store,origin.datasetVersion(),origin.manifestHash());
    }
    public long source(long business,long store,ImportProvenance origin,Instant now) {
        return repository.find("select * from financial.data_source where business_id=? and store_id=? and source_type='DELIVERY_SETTLEMENT' and provider='MOCK' and is_mock=true and seed_version=?",
            business,store,origin.datasetVersion()).map(r->r.number("data_source_id")).orElseGet(()->repository.insert("""
                insert into financial.data_source(business_id,store_id,source_type,connection_status,provider,is_mock,seed_version,public_id,provides_item_level_sales,created_at,updated_at)
                values (?,?,'DELIVERY_SETTLEMENT','CONNECTED','MOCK',true,?,?,false,?,?) returning data_source_id
                """,business,store,origin.datasetVersion(),PublicId.generate(PublicId.Prefix.DATA_SOURCE).value(),time(now),time(now)));
    }
    /** Runs in the original import transaction; event and expectation owners perform all result writes. */
    public Map<String,Object> save(Row file,Parsed parsed,Clock clock) {
        long business=file.number("business_id"),store=file.number("store_id"),source=file.number("data_source_id");
        // FAILED 도 받는다 — 잘못된 수집 시도로 실패한 시드 소스를 다시 가져와 복구한다. 사용자가 끊은 DISCONNECTED 는 거절한다.
        repository.find("select * from financial.data_source where data_source_id=? and business_id=? and store_id=? and provider='MOCK' and is_mock=true and seed_version=? and connection_status in ('CONNECTED','FAILED') for update",
            source,business,store,file.provenance().datasetVersion()).orElseThrow(DocumentedSettlementImportSupport::invalid);
        int inserted=0,created=0,duplicates=0;Instant now=clock.instant();
        // 같은 트랜잭션이라 가져오기가 실패하면 함께 되돌아간다. last_success_at 은 워커가 남긴다.
        repository.update("update financial.data_source set connection_status='CONNECTED',last_error_code=null,last_error_message=null,updated_at=? where data_source_id=?",
            time(now),source);
        for(var statement:parsed.rows()) {
            var type="CARD".equals(statement.channel())?SourceRecordType.CARD_SETTLEMENT:SourceRecordType.DELIVERY_SETTLEMENT;
            String external=statement.version()+":SETTLEMENT:"+statement.sourceRef();
            int fresh=repository.update("""
                insert into financial.source_record(data_source_id,business_id,store_id,import_file_id,external_record_id,record_type,
                  received_at,payload_location,payload_hash,record_status,created_at,updated_at)
                values (?,?,?,?,?,?,?,?,?,'RECEIVED',?,?) on conflict do nothing
                """,source,business,store,file.number("import_file_id"),external,type.name(),time(now),file.text("storage_location"),parsed.fileHash(),time(now),time(now));
            long record=repository.find("select * from financial.source_record where data_source_id=? and business_id=? and store_id=? and external_record_id=?",source,business,store,external).orElseThrow().number("source_record_id");
            var result=events.write(new DocumentedSettlementNormalizer(type),new SourceRecordRef(business,store,record,type),statement);
            if(result==CashFlowWriteResult.FAILED)throw invalid();
            if(result==CashFlowWriteResult.CREATED)created++;
            long event=repository.find("select * from financial.cash_flow_event where business_id=? and store_id=? and source_record_id=? and event_type='SETTLEMENT'",business,store,record).orElseThrow().number("cash_flow_event_id");
            expectations.insertDocumentedIfAbsent(business,store,record,event,statement.channel(),statement.from(),statement.to(),statement.gross(),statement.deduction(),statement.net(),statement.dueDate(),PublicId.generate(PublicId.Prefix.SCHEDULE).value(),now);
            var expectation=repository.find("select * from financial.settlement_expectation where business_id=? and store_id=? and cash_flow_event_id=?",business,store,event).orElseThrow();
            reconcile(statement,parsed.document(),business,store,expectation.number("settlement_expectation_id"),event);
            if(fresh==1)inserted++;else duplicates++;
        }
        var summary=new LinkedHashMap<String,Object>();
        summary.put("version",1);summary.put("appliedRows",inserted);summary.put("skippedRows",0);summary.put("duplicatedRows",duplicates);
        summary.put("createdEvents",created);summary.put("cashFlowStatus","APPLIED");
        summary.put("periodFrom",parsed.rows().stream().map(Statement::from).min(LocalDate::compareTo).orElseThrow());
        summary.put("periodTo",parsed.rows().stream().map(Statement::to).max(LocalDate::compareTo).orElseThrow());
        summary.put("warnings",List.of(new ImportViews.Warning("TEST_FIXTURE","미대사 정산 내역은 확인이 필요합니다.")));
        return summary;
    }
    private void reconcile(Statement s,JsonNode document,long business,long store,long expectationId,long eventId) {
        String bankRef="tx-"+s.sourceRef();JsonNode expectedBank=null;
        for(var row:document.path("sourceLedger").path("bank"))if(bankRef.equals(row.path("sourceRecordId").asText()))expectedBank=row;
        var expectation=new SettlementMatchRule.Expectation(expectationId,business,store,eventId,s.to(),s.dueDate(),s.gross(),s.net());
        if(expectedBank==null){matches.markUnmatched(expectation);return;}
        var expected=expectedBank;
        var deposits=jdbc.query("""
            select e.cash_flow_event_id,e.public_id,e.occurred_at,e.amount
            from financial.cash_flow_event e join financial.source_record r on r.source_record_id=e.source_record_id and r.business_id=e.business_id and r.store_id=e.store_id
            join financial.financial_account a on a.financial_account_id=r.financial_account_id and a.business_id=r.business_id and a.store_id=r.store_id and a.data_source_id=r.data_source_id
            join financial.data_source d on d.data_source_id=r.data_source_id and d.business_id=r.business_id and d.store_id=r.store_id
            where e.business_id=? and e.store_id=? and r.external_record_id=? and a.external_account_id=?
              and e.direction='IN' and e.event_type='BANK_TRANSACTION' and e.flow_status='OBSERVED' and not e.is_excluded
              and e.amount=? and (e.occurred_at at time zone 'Asia/Seoul')::date=? and e.occurred_at<=now()
              and d.provider='MOCK' and d.is_mock and d.seed_version=?
              and e.event_metadata->>'currency'='KRW' and e.event_metadata->>'bankCode'=a.bank_code
              and e.event_metadata->>'externalAccountId'=a.external_account_id and e.event_metadata->>'seedVersion'=?
            for share of e,r,a,d
            """,(rs,n)->new SettlementMatchRule.Deposit(rs.getLong(1),rs.getString(2),rs.getObject(3,OffsetDateTime.class).atZoneSameInstant(ZoneId.of("Asia/Seoul")).toLocalDate(),rs.getLong(4),rs.getObject(3,OffsetDateTime.class)),
            business,store,s.version()+":BANK_TRANSACTION:"+bankRef,expected.path("externalAccountId").asText(),s.net(),date(expected,"occurredDate"),s.version(),s.version());
        if(deposits.size()!=1){matches.markUnmatched(expectation);return;}
        var decision=SettlementMatchRule.decide(expectation,deposits);
        if(decision.hasMatch())matches.link(expectation,decision.matched());else matches.markUnmatched(expectation);
    }
    private static JsonNode parseJson(String value){try{return JSON.readTree(value);}catch(java.io.IOException e){throw invalid();}}
    private static LocalDate date(JsonNode n,String key){return LocalDate.parse(n.path(key).asText());}
    private static BusinessException invalid(){return new BusinessException(ErrorCode.VALIDATION_ERROR,"수집된 같은 매장의 정산 원본과 일치해야 합니다.");}
}
