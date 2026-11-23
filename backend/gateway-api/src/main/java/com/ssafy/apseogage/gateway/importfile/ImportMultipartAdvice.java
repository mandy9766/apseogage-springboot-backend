package com.ssafy.apseogage.gateway.importfile;

import com.ssafy.apseogage.gateway.common.error.*;
import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

/** Multipart parsing may fail before controller selection, so this advice must run globally. */
@RestControllerAdvice
@Order(-10)
public class ImportMultipartAdvice {
    private final Clock clock;
    public ImportMultipartAdvice(Clock clock){this.clock=clock;}
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ErrorResponse> oversized(HttpServletRequest request){return error(ErrorCode.FILE_TOO_LARGE,request);}
    @ExceptionHandler({MultipartException.class,MissingServletRequestPartException.class})
    public ResponseEntity<ErrorResponse> malformed(HttpServletRequest request){return error(ErrorCode.VALIDATION_ERROR,request);}
    private ResponseEntity<ErrorResponse> error(ErrorCode code,HttpServletRequest request){
        return ResponseEntity.status(code.status()).body(ErrorResponse.of(code,GatewayUserContext.requestId(request),clock.instant()));
    }
}
