package com.ssafy.apseogage.financial.importfile.presentation;

import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.common.web.RequestIdFilter;
import com.ssafy.apseogage.financial.importfile.application.DemoSeedImportService;
import com.ssafy.apseogage.financial.importfile.domain.ImportViews.Acceptance;
import com.ssafy.apseogage.financial.importfile.domain.ImportViews.DemoSeedStatus;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * 시연 가게 POS·정산 불러오기. 응답은 IMP-02 접수와 같다 — 202 신규, 200 재조회·이미 적용.
 *
 * <p>Idempotency-Key 를 UUID 로 먼저 읽는다. 형식이 틀린 키로 파일부터 저장하지 않기 위해서다.
 */
@RestController
@RequestMapping("/internal")
public class InternalDemoSeedImportController {
    private final DemoSeedImportService service;
    public InternalDemoSeedImportController(DemoSeedImportService service) { this.service=service; }
    @GetMapping("/demo-seed")
    public DemoSeedStatus status(InternalContext context) { return service.status(context); }
    @PostMapping("/demo-seed-imports/pos")
    public ResponseEntity<Acceptance> pos(InternalContext context,@RequestHeader("Idempotency-Key") UUID key,
            @RequestAttribute(RequestIdFilter.ATTRIBUTE) String requestId) {
        return reply(service.importPos(context,key.toString(),requestId));
    }
    @PostMapping("/demo-seed-imports/settlements")
    public ResponseEntity<Acceptance> settlements(InternalContext context,@RequestHeader("Idempotency-Key") UUID key,
            @RequestAttribute(RequestIdFilter.ATTRIBUTE) String requestId) {
        return reply(service.importSettlements(context,key.toString(),requestId));
    }
    private static ResponseEntity<Acceptance> reply(Acceptance result) { return ResponseEntity.status(result.replay()?200:202).body(result); }
}
