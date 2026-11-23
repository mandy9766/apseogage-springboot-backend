package com.ssafy.apseogage.financial.twin.presentation;

import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.twin.application.TwinViewService;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/twin-views")
public class TwinViewController {
    private final TwinViewService service;
    public TwinViewController(TwinViewService service){this.service=service;}
    @GetMapping("/current")
    public ResponseEntity<?> current(InternalContext context){return response(service.twin(context,null));}
    @GetMapping("/versions/{version}")
    public ResponseEntity<?> version(@PathVariable long version,InternalContext context){return response(service.twin(context,version));}
    @GetMapping("/baseline")
    public ResponseEntity<?> baseline(@RequestParam(required=false) String twinVersion,@RequestParam(required=false) String include,InternalContext context) {
        Long version=null;
        if(twinVersion!=null) {
            if(!twinVersion.matches("[1-9][0-9]*"))throw new BusinessException(ErrorCode.VALIDATION_ERROR);
            try {version=Long.parseLong(twinVersion);} catch(NumberFormatException invalid){throw new BusinessException(ErrorCode.VALIDATION_ERROR);}
        }
        var parts=(include==null?"daily,monthly":include).split(",",-1);var selected=new LinkedHashSet<String>();
        for(String part:parts)if(!Set.of("daily","monthly").contains(part) || !selected.add(part))throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        return response(service.baseline(context,version,selected));
    }
    private static ResponseEntity<?> response(Map<String,Object> body){return ResponseEntity.ok().eTag("\""+body.get("twinVersion")+"\"").body(body);}
}
