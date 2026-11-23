package com.ssafy.apseogage.financial.integration;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.*;
import com.ssafy.apseogage.financial.integration.domain.*;
import com.ssafy.apseogage.financial.datasource.application.*;
import java.nio.file.Path;
import java.util.List;
class DemoSeedRoutingTest {
    private DemoSeedRouting routing() {
        return new DemoSeedRouting("4", Path.of("../../infra/seed/1.1.0").toAbsolutePath().toString(), "1.1.0");
    }
    @Test void explicitBusinessOnlyAndRealPortUnchanged() {
        var real=mock(FinancialAccountPort.class);
        when(real.provider()).thenReturn(ProviderCode.SSAFY_FINANCE);
        var locator=new ProviderAccountLocator(List.of(real),mock(ProviderCredentialResolver.class));
        ReflectionTestUtils.setField(locator,"demo",routing());
        assertThat(locator.portFor(4,ProviderCode.MOCK).fetchAccounts(4L,ProviderCredential.none())).hasSize(2);
        assertThat(locator.portFor(5,ProviderCode.SSAFY_FINANCE)).isSameAs(real);
        assertThatThrownBy(()->locator.portFor(5,ProviderCode.MOCK)).isInstanceOf(RuntimeException.class);
    }
    @Test void heldCardsUseSameScopedDataset() {
        var real=mock(HeldCardPort.class);
        var service=new HeldCardQueryService(real,mock(ProviderCredentialResolver.class));
        ReflectionTestUtils.setField(service,"demo",routing());
        assertThat(service.seedFixture(4).seedVersion()).isEqualTo("1.1.0");
        assertThat(service.seedFixture(5)).isNull();
        assertThat(service.forBusiness(5)).isSameAs(service);
    }
    @Test void incompleteConfigurationFailsClosed() {
        assertThatThrownBy(()->new DemoSeedRouting("4","", "1.1.0")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new DemoSeedRouting("", "somewhere", "1.1.0")).isInstanceOf(IllegalArgumentException.class);
        assertThat(new DemoSeedRouting("", "", "").enabled()).isFalse();
        assertThat(new DemoSeedRouting("", "", "", "").enabled()).isFalse();
    }

    private static String seed(String version) { return Path.of("../../infra/seed/"+version).toAbsolutePath().toString(); }

    @Test void extraRoutesGiveEachBusinessItsOwnDatasetWhileTheSharedScopeIsUnchanged() {
        var routing=new DemoSeedRouting("4",seed("1.1.0"),"1.1.0","7=2.2.20260925@"+seed("2.2.20260925")+"; 9 = 2.0.0 @ "+seed("2.0.0"));
        var real=mock(FinancialAccountPort.class);
        when(real.provider()).thenReturn(ProviderCode.SSAFY_FINANCE);
        var locator=new ProviderAccountLocator(List.of(real),mock(ProviderCredentialResolver.class));
        ReflectionTestUtils.setField(locator,"demo",routing);
        assertThat(routing.version(4)).isEqualTo("1.1.0");
        assertThat(routing.version(7)).isEqualTo("2.2.20260925");
        assertThat(routing.version(9)).isEqualTo("2.0.0");
        assertThat(routing.require(4).fixture().storeCode()).isNotEqualTo(routing.require(7).fixture().storeCode());
        assertThat(locator.portFor(7,ProviderCode.MOCK).fetchAccounts(7L,ProviderCredential.none()))
                .extracting(NormalizedAccount::bankName).containsExactly("KB국민은행","신한은행");
        assertThat(locator.portFor(5,ProviderCode.SSAFY_FINANCE)).isSameAs(real);
        assertThatThrownBy(()->locator.portFor(5,ProviderCode.MOCK)).isInstanceOf(RuntimeException.class);
        var fallback=mock(SeedDatasets.class);
        assertThat(routing.forBusiness(7,fallback)).isSameAs(routing.require(7));
        assertThat(routing.forBusiness(5,fallback)).isSameAs(fallback);
    }

    @Test void aRoutedSourceKeepsItsOwnDatasetWhenCollectedByItsVersion() {
        var routing=new DemoSeedRouting("","","","7=2.2.20260925@"+seed("2.2.20260925"));
        var port=(com.ssafy.apseogage.financial.integration.infrastructure.mock.MockFinancialAccountAdapter)routing.accounts(7);
        assertThat(routing.enabled()).isTrue();
        assertThat(port.forSeed("2.2.20260925")).isSameAs(port);
        assertThat(routing.dataset()).isNull();
    }

    /** {@code python generate_seed_200.pos_csv(2.2.20260925)} 출력의 sha256 — 운영자 스크립트가 올리던 바이트다. */
    private static final String PYTHON_POS_CSV_SHA256="27eaa1160ebf84ef9251a5fb8700b456429c00958a7a2c107c1aeeac0862f699";

    @Test void importSourcesAreTheOperatorScriptBytesForRoutedBusinessesOnly() throws Exception {
        String restaurant=seed("2.2.20260925");
        var routing=new DemoSeedRouting("","","","7=2.2.20260925@"+restaurant);
        var sources=routing.importSources(7).orElseThrow();
        assertThat(sources.datasetVersion()).isEqualTo("2.2.20260925");
        assertThat(sources.manifestHash()).isEqualTo(sha256(java.nio.file.Files.readAllBytes(Path.of(restaurant,"manifest.json"))));
        assertThat(sources.settlementsJson()).isEqualTo(java.nio.file.Files.readAllBytes(Path.of(restaurant,"raw/settlements.json")));
        assertThat(sources.posCsv()).hasSize(121796);
        assertThat(sha256(sources.posCsv())).isEqualTo(PYTHON_POS_CSV_SHA256);
        assertThat(routing.importSources(5)).isEmpty();
        assertThat(new DemoSeedRouting("","","").importSources(7)).isEmpty();
    }

    @Test void filesChangedAfterStartupAreRejectedInsteadOfImported(@org.junit.jupiter.api.io.TempDir Path copy) throws Exception {
        var original=Path.of(seed("2.2.20260925"));
        try(var files=java.nio.file.Files.walk(original)) {
            for(var file:files.toList()) {
                var target=copy.resolve(original.relativize(file).toString());
                if(java.nio.file.Files.isDirectory(file)) java.nio.file.Files.createDirectories(target);
                else java.nio.file.Files.copy(file,target);
            }
        }
        var routing=new DemoSeedRouting("","","","7=2.2.20260925@"+copy);
        assertThat(routing.importSources(7)).isPresent();
        var settlements=copy.resolve("raw/settlements.json");
        byte[] kept=java.nio.file.Files.readAllBytes(settlements);
        java.nio.file.Files.writeString(settlements,"\n",java.nio.file.StandardOpenOption.APPEND);
        assertThatThrownBy(()->routing.importSources(7)).isInstanceOf(IllegalStateException.class);
        java.nio.file.Files.write(settlements,kept);
        java.nio.file.Files.writeString(copy.resolve("manifest.json"),"\n",java.nio.file.StandardOpenOption.APPEND);
        assertThatThrownBy(()->routing.importSources(7)).isInstanceOf(IllegalStateException.class);
    }

    private static String sha256(byte[] content) throws Exception {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(content));
    }

    @Test void malformedOrDuplicatedRoutesFailClosed() {
        String restaurant=seed("2.2.20260925");
        assertThatThrownBy(()->new DemoSeedRouting("4",seed("1.1.0"),"1.1.0","4=2.2.20260925@"+restaurant))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("twice");
        assertThatThrownBy(()->new DemoSeedRouting("","","","7=2.2.20260925@"+restaurant+";7=2.2.20260925@"+restaurant))
                .isInstanceOf(IllegalArgumentException.class);
        for (String bad : List.of("7", "7=2.2.20260925", "=2.2.20260925@"+restaurant, "7=@"+restaurant, "7=2.2.20260925@", "0=2.2.20260925@"+restaurant))
            assertThatThrownBy(()->new DemoSeedRouting("","","",bad)).as(bad).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new DemoSeedRouting("","","","7=2.2.20260928@"+restaurant)).isInstanceOf(RuntimeException.class);
    }
}
