package com.ssafy.apseogage.financial.heldcard.presentation;

import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.datasource.presentation.ProviderIdentityContext;
import com.ssafy.apseogage.financial.heldcard.application.*;
import com.ssafy.apseogage.financial.heldcard.presentation.HeldCardResponses.*;
import java.time.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal")
public class HeldCardController {
    private final HeldCardSelectionService selection;
    private final HeldCardConnectionService connection;
    private final HeldCardStoredQueryService stored;
    private final ProviderIdentityContext identity;
    public HeldCardController(HeldCardSelectionService selection,HeldCardConnectionService connection,HeldCardStoredQueryService stored,ProviderIdentityContext identity) {
        this.selection=selection;this.connection=connection;this.stored=stored;this.identity=identity;
    }
    @GetMapping("/held-cards") public Candidates list(InternalContext c,@RequestHeader(value="X-Business-Public-Id",required=false) String business) {
        if (selection.requiresProviderIdentity(c.businessId())) identity.bind(c,business,true);
        return selection.list(c);
    }
    @PostMapping("/held-card-connections") public Connection connect(InternalContext c,@RequestHeader("Idempotency-Key") String key,@RequestBody ConnectRequest body) {
        return connection.connect(c,body.selectionToken(),key,null);
    }
    @PostMapping("/data-sources/{sourceId}/held-card-reconnection") public Connection reconnect(InternalContext c,@PathVariable String sourceId,@RequestHeader("Idempotency-Key") String key,@RequestBody ConnectRequest body) {
        id(sourceId);return connection.connect(c,body.selectionToken(),key,sourceId);
    }
    @GetMapping("/data-sources/{sourceId}/held-card-transactions") public Page<Transaction> transactions(InternalContext c,@PathVariable String sourceId,
        @RequestParam(required=false) String from,@RequestParam(required=false) String to,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        id(sourceId);try { return stored.transactions(c,sourceId,from==null?null:LocalDate.parse(from),to==null?null:LocalDate.parse(to),page,size); }
        catch(java.time.format.DateTimeParseException e) { throw new BusinessException(ErrorCode.VALIDATION_ERROR); }
    }
    @GetMapping("/data-sources/{sourceId}/held-card-bills") public Page<Bill> bills(InternalContext c,@PathVariable String sourceId,
        @RequestParam(required=false) String from,@RequestParam(required=false) String to,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        id(sourceId);try { return stored.bills(c,sourceId,from==null?null:YearMonth.parse(from),to==null?null:YearMonth.parse(to),page,size); }
        catch(java.time.format.DateTimeParseException e) { throw new BusinessException(ErrorCode.VALIDATION_ERROR); }
    }
    private static void id(String id) { if(!id.matches("ds_[A-Za-z0-9]{26}")) throw new BusinessException(ErrorCode.VALIDATION_ERROR); }
}
