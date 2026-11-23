package com.ssafy.apseogage.simulation.scenario.application;

import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.Scope;

/** Only confirmed Financial scope/version identifiers cross the draft admission boundary. */
public interface DraftTwinPort {
    record Basis(long businessId,long storeId,long internalVersionId,long versionNo) {}
    Basis resolve(Scope scope,Long requestedVersion);
    Basis reference(Scope scope,long internalVersionId);
}
