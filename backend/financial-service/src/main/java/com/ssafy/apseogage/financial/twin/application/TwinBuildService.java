package com.ssafy.apseogage.financial.twin.application;

import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.common.event.Topics;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.outbox.application.OutboxAppender;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinBuildRepository;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinBuildRepository.Job;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TwinBuildService {
    private final TwinBuildRepository jobs;
    private final OutboxAppender outbox;
    private final Clock clock;
    public TwinBuildService(TwinBuildRepository jobs,OutboxAppender outbox,Clock clock) {this.jobs=jobs;this.outbox=outbox;this.clock=clock;}
    public record Request(String reason,LocalDate baseDate,Long minimumReserveAmount) {
        public Request(String reason,LocalDate baseDate){this(reason,baseDate,null);}
    }
    public record Accepted(Job job,boolean reused) {}
    // User confirmation and classification correction are both explicit USER_CORRECTION in BE-019.
    private static final Map<String,String> REASONS=Map.of("INITIAL","INITIAL_SYNC","USER_CONFIRMATION","USER_CORRECTION",
            "NEW_DATA","INCREMENTAL_SYNC","CLASSIFICATION_CHANGED","USER_CORRECTION");
    @Transactional
    public Accepted accept(InternalContext context,Request request,String rawKey,String requestId) {
        requireStore(context); UUID key=key(rawKey);
        if(request==null || request.reason()==null || !REASONS.containsKey(request.reason())) throw error(ErrorCode.VALIDATION_ERROR);
        String hash=hash("build\n"+request.reason()+"\n"+Objects.toString(request.baseDate(),"omitted"));
        jobs.lock(context.businessId(),context.storeId());
        var previous=jobs.keyed(context.businessId(),context.storeId(),key);
        if(previous.isPresent())return replay(previous.get(),hash,context.userId());
        LocalDate today=LocalDate.now(clock.withZone(ZoneId.of("Asia/Seoul")));
        if(request.baseDate()!=null && !today.equals(request.baseDate()))throw error(ErrorCode.VALIDATION_ERROR);
        gate(context);
        com.ssafy.apseogage.financial.twin.domain.TwinCaptureContext capture=null;
        if(request.minimumReserveAmount()!=null) {
            try{capture=new com.ssafy.apseogage.financial.twin.domain.TwinCaptureContext(context.userId(),requestId,request.minimumReserveAmount());}
            catch(IllegalArgumentException e){throw error(ErrorCode.VALIDATION_ERROR);}
        }
        var accepted=create(context,key,hash,request.reason(),REASONS.get(request.reason()),UUID.randomUUID(),today,null,requestId);
        if(capture!=null)jobs.captureContext(accepted.job().jobId(),capture);
        return accepted;
    }
    @Transactional
    public Accepted retry(InternalContext context,String jobId,String rawKey,String requestId) {
        requireStore(context); UUID key=key(rawKey);
        Job original=find(context,jobId); // Scope must be checked before lookup by retry key.
        jobs.lock(context.businessId(),context.storeId());
        String hash=hash("retry\n"+jobId);
        var previous=jobs.keyed(context.businessId(),context.storeId(),key);
        if(previous.isPresent())return replay(previous.get(),hash,context.userId());
        original=find(context,jobId);
        if(!original.status().equals("FAILED") || !original.retryable())throw error(ErrorCode.JOB_NOT_RETRYABLE);
        gate(context);
        var accepted=create(context,key,hash,original.reason(),original.generationReason(),original.generationKey(),original.baseDate(),jobId,requestId);
        jobs.captureContext(original.jobId()).ifPresent(c->jobs.captureContext(accepted.job().jobId(),c));
        return accepted;
    }
    public Job find(InternalContext context,String id) {
        var job=jobs.find(context.businessId(),id).orElseThrow(()->error(ErrorCode.JOB_NOT_FOUND));
        if(context.hasStore() && context.storeId()!=job.storeId())throw error(ErrorCode.JOB_NOT_FOUND);
        return job;
    }
    public Job current(InternalContext context) {
        requireStore(context);return jobs.latest(context.businessId(),context.storeId()).orElseThrow(()->error(ErrorCode.JOB_NOT_FOUND));
    }
    private void gate(InternalContext context) {
        if(jobs.active(context.businessId(),context.storeId()))throw error(ErrorCode.TWIN_BUILD_ALREADY_RUNNING);
        // Pending candidates remain unconfirmed and are excluded by the frozen recurring-input query.
    }
    private Accepted create(InternalContext context,UUID key,String hash,String reason,String mapped,UUID generation,
            LocalDate date,String parent,String requestId) {
        if(requestId!=null && !requestId.matches("[A-Za-z0-9_.:-]{1,100}"))throw error(ErrorCode.VALIDATION_ERROR);
        var now=clock.instant();String id=PublicId.generate(PublicId.Prefix.JOB).value();
        UUID event=outbox.append("TWIN_BUILD",id,Topics.FINANCIAL_SYNC_REQUESTED,context.businessId(),
                Map.of("jobId",id,"jobType","TWIN_BUILD","storeId",context.storeId()),now);
        var job=new Job(id,context.businessId(),context.storeId(),context.userId(),requestId,key,hash,reason,mapped,generation,date,
                event,parent,"QUEUED",0,null,false,null,null,now,null,null,now);
        jobs.insert(job);return new Accepted(job,false);
    }
    private static Accepted replay(Job job,String hash,long actor) {
        if(job.userId()!=actor || !job.hash().equals(hash))throw error(ErrorCode.IDEMPOTENCY_KEY_REUSED);return new Accepted(job,true);
    }
    public static void requireStore(InternalContext c) {if(!c.hasStore())throw error(ErrorCode.UNAUTHORIZED);}
    private static UUID key(String raw) {
        if(raw==null || !raw.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"))throw error(ErrorCode.VALIDATION_ERROR);
        return UUID.fromString(raw);
    }
    private static String hash(String text) {
        try {return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static BusinessException error(ErrorCode code) {return new BusinessException(code);}
}
