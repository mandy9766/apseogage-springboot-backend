package com.ssafy.apseogage.financial.integration.domain;
/** Explicit business-scoped synthetic provider selection, configured by the operator. */
public interface BusinessDemoPort {
    boolean matches(long business);
    String version(long business);
    FinancialAccountPort accounts(long business);
    HeldCardPort cards(long business);
    /** 라우팅된 사업장만 값이 있다. 없으면 다른 경로로 대체하지 않는다. */
    java.util.Optional<DemoSeedImportSources> importSources(long business);
}
