package com.ssafy.apseogage.simulation.scenario.application;
import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.Scope;
import com.ssafy.apseogage.simulation.scenario.infrastructure.*;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.*;
import com.ssafy.apseogage.simulation.common.error.*;
import java.util.Map;
import org.springframework.stereotype.Service;
@Service
public class ScenarioSimulationExecution {
    private final JdbcDraftAdmissionRepository drafts;private final JdbcScenarioVersionRepository versions;
    private final com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository cards;private final DraftTwinPort twins;private final SimulationJobIntake intake;
    public ScenarioSimulationExecution(JdbcDraftAdmissionRepository d,JdbcScenarioVersionRepository v,DraftTwinPort t,SimulationJobIntake i,com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository c){cards=c;drafts=d;versions=v;twins=t;intake=i;}
    public java.util.Optional<IntakeResult> replay(Scope s,String id,String key,long version,long twin,int horizon){
        if(version<=0 || twin<=0 || horizon!=12)throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        return intake.replayPublicSimulation(s.userId(),s.businessId(),s.storeId(),id,version,twin,horizon,key);
    }
    public IntakeResult submit(Scope s,String id,String key,String requestId,long version,long twinVersion,int horizon,long reserve){
        if(version<=0 || twinVersion<=0 || horizon!=12 || reserve<0)throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        var existing=replay(s,id,key,version,twinVersion,horizon);if(existing.isPresent())return existing.get();
        drafts.requireOwnedDraft(s,id,false);
        try { return intake.accept(new IntakeCommand(s.businessId(),s.storeId(),id,JobType.SIMULATION,version,twinVersion,
            Map.of("horizonMonths",horizon,"minimumReserve",reserve,"publicOperation","SIM01"),key,requestId,null,s.userId()),()->{
                drafts.requireOwnedDraft(s,id,true);
                var current=versions.current(s.businessId(),s.storeId(),id,true);
                if(current.versionNo()!=version)throw new BusinessException(ErrorCode.VERSION_CONFLICT);
                if(cards.findAll(current.versionId()).stream().noneMatch(com.ssafy.apseogage.simulation.card.domain.CardSnapshot::enabled))throw new BusinessException(ErrorCode.NO_ACTIVE_CARD);
                twins.resolve(s,twinVersion);
            });
        }catch(BusinessException race){
            if(race.errorCode()!=ErrorCode.IDEMPOTENCY_KEY_REUSED)throw race;
            return replay(s,id,key,version,twinVersion,horizon).orElseThrow(()->race);
        }
    }
}
