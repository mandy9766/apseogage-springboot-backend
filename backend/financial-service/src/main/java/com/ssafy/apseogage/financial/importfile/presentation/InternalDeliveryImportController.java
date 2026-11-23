package com.ssafy.apseogage.financial.importfile.presentation;

import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.common.web.RequestIdFilter;
import com.ssafy.apseogage.financial.importfile.application.DeliveryImportService;
import com.ssafy.apseogage.financial.importfile.domain.ImportObjectStorage;
import com.ssafy.apseogage.financial.importfile.domain.ImportViews.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.io.IOException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/internal")
public class InternalDeliveryImportController {
    private final DeliveryImportService service;
    public InternalDeliveryImportController(DeliveryImportService service) { this.service=service; }
    @PostMapping(value="/imports/validate",consumes="multipart/form-data")
    public Validation validate(InternalContext context,@RequestParam MultipartFile file,@RequestParam String importType,@RequestParam String platform,
            @RequestParam(required=false) String provenance) {
        DeliveryImportService.requireStore(context);
        if(file.getSize()>ImportObjectStorage.MAX_BYTES) throw new BusinessException(ErrorCode.FILE_TOO_LARGE);
        try(var input=file.getInputStream()) {
            byte[] bytes=input.readNBytes(ImportObjectStorage.MAX_BYTES+1);
            return service.validate(context,file.getOriginalFilename(),bytes,importType,platform,provenance);
        } catch(IOException e) { throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE); }
    }
    public record Intake(@NotBlank String validationId,@NotBlank String errorRowPolicy) {}
    @PostMapping("/imports")
    public ResponseEntity<Acceptance> accept(InternalContext context,@Valid @RequestBody Intake body,
            @RequestHeader("Idempotency-Key") String key,@RequestAttribute(RequestIdFilter.ATTRIBUTE) String requestId) {
        var result=service.accept(context,body.validationId(),body.errorRowPolicy(),key,requestId);
        return ResponseEntity.status(result.replay()?200:202).body(result);
    }
    @GetMapping("/imports/{importId}") public Result result(InternalContext context,@PathVariable String importId) { return service.result(context,importId); }
    @GetMapping("/import-jobs/{jobId}") public PrivateJob<Job> job(InternalContext context,@PathVariable String jobId) { return service.job(context,jobId); }
    @PostMapping("/import-jobs/{jobId}/retry")
    public ResponseEntity<PrivateJob<RetryAcceptance>> retry(InternalContext context,@PathVariable String jobId,
            @RequestHeader("Idempotency-Key") String key,@RequestAttribute(RequestIdFilter.ATTRIBUTE) String requestId) {
        DeliveryImportService.requireStore(context);
        var result=service.retry(context,jobId,key,requestId);
        return ResponseEntity.status(result.job().replay()?200:202).body(result);
    }
}
