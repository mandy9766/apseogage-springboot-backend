package com.ssafy.apseogage.financial.twin.application;

import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.twin.infrastructure.*;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.*;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** FIN-I29: frozen, read-only month evidence in one consistent database snapshot. */
@Service
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class TwinMonthDetailService {
    private static final ZoneId KST=ZoneId.of("Asia/Seoul");
    private static final long MAX=9_007_199_254_740_991L;
    private final TwinSnapshotReader versions;
    private final TwinBaselineRepository baselines;
    private final TwinMonthDetailRepository rows;
    public TwinMonthDetailService(TwinSnapshotReader versions,TwinBaselineRepository baselines,TwinMonthDetailRepository rows){
        this.versions=versions;this.baselines=baselines;this.rows=rows;
    }
    public record Summary(long cashIn,long cashOut,long netCashFlow,long transactionCount) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Item(String id,LocalDate date,String direction,long amount,String category,String displayName) {}
    public record Detail(long twinVersion,String month,Instant asOf,String dataStatus,Summary summary,
        int page,int size,long totalElements,long totalPages,List<Item> items) {}

    public Detail detail(InternalContext context,long version,String month,String direction,int page,int size) {
        if(context==null || context.storeId()==null || context.storeId()<=0 || version<=0 || version>MAX
            || page<1 || size<1 || size>100 || direction==null || !List.of("ALL","IN","OUT").contains(direction)
            || month==null || !month.matches("[0-9]{4}-(0[1-9]|1[0-2])"))throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        YearMonth selected;
        try {selected=YearMonth.parse(month);}catch(RuntimeException bad){throw new BusinessException(ErrorCode.VALIDATION_ERROR);}
        var header=versions.findVersion(context.businessId(),context.storeId(),version)
            .orElseThrow(()->new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
        Instant from=selected.atDay(1).atStartOfDay(KST).toInstant();
        Instant until=selected.plusMonths(1).atDay(1).atStartOfDay(KST).toInstant();
        var totals=rows.totals(header.twinVersionId(),from,until,header.asOf());
        checked(totals.cashIn());checked(totals.cashOut());
        long net;
        try {net=Math.subtractExact(totals.cashIn(),totals.cashOut());}catch(ArithmeticException bad){throw new BusinessException(ErrorCode.TWIN_NOT_READY);}
        checked(net);checked(totals.transactionCount());
        long count=rows.count(header.twinVersionId(),from,until,header.asOf(),direction);
        checked(count);
        var items=rows.page(header.twinVersionId(),from,until,header.asOf(),direction,(long)(page-1)*size,size)
            .stream().map(r->new Item(r.id(),r.occurredAt().atZone(KST).toLocalDate(),r.direction(),checked(r.amount()),r.category(),r.displayName())).toList();
        // Pre-baseline historical versions have frozen cash rows but no projection/diagnostic.
        String status=baselines.find(header.twinVersionId())
            .flatMap(projection->projection.diagnostic().analyzedMonths().stream()
                .filter(m->month.equals(m.month())).map(m->m.dataStatus().name()).findFirst())
            .orElse("INCOMPLETE");
        return new Detail(version,month,header.asOf(),status,new Summary(totals.cashIn(),totals.cashOut(),net,totals.transactionCount()),
            page,size,count,count/size+(count%size==0?0:1),items);
    }
    private static long checked(long value){if(value < -MAX || value>MAX)throw new BusinessException(ErrorCode.TWIN_NOT_READY);return value;}
}
