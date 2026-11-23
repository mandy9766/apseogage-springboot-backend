package com.ssafy.apseogage.financial.heldcard.application;

import com.ssafy.apseogage.financial.datasource.application.HeldCardQueryService;
import com.ssafy.apseogage.financial.sync.application.SyncWorkerProperties;
import com.ssafy.apseogage.financial.sync.domain.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class HeldCardCollector {
    private final HeldCardQueryService query;
    private final HeldCardEvidenceWriter writer;
    private final ObjectMapper mapper;
    private final Duration leaseDuration;
    @Autowired public HeldCardCollector(ObjectProvider<HeldCardQueryService> query,HeldCardEvidenceWriter writer,ObjectMapper mapper,SyncWorkerProperties properties) { this(query.getIfAvailable(),writer,mapper,properties); }
    public HeldCardCollector(HeldCardQueryService query,HeldCardEvidenceWriter writer,ObjectMapper mapper,SyncWorkerProperties properties) {
        this.query=query;this.writer=writer;this.mapper=mapper;this.leaseDuration=properties.leaseDuration();
    }
    public void collect(long job,String worker,LocalDate from,LocalDate to) {
        HeldCardSelectionService.requireProvider(query);
        if(from==null || to==null || from.isAfter(to) || from.isBefore(to.minusMonths(36))) throw new IllegalArgumentException("Invalid accepted card range");
        try {
            var fence=writer.capture(job,worker);
            writer.requestedRange(fence,from,to);
            var slices=new ArrayList<SliceOutcome>();
            long changed=0,duplicate=0,received=0,failed=0;
            HeldCardQueryService sourceQuery;
            try { sourceQuery=query.forBusiness(fence.business()).forSource(fence.identity()); }
            catch(RuntimeException invalidSource) {
                slices.add(SliceOutcome.failed("held-card:source",from,to,new SliceFailure("EXTERNAL_PROVIDER_UNAVAILABLE",false)));
                writer.finish(fence,json(slices),0,0,0,1,false);
                return;
            }
            // Preserve a failed slice for unavailable history, but still collect its valid overlap.
            LocalDate availableFrom=from,availableTo=to;
            var seed=sourceQuery.seedFixture();
            if(seed!=null) {
                if(from.isBefore(seed.periodStart())) {
                    LocalDate end=to.isBefore(seed.periodStart())?to:seed.periodStart().minusDays(1);
                    slices.add(SliceOutcome.failed("held-card:seed-coverage",from,end,new SliceFailure("SEED_RANGE_UNAVAILABLE",false))); failed++;
                    availableFrom=seed.periodStart();
                }
                if(to.isAfter(seed.periodEnd())) {
                    LocalDate start=from.isAfter(seed.periodEnd())?from:seed.periodEnd().plusDays(1);
                    slices.add(SliceOutcome.failed("held-card:seed-coverage",start,to,new SliceFailure("SEED_RANGE_UNAVAILABLE",false))); failed++;
                    availableTo=seed.periodEnd();
                }
            }
            for(LocalDate start=availableFrom;!start.isAfter(availableTo);) {
                LocalDate end=start.plusDays(30).isAfter(availableTo)?availableTo:start.plusDays(30);
                writer.heartbeat(fence,leaseDuration);
                try {
                    var result=sourceQuery.transactions(fence.business(),fence.cardToken(),start,end);
                    if(!fence.cardToken().equals(result.cardId()) || result.transactions().stream().anyMatch(r->r.date().isBefore(from)||r.date().isAfter(to))) throw new IllegalArgumentException("Invalid provider card scope");
                    var written=writer.transactions(fence,result.transactions());changed+=written.changed();duplicate+=written.duplicate();received+=result.transactions().size();
                    slices.add(SliceOutcome.collected("held-card:transactions",start,end,result.transactions().size(),result.transactions().size(),true));
                } catch(HeldCardEvidenceWriter.StaleCollection stale) { throw stale; }
                catch(RuntimeException failure) { failed++;slices.add(SliceOutcome.failed("held-card:transactions",start,end,new SliceFailure("EXTERNAL_PROVIDER_UNAVAILABLE",true))); }
                writer.progress(fence,json(slices),received);start=end.plusDays(1);
            }
            for(YearMonth start=YearMonth.from(availableFrom),last=YearMonth.from(availableTo);!availableFrom.isAfter(availableTo) && !start.isAfter(last);) {
                YearMonth end=start.plusMonths(11).isAfter(last)?last:start.plusMonths(11);
                writer.heartbeat(fence,leaseDuration);
                try {
                    var bills=sourceQuery.bills(fence.business(),fence.cardToken(),start,end);
                    for(var bill:bills) if(bill.month().isBefore(start)||bill.month().isAfter(end)) throw new IllegalArgumentException("Invalid provider bill range");
                    var written=writer.bills(fence,bills);changed+=written.changed();duplicate+=written.duplicate();received+=bills.size();
                    slices.add(SliceOutcome.collected("held-card:bills",start.atDay(1),end.atEndOfMonth(),bills.size(),bills.size(),true));
                } catch(HeldCardEvidenceWriter.StaleCollection stale) { throw stale; }
                catch(RuntimeException failure) { failed++;slices.add(SliceOutcome.failed("held-card:bills",start.atDay(1),end.atEndOfMonth(),new SliceFailure("EXTERNAL_PROVIDER_UNAVAILABLE",true))); }
                writer.progress(fence,json(slices),received);start=end.plusMonths(1);
            }
            writer.finish(fence,json(slices),received,changed,duplicate,failed,slices.stream().anyMatch(SliceOutcome::succeeded));
        } catch(HeldCardEvidenceWriter.StaleCollection stale) {
            // Recovery owns the job now; do not finish or change the disconnected source.
        }
    }
    private String json(List<SliceOutcome> slices) { return mapper.writeValueAsString(new StageProgress(SyncStage.HELD_CARD_FETCH,slices)); }
}
