package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.ssafy.apseogage.financial.twin.application.TwinVersionRefresh;
import com.ssafy.apseogage.financial.twin.application.TwinVersionWriter;
import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinRefreshScopeReader;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class TwinVersionRefreshTest {
    @Test
    void failedScopeDoesNotStarveLaterScopesAndIsRetriedNextCycle() {
        var first = new TwinScope(1, 1L);
        var second = new TwinScope(2, 2L);
        var scopes = mock(TwinRefreshScopeReader.class);
        var writer = mock(TwinVersionWriter.class);
        when(scopes.last()).thenReturn(Optional.of(second));
        when(scopes.after(0, 0, second, 1)).thenReturn(List.of(first));
        when(scopes.after(1, 1, second, 1)).thenReturn(List.of(second));
        when(writer.refresh(first)).thenThrow(new IllegalStateException("database failure"));
        when(writer.refresh(second)).thenReturn(Optional.empty());
        var refresh = new TwinVersionRefresh(scopes, writer);
        assertThat(refresh.refresh(1)).isZero();
        assertThat(refresh.refresh(1)).isZero();
        assertThat(refresh.refresh(1)).isZero();
        verify(writer, times(2)).refresh(first);
        verify(writer).refresh(second);
    }

    @Test
    void continuousNewScopesCannotKeepOldChangedScopesBehindAnEndlessCursor() {
        var first = new TwinScope(1, 1L);
        var second = new TwinScope(2, 2L);
        var third = new TwinScope(3, 3L);
        var scopes = mock(TwinRefreshScopeReader.class);
        var writer = mock(TwinVersionWriter.class);
        when(scopes.last()).thenReturn(Optional.of(second), Optional.of(third));
        when(scopes.after(0, 0, second, 1)).thenReturn(List.of(first));
        when(scopes.after(1, 1, second, 1)).thenReturn(List.of(second));
        when(scopes.after(0, 0, third, 1)).thenReturn(List.of(first));
        var refresh = new TwinVersionRefresh(scopes, writer);
        refresh.refresh(1);
        refresh.refresh(1);
        refresh.refresh(1);
        verify(writer, times(2)).refresh(first);
        verify(scopes).after(0, 0, third, 1);
    }
}
