package com.ssafy.apseogage.financial.importfile.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.OffsetDateTime;
import java.time.LocalDate;
import java.util.List;

public final class ImportViews {
    private ImportViews() {}
    public record RowError(int rowNumber, String column, String reason) {}
    public record ColumnCheck(List<String> missingColumns, List<String> unknownColumns) {}
    public record DuplicateCheck(int duplicatedRows, boolean crossFileIdentityVerified) {}
    public record Validation(String validationId, String importType, String fileName, int totalRows, int validRows,
        int errorRows, ColumnCheck columnCheck, List<RowError> errors, DuplicateCheck duplicateCheck, OffsetDateTime expiresAt, ImportProvenance provenance) {
        public Validation(String validationId,String importType,String fileName,int totalRows,int validRows,int errorRows,ColumnCheck columnCheck,List<RowError> errors,DuplicateCheck duplicateCheck,OffsetDateTime expiresAt) {
            this(validationId,importType,fileName,totalRows,validRows,errorRows,columnCheck,errors,duplicateCheck,expiresAt,ImportProvenance.unknown());
        }
        public Validation { provenance=provenance==null?ImportProvenance.unknown():provenance; }
    }
    public record Acceptance(String jobId, String type, String status, @JsonIgnore boolean replay) {}
    public record RetryAcceptance(String jobId, String retriedFromJobId, String type, String status, @JsonIgnore boolean replay) {}
    public record PrivateJob<T>(long storeId, T job) {}
    /** 시연 가게 여부. 라우팅이 없으면 {@code enabled=false, seedVersion=null} 을 그대로 내린다. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record DemoSeedStatus(boolean enabled, String seedVersion) {}
    public record Warning(String code, String message) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Result(String importId, String importType, String status, int appliedRows, int skippedRows,
        int duplicatedRows, int createdEvents, String cashFlowStatus, LocalDate periodFrom, LocalDate periodTo,
        String fileName, OffsetDateTime processedAt, List<Warning> warnings, ImportProvenance provenance) {
        public Result(String importId,String importType,String status,int appliedRows,int skippedRows,int duplicatedRows,int createdEvents,String cashFlowStatus,LocalDate periodFrom,LocalDate periodTo,String fileName,OffsetDateTime processedAt,List<Warning> warnings) {
            this(importId,importType,status,appliedRows,skippedRows,duplicatedRows,createdEvents,cashFlowStatus,periodFrom,periodTo,fileName,processedAt,warnings,ImportProvenance.unknown());
        }
        public Result { provenance=provenance==null?ImportProvenance.unknown():provenance; }
    }
    public record ResultRef(String type, String id) {}
    public record JobError(String code, String message) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Job(String jobId, String requestId, String type, String status, int progress, String phase,
        String unit, long processedCount, long totalCount, OffsetDateTime updatedAt, boolean retryable,
        JobError error, ResultRef resultRef, OffsetDateTime startedAt, OffsetDateTime finishedAt, boolean staleTwin) {}
    public static List<Warning> warnings() {
        return List.of(new Warning("CASH_FLOW_NOT_APPLIED", "파일은 저장했어요. 현금흐름에는 아직 반영하지 않았어요."),
            new Warning("SALES_PERIOD_UNKNOWN", "파일에서 매출 기간을 확인하지 못했어요."),
            new Warning("CROSS_FILE_IDENTITY_UNVERIFIED", "다른 파일과 같은 거래인지 아직 확인되지 않았어요."));
    }
}
