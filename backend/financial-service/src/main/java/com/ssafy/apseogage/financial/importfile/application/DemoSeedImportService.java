package com.ssafy.apseogage.financial.importfile.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.importfile.domain.ImportDigest;
import com.ssafy.apseogage.financial.importfile.domain.ImportProvenance;
import com.ssafy.apseogage.financial.importfile.domain.ImportViews.Acceptance;
import com.ssafy.apseogage.financial.importfile.domain.ImportViews.DemoSeedStatus;
import com.ssafy.apseogage.financial.importfile.infrastructure.DeliveryImportRepository;
import com.ssafy.apseogage.financial.integration.domain.BusinessDemoPort;
import com.ssafy.apseogage.financial.integration.domain.DemoSeedImportSources;
import org.springframework.stereotype.Service;

/**
 * 시연 가게의 POS·정산 불러오기 — 운영자 스크립트 없이 화면에서 (FR-DATA-021, FR-DATA-008).
 *
 * <p>검증·적용·Job·Outbox 를 새로 만들지 않는다. 운영자 스크립트와 같은 바이트·같은
 * TEST_FIXTURE 출처로 기존 {@link DeliveryImportService#validate} · {@link DeliveryImportService#accept}
 * 를 부른다. 그래서 파일 해시·중복 판정이 스크립트 경로와 같다.
 *
 * <p>라우팅되지 않은 사업장은 404 다. 실패한 시드가 다른 경로로 대체되지 않는다.
 *
 * <p>Spec: {@code docs/specs/2026-09-25-demo-connect-flow.md}
 */
@Service
public class DemoSeedImportService {
    private final DeliveryImportService imports;
    private final DocumentedSettlementImportSupport documented;
    private final DeliveryImportRepository repository;
    private final BusinessDemoPort demo;

    public DemoSeedImportService(DeliveryImportService imports, DocumentedSettlementImportSupport documented,
            DeliveryImportRepository repository, BusinessDemoPort demo) {
        this.imports=imports;this.documented=documented;this.repository=repository;this.demo=demo;
    }

    /** 화면이 불러오기 버튼을 보일지 정한다. 라우팅 설정만 보고 제공자 Adapter 를 부르지 않는다. */
    public DemoSeedStatus status(InternalContext context) {
        DeliveryImportService.requireContext(context);
        boolean enabled=demo.matches(context.businessId());
        return new DemoSeedStatus(enabled,enabled?demo.version(context.businessId()):null);
    }

    public Acceptance importPos(InternalContext context, String key, String requestId) {
        var sources=sources(context);
        return run(context,sources,"pos-sales.csv",sources.posCsv(),"POS_STANDARD","POS_STANDARD",key,requestId);
    }

    /** 은행 수집이 남긴 시드 근거가 있어야 한다. 없으면 409 — 은행 수집 뒤 다시 부르라는 뜻이다. */
    public Acceptance importSettlements(InternalContext context, String key, String requestId) {
        var sources=sources(context);
        var origin=new ImportProvenance("TEST_FIXTURE",sources.datasetVersion(),sources.manifestHash());
        if(!documented.collected(context.businessId(),context.storeId(),origin)) throw new BusinessException(ErrorCode.SEED_SOURCE_NOT_COLLECTED);
        return run(context,sources,"settlements.json",sources.settlementsJson(),"DELIVERY_SETTLEMENT",DocumentedSettlementImportSupport.FORMAT,key,requestId);
    }

    private DemoSeedImportSources sources(InternalContext context) {
        DeliveryImportService.requireStore(context);
        return demo.importSources(context.businessId()).orElseThrow(BusinessException::notFound);
    }

    private Acceptance run(InternalContext context, DemoSeedImportSources sources, String fileName, byte[] content,
            String type, String platform, String key, String requestId) {
        String provenance="{\"kind\":\"TEST_FIXTURE\",\"datasetVersion\":\""+sources.datasetVersion()+"\",\"manifestHash\":\""+sources.manifestHash()+"\"}";
        try {
            var validation=imports.validate(context,fileName,content,type,platform,provenance);
            return imports.accept(context,validation.validationId(),"ABORT_ALL",key,requestId);
        } catch(BusinessException duplicate) {
            if(duplicate.errorCode()!=ErrorCode.DUPLICATE_IMPORT) throw duplicate;
            // 같은 파일을 이미 적용했다 — 새 Job 을 만들지 않고 그 Job 을 돌려준다 (NFR-003).
            return repository.find("""
                    select j.public_id,j.status from financial.import_file f join financial.sync_job j on j.sync_job_id=f.sync_job_id
                    where f.business_id=? and f.store_id=? and f.file_hash=?
                      and f.provenance_kind='TEST_FIXTURE' and f.dataset_version=? and f.manifest_hash=?
                    """,context.businessId(),context.storeId(),ImportDigest.bytes(content),sources.datasetVersion(),sources.manifestHash())
                .map(job -> new Acceptance(job.text("public_id"),"IMPORT",job.text("status"),true))
                .orElseThrow(() -> duplicate);
        }
    }
}
