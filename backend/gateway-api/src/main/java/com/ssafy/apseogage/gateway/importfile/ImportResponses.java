package com.ssafy.apseogage.gateway.importfile;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/** Public allowlist. Private Financial wrappers and future storage fields never leave this boundary. */
public final class ImportResponses {
    private ImportResponses() {}
    public enum ImportType { DELIVERY_SETTLEMENT, POS_STANDARD }
    public enum Status { QUEUED, RUNNING, SUCCEEDED, FAILED, CANCELLED }
    public enum JobType { IMPORT }
    public enum ErrorRowPolicy { ABORT_ALL, SKIP_ERROR_ROWS }
    public enum CashFlowStatus { NOT_APPLIED, PARTIALLY_APPLIED, APPLIED }
    public enum ProvenanceKind { USER_FILE, TEST_FIXTURE, UNKNOWN }
    @JsonIgnoreProperties(ignoreUnknown=true)
    public record Provenance(ProvenanceKind kind,String datasetVersion,String manifestHash) {
        public static Provenance unknown(){return new Provenance(ProvenanceKind.UNKNOWN,null,null);}
    }
    @Schema(types={"null"},name="ImportNull")
    public static final class NullValue { private NullValue() {} }
    @Schema(name="ImportValidationRequest",requiredProperties={"file","importType","platform"})
    public record Upload(@Schema(type="string",format="binary") String file,
        @Schema(allowableValues={"DELIVERY_SETTLEMENT","POS_STANDARD"}) String importType,
        @Schema(allowableValues={"COUPANG_EATS","POS_STANDARD","SEED_DOCUMENTED_V1"}) String platform,
        @Schema(description="Optional JSON string: kind USER_FILE or TEST_FIXTURE, datasetVersion and manifestHash for fixtures") String provenance) {
        public Upload(String file,String importType,String platform){this(file,importType,platform,null);}
    }
    @Schema(name="ImportIntakeRequest",requiredProperties={"validationId","errorRowPolicy"})
    public record Intake(String validationId, ErrorRowPolicy errorRowPolicy) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @Schema(requiredProperties={"rowNumber","column","reason"})
    public record RowError(int rowNumber, String column, String reason) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @Schema(requiredProperties={"missingColumns","unknownColumns"})
    public record ColumnCheck(List<String> missingColumns, List<String> unknownColumns) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @Schema(requiredProperties={"duplicatedRows","crossFileIdentityVerified"})
    public record DuplicateCheck(int duplicatedRows, boolean crossFileIdentityVerified) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @Schema(name="ImportValidationResponse",requiredProperties={"validationId","importType","fileName","totalRows","validRows","errorRows","columnCheck","errors","duplicateCheck","expiresAt"})
    public record Validation(String validationId, ImportType importType, String fileName, int totalRows,
        int validRows, int errorRows, ColumnCheck columnCheck, List<RowError> errors,
        DuplicateCheck duplicateCheck, OffsetDateTime expiresAt,Provenance provenance) {
        public Validation(String validationId,ImportType importType,String fileName,int totalRows,int validRows,int errorRows,ColumnCheck columnCheck,List<RowError> errors,DuplicateCheck duplicateCheck,OffsetDateTime expiresAt) {
            this(validationId,importType,fileName,totalRows,validRows,errorRows,columnCheck,errors,duplicateCheck,expiresAt,Provenance.unknown());
        }
        public Validation { provenance=provenance==null?Provenance.unknown():provenance; }
    }
    @JsonIgnoreProperties(ignoreUnknown=true)
    @Schema(name="ImportAcceptanceResponse",requiredProperties={"jobId","type","status"})
    public record Acceptance(String jobId, JobType type, Status status) {}
    /** 시연 가게 여부. 라우팅이 없으면 {@code enabled=false, seedVersion=null}. */
    @JsonIgnoreProperties(ignoreUnknown=true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="DemoSeedStatusResponse",requiredProperties={"enabled","seedVersion"})
    public record DemoSeedStatus(boolean enabled, @Schema(nullable=true,types={"string","null"}) String seedVersion) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @Schema(name="ImportRetryResponse",requiredProperties={"jobId","retriedFromJobId","type","status"})
    public record RetryAcceptance(String jobId, String retriedFromJobId, JobType type, Status status) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @Schema(requiredProperties={"code","message"})
    public record Warning(String code, String message) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="ImportResultResponse",requiredProperties={"importId","importType","status","appliedRows","skippedRows","duplicatedRows","createdEvents","cashFlowStatus","periodFrom","periodTo","fileName","processedAt","warnings"})
    public record Result(String importId, ImportType importType, Status status, int appliedRows, int skippedRows,
        int duplicatedRows, int createdEvents, CashFlowStatus cashFlowStatus,
        @Schema(nullable=true,types={"string","null"},format="date") LocalDate periodFrom,
        @Schema(nullable=true,types={"string","null"},format="date") LocalDate periodTo,
        String fileName, @Schema(nullable=true,types={"string","null"},format="date-time") OffsetDateTime processedAt,
        List<Warning> warnings,Provenance provenance) {
        public Result(String importId,ImportType importType,Status status,int appliedRows,int skippedRows,int duplicatedRows,int createdEvents,CashFlowStatus cashFlowStatus,LocalDate periodFrom,LocalDate periodTo,String fileName,OffsetDateTime processedAt,List<Warning> warnings) {
            this(importId,importType,status,appliedRows,skippedRows,duplicatedRows,createdEvents,cashFlowStatus,periodFrom,periodTo,fileName,processedAt,warnings,Provenance.unknown());
        }
        public Result { provenance=provenance==null?Provenance.unknown():provenance; }
    }
    @JsonIgnoreProperties(ignoreUnknown=true)
    @Schema(requiredProperties={"type","id"})
    public record ResultRef(JobType type, String id) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @Schema(requiredProperties={"code","message"})
    public record JobError(String code, String message) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="ImportJobResponse", description="Financial IMPORT Job only. Other Job owners are not routed by this implementation.",
        requiredProperties={"jobId","requestId","type","status","progress","phase","unit","processedCount","totalCount","updatedAt","retryable","error","resultRef","startedAt","finishedAt","staleTwin"})
    public record Job(String jobId, String requestId, JobType type, Status status,
        @Schema(nullable=true,types={"integer","null"}) Integer progress,
        @Schema(nullable=true,types={"string","null"}) String phase,
        @Schema(nullable=true,types={"string","null"}) String unit,
        @Schema(nullable=true,types={"integer","null"}) Long processedCount,
        @Schema(nullable=true,types={"integer","null"}) Long totalCount,
        @Schema(nullable=true,types={"string","null"},format="date-time") OffsetDateTime updatedAt,
        boolean retryable, @Schema(implementation=Object.class,anyOf={JobError.class,NullValue.class}) JobError error,
        @Schema(implementation=Object.class,anyOf={ResultRef.class,NullValue.class}) ResultRef resultRef,
        @Schema(nullable=true,types={"string","null"},format="date-time") OffsetDateTime startedAt,
        @Schema(nullable=true,types={"string","null"},format="date-time") OffsetDateTime finishedAt, boolean staleTwin) {}
}
