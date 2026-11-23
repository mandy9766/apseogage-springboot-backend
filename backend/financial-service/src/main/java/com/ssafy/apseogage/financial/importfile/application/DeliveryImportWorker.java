package com.ssafy.apseogage.financial.importfile.application;

import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.common.event.*;
import com.ssafy.apseogage.financial.importfile.domain.*;
import com.ssafy.apseogage.financial.importfile.infrastructure.DeliveryImportRepository;
import com.ssafy.apseogage.financial.importfile.infrastructure.DeliveryImportRepository.Row;
import com.ssafy.apseogage.financial.integration.infrastructure.settlementfile.CoupangEatsStatementParser;
import java.time.Clock;
import java.util.*;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;
import static com.ssafy.apseogage.financial.importfile.infrastructure.DeliveryImportRepository.time;

/** Original I/O precedes the single statement/source/result/processed-event commit. */
@Service
public class DeliveryImportWorker {
    private final DeliveryImportRepository repository;
    private final ImportObjectStorage storage;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final PosFileImportSupport pos;
    private final DocumentedSettlementImportSupport documented;
    private final CoupangEatsStatementParser parser=new CoupangEatsStatementParser();
    public DeliveryImportWorker(DeliveryImportRepository repository, ImportObjectStorage storage,ObjectMapper mapper,Clock clock,PosFileImportSupport pos,DocumentedSettlementImportSupport documented) {
        this.repository=repository; this.storage=storage; this.mapper=mapper; this.clock=clock; this.pos=pos;this.documented=documented;
    }
    public void process(EventEnvelope event) {
        if(!Topics.FINANCIAL_SYNC_REQUESTED.equals(event.eventType()) || event.schemaVersion()!=1 || event.businessId()<=0) throw new IllegalArgumentException("Unsupported import event");
        var payload=mapper.valueToTree(event.payload());
        if(!payload.isObject() || payload.size()!=4 || !"IMPORT".equals(payload.path("jobType").asText())
                || !payload.path("jobId").isTextual() || !payload.path("importId").isTextual()
                || !payload.path("storeId").isIntegralNumber() || !payload.path("storeId").canConvertToLong()
                || payload.path("storeId").asLong()<=0) throw new IllegalArgumentException("Unsupported import payload");
        String jobId=payload.path("jobId").asText(), importId=payload.path("importId").asText();
        long store=payload.path("storeId").asLong();
        Row snapshot=repository.transaction(() -> {
            repository.lock(event.eventId().getMostSignificantBits());
            repository.lock(event.businessId());
            Row row=scope(event.businessId(),store,jobId,importId);
            if(!event.eventId().toString().equals(row.json("import_event_id"))) throw BusinessException.notFound();
            if(processed(event)) return null;
            if("SUCCEEDED".equals(row.text("job_status"))) { markProcessed(event); return null; }
            if(!Set.of("QUEUED","RUNNING").contains(row.text("job_status")) || row.number("active_job_id")!=row.number("job_id")) return null;
            repository.update("update financial.sync_job set status='RUNNING',current_stage='PREPARING',started_at=coalesce(started_at,?),updated_at=? where sync_job_id=?",time(clock.instant()),time(clock.instant()),row.number("job_id"));
            return row;
        });
        if(snapshot==null) return;
        try (var trace = com.ssafy.apseogage.financial.common.web.JobTraceScope.open(snapshot.text("trace_request_id"), jobId)) {
            org.slf4j.MDC.put("eventId", event.eventId().toString());
            org.slf4j.LoggerFactory.getLogger(DeliveryImportWorker.class).info("import.execution.started jobId={}",jobId);
            try {
                byte[] content=storage.read(snapshot.text("storage_location"));
                if(content.length>ImportObjectStorage.MAX_BYTES || !ImportDigest.bytes(content).equals(snapshot.text("file_hash"))) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
                boolean isPos="POS_SALES".equals(snapshot.text("file_type"));
                boolean isDocumented=DocumentedSettlementImportSupport.FORMAT.equals(snapshot.text("format_version"));
                var posParsed=isPos?pos.parse(event.businessId(),content):null;
                var documentedParsed=isDocumented?documented.parse(event.businessId(),store,content,snapshot.provenance()):null;
                var parsed=isPos || isDocumented?null:parser.parse(content);
                var metadata=DeliveryImportService.readMetadata(mapper,snapshot);
                if(isPos) {
                    if(!PosFileImportSupport.FORMAT.equals(snapshot.text("format_version")) || !posParsed.digest().equals(snapshot.text("validation_result_hash"))
                        || posParsed.rows().validRows().isEmpty() || ("ABORT_ALL".equals(snapshot.text("error_row_policy")) && !metadata.errors().isEmpty())) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
                } else if(isDocumented) {
                    if(!documentedParsed.digest().equals(snapshot.text("validation_result_hash")))throw new BusinessException(ErrorCode.VALIDATION_ERROR);
                } else if(!parsed.formatVersion().equals(snapshot.text("format_version")) || !ImportDigest.result(parsed).equals(snapshot.text("validation_result_hash"))
                        || parsed.rows().isEmpty() || parsed.errors().stream().anyMatch(e -> e.rowNumber()==0)
                        || ("ABORT_ALL".equals(snapshot.text("error_row_policy")) && !parsed.errors().isEmpty())) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
                repository.transaction(() -> {
                    repository.lock(event.eventId().getMostSignificantBits());
                    repository.lock(event.businessId());
                    Row current=scope(event.businessId(),store,jobId,importId);
                    if(processed(event)) return null;
                    if("SUCCEEDED".equals(current.text("job_status"))) { markProcessed(event); return null; }
                    if(!Set.of("RUNNING","QUEUED").contains(current.text("job_status")) || current.number("active_job_id")!=current.number("job_id")) return null;
                    repository.update("update financial.sync_job set current_stage='SAVING' where sync_job_id=?",current.number("job_id"));
                    Map<String,Object> summary;
                    if(isPos) {
                        summary=pos.save(current,posParsed,new HashSet<>(metadata.excludedRows()),clock);
                    } else if(isDocumented) {
                        summary=documented.save(current,documentedParsed,clock);
                    } else {
                    for(var row : parsed.rows()) {
                        String fingerprint=ImportDigest.framed("STATEMENT_FILE_ROW_V1",parsed.fileSha256(),row.sheetName(),row.rowNumber(),row.rowSha256());
                        long source=repository.insert("insert into financial.source_record(data_source_id,business_id,source_fingerprint,record_type,received_at,payload_location,payload_hash,record_status,created_at,updated_at,import_file_id,store_id) values (?,?,?,'DELIVERY_SETTLEMENT',?,?,?,'NORMALIZED',?,?,?,?) returning source_record_id",
                            current.number("data_source_id"),event.businessId(),fingerprint,time(clock.instant()),current.text("storage_location"),row.rowSha256(),time(clock.instant()),time(clock.instant()),current.number("import_file_id"),store);
                        repository.update("insert into financial.delivery_statement_row(import_file_id,source_record_id,business_id,store_id,sheet_name,row_number,format_version,amounts,source_cells,source_row_hash,created_at) values (?,?,?,?,?,?,?,?::jsonb,?::jsonb,?,?)",
                            current.number("import_file_id"),source,event.businessId(),store,row.sheetName(),row.rowNumber(),parsed.formatVersion(),mapper.writeValueAsString(row.amounts()),mapper.writeValueAsString(row.sourceCells()),row.rowSha256(),time(clock.instant()));
                    }
                    summary=new LinkedHashMap<String,Object>();
                    int invalid=(int)parsed.errors().stream().map(e -> e.sheetName()+":"+e.rowNumber()).distinct().count();
                    summary.put("version",1); summary.put("appliedRows",parsed.rows().size()); summary.put("skippedRows",invalid);
                    summary.put("duplicatedRows",0); summary.put("createdEvents",0); summary.put("cashFlowStatus","NOT_APPLIED");
                    summary.put("periodFrom",null); summary.put("periodTo",null); summary.put("warnings",ImportViews.warnings());
                    }
                    repository.update("update financial.import_file set status='SUCCEEDED',result_summary=?::jsonb,completed_at=?,updated_at=? where import_file_id=?",
                        mapper.writeValueAsString(summary),time(clock.instant()),time(clock.instant()),current.number("import_file_id"));
                    int applied=(Integer)summary.get("appliedRows"), skipped=(Integer)summary.get("skippedRows"), duplicates=(Integer)summary.get("duplicatedRows");
                    repository.update("update financial.sync_job set status='SUCCEEDED',current_stage='COMPLETED',progress_percent=100,processed_count=?,created_count=?,failed_count=?,duplicate_count=?,completed_at=?,updated_at=?,error_code=null,error_message=null where sync_job_id=?",
                        applied+skipped+duplicates,applied,skipped,duplicates,time(clock.instant()),time(clock.instant()),current.number("job_id"));
                    // 가져오기 성공을 소스에 남긴다. 상태는 바꾸지 않는다 — 파일 소스는 DISCONNECTED 라야
                    // 사업장 단위 수집 대상에서 빠진다 (Spec 2026-09-25-demo-rehearsal-fixes §4).
                    repository.update("update financial.data_source set last_success_at=?,updated_at=? where data_source_id=? and business_id=?",
                        time(clock.instant()),time(clock.instant()),current.number("data_source_id"),event.businessId());
                    markProcessed(event);
                    return null;
                });
                org.slf4j.LoggerFactory.getLogger(DeliveryImportWorker.class).info("import.execution.finished jobId={}",jobId);
            } catch(RuntimeException failure) {
                org.slf4j.LoggerFactory.getLogger(DeliveryImportWorker.class).warn("import.execution.failed jobId={} cause={}",jobId,failure.getClass().getSimpleName());
                // A commit acknowledgement can fail after commit. Never replace durable success with failure.
                repository.transaction(() -> {
                    repository.lock(event.businessId()); Row row=scope(event.businessId(),store,jobId,importId);
                    if(!Set.of("RUNNING","QUEUED").contains(row.text("job_status")) || row.number("active_job_id")!=row.number("job_id")) return null;
                    ErrorCode code=failure instanceof BusinessException business && business.errorCode()!=ErrorCode.SERVICE_UNAVAILABLE ? ErrorCode.VALIDATION_ERROR : ErrorCode.SERVICE_UNAVAILABLE;
                    repository.update("update financial.sync_job set status='FAILED',progress_percent=0,processed_count=0,created_count=0,completed_at=?,updated_at=?,error_code=?,error_message=? where sync_job_id=?",
                        time(clock.instant()),time(clock.instant()),code.name(),code.message(),row.number("job_id"));
                    repository.update("update financial.import_file set status='FAILED',completed_at=?,updated_at=? where import_file_id=?",time(clock.instant()),time(clock.instant()),row.number("import_file_id"));
                    return null;
                });
            }
        }
    }
    private Row scope(long business,long store,String job,String file) {
        return repository.find("select f.*,j.sync_job_id as job_id,j.status as job_status,j.request_id as trace_request_id,j.import_event_id,f.sync_job_id as active_job_id from financial.import_file f join financial.sync_job j on j.import_file_id=f.import_file_id where f.business_id=? and f.store_id=? and f.public_id=? and j.public_id=? and j.business_id=f.business_id and j.store_id=f.store_id and j.job_type='IMPORT' for update of f,j",business,store,file,job).orElseThrow(BusinessException::notFound);
    }
    private void markProcessed(EventEnvelope event) {
        repository.update("insert into financial.processed_event(event_id,processor,processor_version,event_type,processed_at,created_at) values (?,'DELIVERY_IMPORT','1',?,?,?) on conflict do nothing",event.eventId(),event.eventType(),time(clock.instant()),time(clock.instant()));
    }
    private boolean processed(EventEnvelope event) {
        return repository.find("select event_id from financial.processed_event where event_id=? and processor='DELIVERY_IMPORT' and processor_version='1'",event.eventId()).isPresent();
    }
}
