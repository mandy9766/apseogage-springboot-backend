package com.ssafy.apseogage.financial.twin.presentation;

import com.ssafy.apseogage.financial.twin.infrastructure.TwinVersionReferenceReader;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.common.error.*;
import org.springframework.web.bind.annotation.*;

/** Private metadata only, not a public endpoint or a simulation-readiness assertion. */
@RestController
@RequestMapping("/internal/twin-version-references")
public class TwinVersionReferenceController {
    private final TwinVersionReferenceReader reader;
    public TwinVersionReferenceController(TwinVersionReferenceReader reader){this.reader=reader;}
    @GetMapping("/{versionId}")
    public TwinVersionReferenceReader.Reference reference(@PathVariable long versionId,InternalContext context){
        if(versionId<=0 || !context.hasStore())throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        return reader.find(context.businessId(),context.storeId(),versionId)
            .orElseThrow(()->new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
    }
}
