package com.ssafy.apseogage.financial.importfile.presentation;

import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.common.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.*;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

/** Multipart parsing can fail before Spring selects the Import controller. Never log its raw content. */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ImportMultipartExceptionHandler {
    private final Clock clock;
    public ImportMultipartExceptionHandler(Clock clock) { this.clock=clock; }
    @ExceptionHandler({MultipartException.class,MissingServletRequestPartException.class})
    public ResponseEntity<ErrorResponse> handle(Exception exception,HttpServletRequest request) {
        ErrorCode code=exception instanceof MaxUploadSizeExceededException?ErrorCode.FILE_TOO_LARGE:ErrorCode.VALIDATION_ERROR;
        return ResponseEntity.status(code.status()).body(ErrorResponse.of(code,String.valueOf(request.getAttribute(RequestIdFilter.ATTRIBUTE)),clock.instant()));
    }
}
