package com.ssafy.apseogage.notification.alert.application;

import com.ssafy.apseogage.notification.alert.domain.AlertDtos.*;
import com.ssafy.apseogage.notification.alert.domain.AlertTypes;
import com.ssafy.apseogage.notification.alert.infrastructure.AlertRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AlertOperations {
    private final AlertRepository repository;
    private final Clock clock;
    public AlertOperations(AlertRepository repository,Clock clock) { this.repository=repository; this.clock=clock; }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public AlertList list(long user,long business,AlertRepository.Filter filter) { return repository.list(user,business,filter); }
    @Transactional(readOnly=true)
    public Detail detail(long user,long business,String id) { return repository.find(user,business,id).detail(); }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Preferences preferences(long user,long business) {
        var consent=repository.consent(user,business);
        return new Preferences(consent.auto(),consent.inApp(),false,repository.policy().thresholds(),consent.updatedAt(),consent.typeSettings(),null);
    }
    @Transactional
    public Preferences updatePreferences(long user,long business,boolean auto,boolean inApp) {
        return updatePreferences(user,business,auto,inApp,Map.of());
    }
    @Transactional
    public Preferences updatePreferences(long user,long business,boolean auto,boolean inApp,Map<String,Boolean> typePatch) {
        AlertTypes.validate(typePatch);
        var locked=repository.lockOrCreateConsent(user,business,clock.instant());
        var consent=locked.consent();
        var types=new java.util.HashMap<>(consent.typeSettings());
        types.putAll(typePatch);
        if(locked.created() || consent.auto()!=auto || consent.inApp()!=inApp || !types.equals(consent.typeSettings())) {
            Instant now=clock.instant();
            repository.updateConsent(user,business,auto,inApp,types,now);
            repository.audit("PREFERENCE_CHANGED",business,user,null,Map.of("autoReevaluationEnabled",auto,"inAppAlertEnabled",inApp,"typeSettings",types),now);
        }
        var current=repository.consent(user,business);
        return new Preferences(current.auto(),current.inApp(),false,repository.policy().thresholds(),current.updatedAt(),current.typeSettings(),"NEXT_DETECTION");
    }
    @Transactional
    public ReadResult read(long user,long business,String id) {
        var row=repository.find(user,business,id);
        Instant now=clock.instant();
        if(repository.read(user,business,row.id(),now)) repository.audit("ALERT_READ",business,user,row.id(),Map.of("read",true),now);
        return new ReadResult(id,true,repository.unread(user,business));
    }
    @Transactional
    public ReadAllResult readAll(long user,long business,Instant cutoff) {
        Instant now=clock.instant();
        var ids=repository.readAll(user,business,cutoff==null?now:cutoff,now);
        for(long id:ids) repository.audit("ALERT_READ",business,user,id,Map.of("read",true),now);
        return new ReadAllResult(ids.size(),repository.unread(user,business));
    }
    /** Trusted operator entry point, deliberately not exposed as an HTTP admin route. */
    @Transactional
    public void updateOperatingPolicy(String operator,String reason,String version,Thresholds thresholds) {
        if(operator==null || operator.isBlank() || reason==null || reason.isBlank() || version==null || version.isBlank()
            || thresholds==null || thresholds.scenarioCashDropWarning()==null || thresholds.scenarioCashDropWarning().signum()>=0
            || thresholds.scenarioCashDropWarning().abs().compareTo(java.math.BigDecimal.ONE)>0 || thresholds.cooldownMinutes()<0
            || thresholds.salesDropWarning()==null || thresholds.materialCostRatioRiseWarning()==null || thresholds.recurringCostRiseWarning()==null
            || thresholds.settlementDelayDaysWarning()<0) throw new IllegalArgumentException("Invalid operating policy");
        repository.updatePolicy(version,thresholds,operator,reason,clock.instant());
    }
}
