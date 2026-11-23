package com.ssafy.apseogage.financial.importfile.application;

import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.api.PublicId.Prefix;
import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.common.event.Topics;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.importfile.domain.*;
import com.ssafy.apseogage.financial.importfile.domain.ImportViews.*;
import com.ssafy.apseogage.financial.importfile.infrastructure.DeliveryImportRepository;
import com.ssafy.apseogage.financial.importfile.infrastructure.DeliveryImportRepository.Row;
import com.ssafy.apseogage.financial.integration.infrastructure.settlementfile.CoupangEatsStatementParser;
import com.ssafy.apseogage.financial.outbox.application.OutboxAppender;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;
import static com.ssafy.apseogage.financial.importfile.infrastructure.DeliveryImportRepository.time;

@Service
public class DeliveryImportService {
    private final DeliveryImportRepository repository;
    private final ImportObjectStorage storage;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final OutboxAppender outbox;
    private final PosFileImportSupport pos;
    private final DocumentedSettlementImportSupport documented;
    private final CoupangEatsStatementParser parser = new CoupangEatsStatementParser();
    public DeliveryImportService(DeliveryImportRepository repository, ImportObjectStorage storage,
            ObjectMapper mapper, Clock clock, OutboxAppender outbox, PosFileImportSupport pos, DocumentedSettlementImportSupport documented) {
        this.repository=repository; this.storage=storage; this.mapper=mapper; this.clock=clock; this.outbox=outbox; this.pos=pos;this.documented=documented;
    }

    public Validation validate(InternalContext context, String fileName, byte[] content, String type, String platform) {
        return validate(context,fileName,content,type,platform,null);
    }

    public Validation validate(InternalContext context, String fileName, byte[] content, String type, String platform, String provenanceJson) {
        requireStore(context);
        ImportProvenance provenance;
        try {
            provenance=provenanceJson==null?ImportProvenance.userFile():mapper.readValue(provenanceJson,ImportProvenance.class);
            provenance.requireUploadKind();
        } catch(RuntimeException invalid) { throw error(ErrorCode.VALIDATION_ERROR); }
        boolean isPos="POS_STANDARD".equals(type) && "POS_STANDARD".equals(platform);
        boolean isDelivery="DELIVERY_SETTLEMENT".equals(type) && "COUPANG_EATS".equals(platform);
        boolean isDocumented="DELIVERY_SETTLEMENT".equals(type) && DocumentedSettlementImportSupport.FORMAT.equals(platform);
        if ((!isPos && !isDelivery && !isDocumented) || fileName==null || !fileName.toLowerCase(Locale.ROOT).endsWith(isDocumented?".json":isPos?".csv":".xlsx")) throw error(ErrorCode.UNSUPPORTED_FILE_TYPE);
        if (content==null || content.length==0) throw error(ErrorCode.UNSUPPORTED_FILE_TYPE);
        if (content.length > ImportObjectStorage.MAX_BYTES) throw error(ErrorCode.FILE_TOO_LARGE);
        // Clone once at the boundary: caller mutation must not change stored bytes after validation.
        byte[] original=content.clone();
        var documentedRows=isDocumented?documented.parse(context.businessId(),context.storeId(),original,provenance):null;
        var parsed=isDocumented?new Prepared(documentedRows.fileHash(),documentedRows.digest(),DocumentedSettlementImportSupport.FORMAT,documentedRows.rows().size(),List.of(),null):prepare(context.businessId(),original,isPos);
        String safeName = safeName(fileName);
        Validation reusable=repository.transaction(() -> {
            repository.lock(context.businessId());
            if(parsed.pos()!=null)pos.requireCompatibleOrigins(context.businessId(),context.storeId(),parsed.pos(),provenance);
            var existing=repository.find("select * from financial.import_file where business_id=? and file_hash=?",context.businessId(),parsed.fileHash());
            if(existing.isEmpty()) return null;
            Row row=existing.get(); ensureScope(context,row); requireProvenance(row,provenance);
            requireReusableValidation(row);
            return row.instant("validation_expires_at").isAfter(clock.instant())?validation(row):null;
        });
        if(reusable!=null) return reusable;
        // I/O ends before the metadata transaction. An unreferenced object after DB failure is cleanup eligible.
        String location = storage.put(original, parsed.fileHash());
        return repository.transaction(() -> {
            repository.lock(context.businessId());
            if(parsed.pos()!=null)pos.requireCompatibleOrigins(context.businessId(),context.storeId(),parsed.pos(),provenance);
            var existing=repository.find("select * from financial.import_file where business_id=? and file_hash=? for update", context.businessId(),parsed.fileHash());
            Instant now=clock.instant();
            String validationId=PublicId.generate(Prefix.IMPORT_VALIDATION).value();
            var metadata=metadata(context,parsed);
            int errorRows=(int)metadata.errors().stream().map(RowError::rowNumber).distinct().count();
            int validRows=parsed.total()-errorRows;
            if(existing.isPresent()) {
                Row row=existing.get(); ensureScope(context,row); requireProvenance(row,provenance);
                requireReusableValidation(row);
                if(row.instant("validation_expires_at").isAfter(now)) return validation(row);
                repository.update("update financial.import_file set validation_public_id=?,validation_expires_at=?,validation_result_hash=?,format_version=?,validation_errors=?::jsonb,total_row_count=?,valid_row_count=?,invalid_row_count=?,storage_location=?,updated_at=? where import_file_id=?",
                    validationId,time(now.plusSeconds(3600)),parsed.digest(),parsed.format(),mapper.writeValueAsString(metadata),parsed.total(),validRows,errorRows,location,time(now),row.number("import_file_id"));
                return validation(file(row.number("import_file_id")));
            }
            String provider=isPos?"POS_STANDARD_FILE":"DELIVERY_SETTLEMENT_FILE";
            long source=isDocumented?documented.source(context.businessId(),context.storeId(),provenance,now):repository.find("select * from financial.data_source where business_id=? and store_id=? and provider=?", context.businessId(),context.storeId(),provider).map(r -> r.number("data_source_id")).orElseGet(() ->
                repository.insert("insert into financial.data_source(business_id,store_id,source_type,connection_status,provider,is_mock,public_id,provides_item_level_sales,created_at,updated_at) values (?,?,?,'DISCONNECTED',?,false,?,false,?,?) returning data_source_id",
                    context.businessId(),context.storeId(),isPos?"POS":"DELIVERY_SETTLEMENT",provider,PublicId.generate(Prefix.DATA_SOURCE).value(),time(now),time(now)));
            long id=repository.insert("insert into financial.import_file(file_type,original_file_name,storage_location,file_hash,total_row_count,valid_row_count,invalid_row_count,validation_errors,status,uploaded_at,created_at,updated_at,business_id,data_source_id,uploaded_by_user_id,store_id,public_id,validation_public_id,validation_expires_at,format_version,validation_result_hash) values (?,?,?,?,?,?,?,?::jsonb,'VALIDATED',?,?,?,?,?,?,?,?,?,?,?,?) returning import_file_id",
                isPos?"POS_SALES":"DELIVERY_SETTLEMENT",safeName,location,parsed.fileHash(),parsed.total(),validRows,errorRows,mapper.writeValueAsString(metadata),time(now),time(now),time(now),context.businessId(),source,context.userId(),context.storeId(),PublicId.generate(Prefix.IMPORT).value(),validationId,time(now.plusSeconds(3600)),parsed.format(),parsed.digest());
            repository.update("update financial.import_file set provenance_kind=?,dataset_version=?,manifest_hash=? where import_file_id=?",
                provenance.kind(),provenance.datasetVersion(),provenance.manifestHash(),id);
            return validation(file(id));
        });
    }

    private record Prepared(String fileHash,String digest,String format,int total,List<RowError> errors,PosFileImportSupport.Parsed pos) {}
    public record ValidationMetadata(int version,List<RowError> errors,ColumnCheck columnCheck,int duplicatedRows,List<Integer> excludedRows) {}
    private Prepared prepare(long business,byte[] content,boolean isPos) {
        if(isPos) {
            var parsed=pos.parse(business,content);
            return new Prepared(parsed.fileHash(),parsed.digest(),PosFileImportSupport.FORMAT,parsed.rows().totalRowCount(),List.of(),parsed);
        }
        var parsed=parser.parse(content);
        var fileErrors=parsed.errors().stream().filter(e -> e.rowNumber()==0).toList();
        if(!fileErrors.isEmpty()) {
            String code=fileErrors.getFirst().code();
            ErrorCode error=code.equals("LIMIT_EXCEEDED")?ErrorCode.FILE_TOO_LARGE:code.equals("UNSUPPORTED_FILE")?ErrorCode.UNSUPPORTED_FILE_TYPE:code.equals("EMPTY_DATA")?ErrorCode.IMPORT_NO_VALID_ROWS:ErrorCode.FILE_COLUMN_MISSING;
            throw new BusinessException(error,fileErrors.stream().map(e -> ErrorResponse.FieldError.of(e.column().isBlank()?"file":e.column(),e.message())).toList());
        }
        // Sheet name is part of row identity; equal row numbers in two sheets are two rows.
        int invalid=(int)parsed.errors().stream().map(e -> e.sheetName()+":"+e.rowNumber()).distinct().count();
        return new Prepared(parsed.fileSha256(),ImportDigest.result(parsed),parsed.formatVersion(),parsed.rows().size()+invalid,
            parsed.errors().stream().map(e -> new RowError(e.rowNumber(),e.column(),e.message())).toList(),null);
    }
    private ValidationMetadata metadata(InternalContext context,Prepared parsed) {
        if(parsed.pos()==null) return new ValidationMetadata(1,parsed.errors(),new ColumnCheck(List.of(),List.of()),0,List.of());
        var evaluated=pos.evaluate(context.businessId(),context.storeId(),parsed.pos(),Set.of());
        return new ValidationMetadata(1,evaluated.errors(),parsed.pos().columns(),evaluated.duplicates(),evaluated.excludedRows());
    }

    public Acceptance accept(InternalContext context, String validationId, String policy, String key, String requestId) {
        requireStore(context); uuid(key);
        if(!Set.of("ABORT_ALL","SKIP_ERROR_ROWS").contains(policy==null ? "" : policy)) throw error(ErrorCode.VALIDATION_ERROR);
        String hash=ImportDigest.framed(validationId,policy);
        return repository.transaction(() -> {
            repository.lock(context.businessId());
            String scope="IMPORT:"+context.storeId();
            var replay=repository.find("select * from financial.sync_job where business_id=? and operation_scope=? and idempotency_key=?",context.businessId(),scope,key);
            if(replay.isPresent()) {
                if(!hash.equals(replay.get().text("request_hash"))) throw error(ErrorCode.IDEMPOTENCY_KEY_REUSED);
                return acceptance(replay.get(),true);
            }
            Row file=repository.find("select * from financial.import_file where business_id=? and store_id=? and validation_public_id=? for update",context.businessId(),context.storeId(),validationId).orElseThrow(() -> error(ErrorCode.VALIDATION_NOT_FOUND));
            if(!file.empty("sync_job_id")) throw error(ErrorCode.DUPLICATE_IMPORT);
            if(!file.instant("validation_expires_at").isAfter(clock.instant())) throw error(ErrorCode.VALIDATION_NOT_FOUND);
            if(file.count("valid_row_count")==0) throw error(ErrorCode.IMPORT_NO_VALID_ROWS);
            if(policy.equals("ABORT_ALL") && file.count("invalid_row_count")>0) throw error(ErrorCode.IMPORT_HAS_ERROR_ROWS);
            repository.update("update financial.import_file set error_row_policy=? where import_file_id=?",policy,file.number("import_file_id"));
            Row job=createJob(file,scope,key,hash,requestId,null,0);
            return acceptance(job,false);
        });
    }

    private Row createJob(Row file, String scope, String key, String hash, String requestId, Long parent, int retries) {
        Instant now=clock.instant(); String publicId=PublicId.generate(Prefix.JOB).value();
        long job=repository.insert("insert into financial.sync_job(business_id,data_source_id,job_type,trigger_type,status,progress_percent,processed_count,created_count,duplicate_count,failed_count,request_id,idempotency_key,retry_count,max_retries,requested_at,created_at,updated_at,store_id,public_id,operation_scope,request_hash,import_file_id,retried_from_job_id) values (?,?,'IMPORT','MANUAL','QUEUED',0,0,0,0,0,?,?,?,3,?,?,?,?,?,?,?,?,?) returning sync_job_id",
            file.number("business_id"),file.number("data_source_id"),requestId,key,retries,time(now),time(now),time(now),file.number("store_id"),publicId,scope,hash,file.number("import_file_id"),parent);
        repository.update("update financial.import_file set status='IMPORTING',sync_job_id=?,completed_at=null,result_summary=null,updated_at=? where import_file_id=?",job,time(now),file.number("import_file_id"));
        UUID eventId=outbox.append("IMPORT",file.text("public_id"),Topics.FINANCIAL_SYNC_REQUESTED,file.number("business_id"),
            Map.of("jobId",publicId,"jobType","IMPORT","importId",file.text("public_id"),"storeId",file.number("store_id")),now);
        repository.update("update financial.sync_job set import_event_id=? where sync_job_id=?",eventId,job);
        return repository.find("select * from financial.sync_job where sync_job_id=?",job).orElseThrow();
    }

    public Result result(InternalContext context, String importId) {
        requireStore(context);
        // One SQL snapshot prevents a concurrent completion from mixing an old file summary with a new Job status.
        Row file=repository.find("select f.*,j.status as active_job_status from financial.import_file f left join financial.sync_job j on j.sync_job_id=f.sync_job_id where f.public_id=? and f.business_id=? and f.store_id=?",importId,context.businessId(),context.storeId()).orElseThrow(BusinessException::notFound);
        boolean success="SUCCEEDED".equals(file.text("status"));
        String status=file.text("status");
        if("IMPORTING".equals(status)) status=file.text("active_job_status");
        var summary=success?mapper.readTree(file.json("result_summary")):null;
        return new Result(file.text("public_id"),importType(file),status,success?summary.path("appliedRows").asInt():0,
            success?summary.path("skippedRows").asInt():0,success?summary.path("duplicatedRows").asInt():0,
            success?summary.path("createdEvents").asInt():0,success?summary.path("cashFlowStatus").asText("NOT_APPLIED"):"NOT_APPLIED",success?date(summary.path("periodFrom").asText(null)):null,success?date(summary.path("periodTo").asText(null)):null,file.text("original_file_name"),file.dateTime("completed_at"),
            success?Arrays.asList(mapper.treeToValue(summary.path("warnings"),Warning[].class)):List.of(),file.provenance());
    }
    public PrivateJob<Job> job(InternalContext context, String jobId) {
        Row job=scopedJob(context,jobId);
        Row file=file(job.number("import_file_id"));
        String status=job.text("status");
        return new PrivateJob<>(job.number("store_id"),new Job(jobId,job.text("request_id"),"IMPORT",status,job.count("progress_percent"),job.text("current_stage"),"ROW",
            job.number("processed_count"),file.number("total_row_count"),job.dateTime("updated_at"),retryable(job) && file.number("sync_job_id")==job.number("sync_job_id"),
            status.equals("FAILED")?new JobError(job.text("error_code"),job.text("error_message")):null,
            status.equals("SUCCEEDED")?new ResultRef("IMPORT",file.text("public_id")):null,job.dateTime("started_at"),job.dateTime("completed_at"),false));
    }
    public PrivateJob<RetryAcceptance> retry(InternalContext context, String jobId, String key, String requestId) {
        requireStore(context); uuid(key);
        return repository.transaction(() -> {
            repository.lock(context.businessId());
            Row parent=scopedJob(context,jobId);
            String scope="IMPORT_RETRY:"+parent.number("store_id"), hash=ImportDigest.framed(jobId);
            var replay=repository.find("select * from financial.sync_job where business_id=? and operation_scope=? and idempotency_key=?",context.businessId(),scope,key);
            if(replay.isPresent()) {
                if(!hash.equals(replay.get().text("request_hash"))) throw error(ErrorCode.IDEMPOTENCY_KEY_REUSED);
                Row job=replay.get(); return new PrivateJob<>(job.number("store_id"),new RetryAcceptance(job.text("public_id"),jobId,"IMPORT",job.text("status"),true));
            }
            Row file=file(parent.number("import_file_id"));
            if(!retryable(parent) || file.number("sync_job_id")!=parent.number("sync_job_id")) throw error(ErrorCode.JOB_NOT_RETRYABLE);
            Row job=createJob(file,scope,key,hash,requestId,parent.number("sync_job_id"),parent.count("retry_count")+1);
            return new PrivateJob<>(job.number("store_id"),new RetryAcceptance(job.text("public_id"),jobId,"IMPORT",job.text("status"),false));
        });
    }
    private Row scopedJob(InternalContext context,String id) {
        requireContext(context);
        Row job=repository.find("select * from financial.sync_job where public_id=? and business_id=? and job_type='IMPORT'",id,context.businessId()).orElseThrow(() -> error(ErrorCode.JOB_NOT_FOUND));
        if(context.hasStore() && !context.matchesStore(job.number("store_id"))) throw error(ErrorCode.JOB_NOT_FOUND);
        return job;
    }
    private static boolean retryable(Row job) { return "FAILED".equals(job.text("status")) && job.count("retry_count")<job.count("max_retries") && "SERVICE_UNAVAILABLE".equals(job.text("error_code")); }
    private Validation validation(Row row) {
        var metadata=readMetadata(mapper,row);
        return new Validation(row.text("validation_public_id"),importType(row),row.text("original_file_name"),row.count("total_row_count"),row.count("valid_row_count"),row.count("invalid_row_count"),metadata.columnCheck(),metadata.errors(),new DuplicateCheck(metadata.duplicatedRows(),false),row.dateTime("validation_expires_at"),row.provenance());
    }
    public static ValidationMetadata readMetadata(ObjectMapper mapper,Row row) {
        var node=mapper.readTree(row.json("validation_errors"));
        if(node.isArray()) return new ValidationMetadata(0,Arrays.asList(mapper.treeToValue(node,RowError[].class)),new ColumnCheck(List.of(),List.of()),0,List.of());
        return mapper.treeToValue(node,ValidationMetadata.class);
    }
    private static String importType(Row row) { return "POS_SALES".equals(row.text("file_type"))?"POS_STANDARD":"DELIVERY_SETTLEMENT"; }
    private static LocalDate date(String value) { return value==null?null:LocalDate.parse(value); }
    private Row file(long id) { return repository.find("select * from financial.import_file where import_file_id=?",id).orElseThrow(BusinessException::notFound); }
    private static Acceptance acceptance(Row row, boolean replay) { return new Acceptance(row.text("public_id"),"IMPORT",row.text("status"),replay); }
    private static void ensureScope(InternalContext context,Row row) { if(!context.matchesStore(row.number("store_id"))) throw BusinessException.notFound(); }
    private static void requireProvenance(Row row,ImportProvenance provenance) {
        try { row.provenance().requireSame(provenance); }
        catch(IllegalArgumentException mismatch) { throw error(ErrorCode.DUPLICATE_IMPORT); }
    }
    private static void requireReusableValidation(Row row) {
        // Pre-BE010 files have no public validation snapshot. Preserve their original lineage.
        if(!row.empty("sync_job_id") || row.empty("validation_public_id") || row.empty("validation_expires_at")
                || row.empty("validation_result_hash") || row.empty("format_version")) throw error(ErrorCode.DUPLICATE_IMPORT);
    }
    public static void requireContext(InternalContext context) { if(context==null || context.userId()<=0 || context.businessId()<=0 || context.caller()==null || context.caller().isBlank()) throw error(ErrorCode.UNAUTHORIZED); }
    public static void requireStore(InternalContext context) { requireContext(context); if(!context.hasStore() || context.storeId()<=0) throw error(ErrorCode.UNAUTHORIZED); }
    private static void uuid(String value) { try { if(!UUID.fromString(value).toString().equalsIgnoreCase(value)) throw new IllegalArgumentException(); } catch(Exception e) { throw error(ErrorCode.VALIDATION_ERROR); } }
    private static String safeName(String value) { String name=value.replace('\\','/'); name=name.substring(name.lastIndexOf('/')+1).replaceAll("[\\p{Cntrl}]", ""); return name.substring(0,Math.min(name.length(),255)); }
    private static BusinessException error(ErrorCode code) { return new BusinessException(code); }
}
