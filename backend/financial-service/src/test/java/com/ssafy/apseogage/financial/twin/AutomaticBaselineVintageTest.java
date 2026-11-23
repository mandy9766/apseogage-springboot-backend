package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.twin.domain.RevenueForecaster;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class AutomaticBaselineVintageTest {
    @Test void retrospectiveSelectionUsesCurrentVintageButNeverFutureKnownOrHeldOutTraining() throws Exception {
        var asOf=Instant.parse("2026-07-01T03:00:00Z");var days=new ArrayList<RevenueForecaster.SalesDay>();
        for(var date=LocalDate.of(2024,7,1);!date.isAfter(LocalDate.of(2026,7,1));date=date.plusDays(1))
            days.add(new RevenueForecaster.SalesDay(date,1000L+date.getMonthValue()*100,true,true,asOf));
        var service=new RevenueForecaster();
        var strict=service.forecast(asOf,days,Map.of());
        assertThat(strict.validation()).isEmpty();
        Class<?> mode=null;try{mode=Class.forName(RevenueForecaster.class.getName()+"$ValidationMode");}catch(ClassNotFoundException ignored){}
        assertThat(mode).as("Separate explicit current-vintage policy, no knownAt alteration").isNotNull();
        Object retrospective=Arrays.stream(mode.getEnumConstants()).filter(e->e.toString().equals("CURRENT_VINTAGE_RETROSPECTIVE")).findFirst().orElseThrow();
        var method=RevenueForecaster.class.getMethod("forecastDaily",Instant.class,List.class,Map.class,BigDecimal.class,List.class,mode);
        var result=(RevenueForecaster.DailyForecast)method.invoke(service,asOf,days,Map.of(),null,List.of(),retrospective);
        assertThat(result.forecast().validation()).isNotEmpty();
        assertThat(result.forecast().limitations()).contains("CURRENT_VINTAGE_RETROSPECTIVE_NOT_POINT_IN_TIME","TWELVE_MONTH_ACCURACY_NOT_VALIDATED");
        assertThat(result.forecast().validation()).allSatisfy(v->assertThat(v.folds()).allSatisfy(f->assertThat(f.trainingThrough()).isBefore(f.month().atDay(1))));
        var withUnknown=new ArrayList<>(days);
        var futureKnown=LocalDate.of(2024,6,30);withUnknown.add(new RevenueForecaster.SalesDay(futureKnown,900000000000L,true,true,asOf.plusSeconds(1)));
        assertThat(method.invoke(service,asOf,withUnknown,Map.of(),null,List.of(),retrospective)).isEqualTo(result);
    }
}
