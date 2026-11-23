package com.ssafy.apseogage.financial.twin.domain;

/** Trusted request context, never synthesized for an automatic refresh. */
public record TwinCaptureContext(long userId,String requestId,long minimumReserveAmount) {
    public TwinCaptureContext {
        if(userId<=0 || requestId==null || !requestId.matches("[A-Za-z0-9_.:-]{1,100}")
                || minimumReserveAmount<0 || minimumReserveAmount>9_007_199_254_740_991L)
            throw new IllegalArgumentException("Invalid approved calculation context");
    }
}
