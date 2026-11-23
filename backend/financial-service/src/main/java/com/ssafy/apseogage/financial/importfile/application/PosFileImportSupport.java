package com.ssafy.apseogage.financial.importfile.application;

import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.importfile.domain.*;
import com.ssafy.apseogage.financial.importfile.domain.ImportViews.*;
import com.ssafy.apseogage.financial.importfile.infrastructure.DeliveryImportRepository.Row;
import com.ssafy.apseogage.financial.integration.infrastructure.posfile.StandardPosFileParser;
import com.ssafy.apseogage.financial.integration.infrastructure.posfile.StandardPosFileParser.ParsedRow;
import com.ssafy.apseogage.financial.settlement.infrastructure.JdbcPosImportRepository;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;

/** Public validated file scope is distinct from an external provider connection. */
@Service
public class PosFileImportSupport {
    public static final String FORMAT="POS_STANDARD_CSV_V1";
    private final StandardPosFileParser parser=new StandardPosFileParser();
    private final JdbcPosImportRepository repository;
    public PosFileImportSupport(JdbcPosImportRepository repository) { this.repository=repository; }
    public record Parsed(String fileHash,String digest,StandardPosFileParser.Result rows,ColumnCheck columns) {}
    public record Evaluation(List<ParsedRow> newRows,List<RowError> errors,List<Integer> excludedRows,int duplicates) {}
    public void requireCompatibleOrigins(long business,long store,Parsed parsed,ImportProvenance origin) {
        repository.requireCompatibleOrigins(business,store,parsed.rows().sourceRows(),origin);
    }

    public Parsed parse(long businessId,byte[] content) {
        String text;
        try { text=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString(); }
        catch(CharacterCodingException e) { throw new BusinessException(ErrorCode.UNSUPPORTED_FILE_TYPE,List.of(ErrorResponse.FieldError.of("file","UTF-8 CSV 파일이 필요합니다."))); }
        checkResourceLimits(text);
        var parsed=parser.parsePublicFile(businessId,new ByteArrayInputStream(content));
        var fileErrors=parsed.invalidRows().stream().filter(e -> e.rowNumber()==0).toList();
        if(!fileErrors.isEmpty()) throw new BusinessException(ErrorCode.FILE_COLUMN_MISSING,fileErrors.stream().map(e -> ErrorResponse.FieldError.of(e.column()==null?"file":e.column(),e.reason())).toList());
        if(parsed.totalRowCount()==0) throw new BusinessException(ErrorCode.IMPORT_NO_VALID_ROWS);
        var columns=parser.columns(text.lines().findFirst().orElse(""));
        List<Object> digest=new ArrayList<>();
        digest.add(FORMAT); digest.add(ImportDigest.bytes(content)); digest.add(parsed.totalRowCount());
        for(var row:parsed.sourceRows()) {
            digest.add(row.rowNumber()); digest.add(row.sourceLineNumber()); digest.add(row.rawLine());
            var value=row.value(); digest.add(value.salesDate()); digest.add(value.paymentMethod()); digest.add(value.grossSalesAmount());
            digest.add(value.cancelAmount()); digest.add(value.refundAmount()); digest.add(value.netSalesAmount()); digest.add(value.orderCount()); digest.add(value.businessDay());
        }
        for(var error:parsed.invalidRows()) { digest.add(error.rowNumber()); digest.add(error.column()); digest.add(error.reason()); }
        return new Parsed(ImportDigest.bytes(content),ImportDigest.framed(digest.toArray()),parsed,new ColumnCheck(columns.missing(),columns.unknown()));
    }

    /** Scan before CSV cell arrays or unknown-column/error lists can expand from hostile input. */
    private static void checkResourceLimits(String text) {
        var lines=text.lines().iterator();
        boolean header=true;
        int rows=0;
        while(lines.hasNext()) {
            String line=lines.next();
            if(header && line.length()>65536) throw resourceLimit();
            if(!header && !line.isBlank() && ++rows>10000) throw resourceLimit();
            header=false;
            int columns=1,characters=0;
            boolean quoted=false;
            for(int i=0;i<line.length();i++) {
                char c=line.charAt(i);
                if(c=='"') {
                    if(quoted && i+1<line.length() && line.charAt(i+1)=='"') { characters++; i++; }
                    else quoted=!quoted;
                } else if(c==',' && !quoted) {
                    if(++columns>128) throw resourceLimit();
                    characters=0;
                } else characters++;
                if(characters>16384) throw resourceLimit();
            }
        }
    }
    private static BusinessException resourceLimit() {
        return new BusinessException(ErrorCode.FILE_TOO_LARGE,List.of(ErrorResponse.FieldError.of("file","CSV는 10,000행·128열, 셀 16,384자·헤더 65,536자까지 지원합니다.")));
    }

    /** Caller holds the business lock. Parser failures and conflicts count as rows, not error messages. */
    public Evaluation evaluate(long business,long store,Parsed parsed,Set<Integer> alreadyExcluded) {
        var candidates=parsed.rows().sourceRows().stream().filter(r -> !alreadyExcluded.contains(r.rowNumber())).toList();
        var existing=repository.existing(business,store,candidates);
        List<ParsedRow> fresh=new ArrayList<>();
        List<RowError> errors=new ArrayList<>();
        List<Integer> excluded=new ArrayList<>();
        parsed.rows().invalidRows().forEach(e -> {errors.add(new RowError(e.rowNumber(),e.column(),e.reason())); excluded.add(e.rowNumber());});
        int duplicates=0;
        for(var source:candidates) {
            var row=source.value(); var key=JdbcPosImportRepository.key(row); var values=JdbcPosImportRepository.values(row);
            var previous=existing.get(key);
            if(previous!=null) {
                if(previous.size()==1 && previous.contains(values)) duplicates++;
                else { errors.add(new RowError(source.rowNumber(),"영업일자, 결제수단","같은 매장·일자·결제수단의 기존 매출과 값이 다릅니다. 원본을 확인해 주세요.")); excluded.add(source.rowNumber()); }
            } else { fresh.add(source); existing.put(key,Set.of(values)); }
        }
        return new Evaluation(List.copyOf(fresh),List.copyOf(errors),List.copyOf(excluded),duplicates);
    }

    /** All accepted decisions are fixed; new conflicts are a failed Job, never silent row exclusion. */
    public Map<String,Object> save(Row file,Parsed parsed,Set<Integer> excluded,Clock clock) {
        var scope=repository.lockFile(file.number("business_id"),file.number("store_id"),file.number("import_file_id"));
        if(!"POS_SALES".equals(scope.fileType()) || !"POS".equals(scope.sourceType()) || !"IMPORTING".equals(scope.status())) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        repository.requireCompatibleOrigins(file.number("business_id"),file.number("store_id"),
            parsed.rows().sourceRows().stream().filter(r->!excluded.contains(r.rowNumber())).toList(),file.provenance());
        var evaluated=evaluate(file.number("business_id"),file.number("store_id"),parsed,excluded);
        if(evaluated.errors().stream().anyMatch(e -> !excluded.contains(e.rowNumber()))) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        repository.insertRows(scope,file.number("business_id"),file.number("store_id"),file.number("import_file_id"),evaluated.newRows(),OffsetDateTime.now(clock));
        var accepted=parsed.rows().sourceRows().stream().filter(r -> !excluded.contains(r.rowNumber())).toList();
        LocalDate from=accepted.stream().map(r -> r.value().salesDate()).min(LocalDate::compareTo).orElse(null);
        LocalDate to=accepted.stream().map(r -> r.value().salesDate()).max(LocalDate::compareTo).orElse(null);
        Map<String,Object> summary=new LinkedHashMap<>();
        summary.put("version",1); summary.put("appliedRows",evaluated.newRows().size()); summary.put("skippedRows",excluded.size());
        summary.put("duplicatedRows",evaluated.duplicates()); summary.put("createdEvents",0); summary.put("cashFlowStatus","NOT_APPLIED");
        summary.put("periodFrom",from); summary.put("periodTo",to);
        summary.put("warnings",List.of(new Warning("CASH_FLOW_NOT_APPLIED","파일은 저장했어요. 현금흐름에는 아직 반영하지 않았어요.")));
        return summary;
    }
}
