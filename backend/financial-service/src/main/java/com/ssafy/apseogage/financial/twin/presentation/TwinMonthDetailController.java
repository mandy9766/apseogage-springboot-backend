package com.ssafy.apseogage.financial.twin.presentation;

import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.twin.application.TwinMonthDetailService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/twin-views/versions/{version}/months")
public class TwinMonthDetailController {
    private final TwinMonthDetailService details;
    public TwinMonthDetailController(TwinMonthDetailService details){this.details=details;}
    @GetMapping("/{month}")
    public TwinMonthDetailService.Detail detail(@PathVariable String version,@PathVariable String month,
        @RequestParam(defaultValue="ALL") String direction,@RequestParam(defaultValue="1") String page,
        @RequestParam(defaultValue="20") String size,InternalContext context) {
        return details.detail(context,positive(version),month,direction,positiveInt(page),positiveInt(size));
    }
    private static long positive(String value) {
        if(value==null || !value.matches("[1-9][0-9]*"))throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        try{return Long.parseLong(value);}catch(NumberFormatException bad){throw new BusinessException(ErrorCode.VALIDATION_ERROR);}
    }
    private static int positiveInt(String value) {
        long parsed=positive(value);
        if(parsed>Integer.MAX_VALUE)throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        return (int)parsed;
    }
}
