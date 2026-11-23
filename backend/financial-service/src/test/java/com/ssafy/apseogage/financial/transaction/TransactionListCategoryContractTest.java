package com.ssafy.apseogage.financial.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.financial.common.web.InternalContextResolver;
import com.ssafy.apseogage.financial.transaction.application.TransactionListService;
import com.ssafy.apseogage.financial.transaction.domain.TransactionCategory;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionListReader;
import com.ssafy.apseogage.financial.transaction.presentation.TransactionListController;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class TransactionListCategoryContractTest {
    private TransactionListService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        service = mock(TransactionListService.class);
        mvc = MockMvcBuilders.standaloneSetup(new TransactionListController(service))
                .setCustomArgumentResolvers(new InternalContextResolver())
                .setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC()))
                .build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"IN", "OUT"})
    void acceptsAllClassifiedCategoriesUsedByDirectionSections(String direction) throws Exception {
        var categories = Arrays.stream(TransactionCategory.values())
                .filter(category -> category != TransactionCategory.UNKNOWN)
                .map(Enum::name).toList();
        assertThat(categories).contains("DEBT_PRINCIPAL", "FINANCE_INCOME");
        when(service.list(any(), anyInt(), anyInt())).thenReturn(new TransactionListService.Result(
                List.of(), new TransactionListReader.Summary(0, 0, 0, 0)));

        mvc.perform(request().param("direction", direction)
                .param("category", String.join(",", categories)).param("page", "1").param("size", "20"))
                .andExpect(status().isOk());

        var filter = ArgumentCaptor.forClass(TransactionListReader.Filter.class);
        verify(service).list(filter.capture(), org.mockito.ArgumentMatchers.eq(1), org.mockito.ArgumentMatchers.eq(20));
        assertThat(filter.getValue().direction()).isEqualTo(direction);
        assertThat(filter.getValue().categories()).containsExactlyElementsOf(categories);
        assertThat(filter.getValue().businessId()).isEqualTo(77L);
        assertThat(filter.getValue().storeId()).isEqualTo(42L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"NOT_A_CATEGORY", "SALES,NOT_A_CATEGORY", "SALES,", ""})
    void rejectsUnknownAndEmptyCategoryValues(String categories) throws Exception {
        mvc.perform(request().param("category", categories)).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    private MockHttpServletRequestBuilder request() {
        return get(ApiPaths.INTERNAL + "/stores/42/transactions")
                .header("X-User-Id", "1").header("X-Business-Id", "77")
                .header("X-Store-Id", "42").header("X-Internal-Caller", "gateway-api");
    }
}
