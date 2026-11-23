package com.ssafy.apseogage.notification.alert.presentation;

import com.ssafy.apseogage.notification.common.error.*;
import com.ssafy.apseogage.notification.common.web.RequestIdFilter;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.time.Clock;
import java.util.Collections;
import java.util.UUID;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE+1)
public class InternalAlertContextFilter extends OncePerRequestFilter {
    public static final String USER="notification.user", BUSINESS="notification.business";
    private final ObjectMapper json;
    private final Clock clock;
    public InternalAlertContextFilter(ObjectMapper json,Clock clock) { this.json=json; this.clock=clock; }
    @Override protected boolean shouldNotFilter(HttpServletRequest request) {
        String path=request.getRequestURI();
        return !(path.equals("/internal/alerts")||path.startsWith("/internal/alerts/")||path.equals("/internal/notification-preferences"));
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain) throws ServletException,IOException {
        try {
            request.setAttribute(USER,positive(single(request,"X-User-Id")));
            request.setAttribute(BUSINESS,positive(single(request,"X-Business-Id")));
            if(!allowedCaller(single(request,"X-Internal-Caller"),request)) throw new IllegalArgumentException();
            String id=single(request,"X-Request-Id");
            if(!UUID.fromString(id).toString().equalsIgnoreCase(id)) throw new IllegalArgumentException();
        } catch(IllegalArgumentException e) {
            response.setStatus(401); response.setContentType("application/json");
            response.setCharacterEncoding("UTF-8");
            json.writeValue(response.getWriter(),ErrorResponse.of(ErrorCode.UNAUTHORIZED,String.valueOf(request.getAttribute(RequestIdFilter.ATTRIBUTE)),clock.instant()));
            return;
        }
        chain.doFilter(request,response);
    }
    /**
     * Gateway is the only caller for everything. Simulation's chatbot (ALERT_READ, Spec 2026-09-26 C2)
     * may only GET alerts: it reads what the recipient already sees and can never mark read or change settings.
     */
    private static boolean allowedCaller(String caller,HttpServletRequest request) {
        if("gateway".equals(caller)) return true;
        String path=request.getRequestURI();
        return "simulation".equals(caller) && "GET".equals(request.getMethod())
            && (path.equals("/internal/alerts")||path.startsWith("/internal/alerts/"));
    }
    private static String single(HttpServletRequest request,String key) { var values=Collections.list(request.getHeaders(key)); if(values.size()!=1) throw new IllegalArgumentException(); return values.getFirst(); }
    private static long positive(String raw) { if(!raw.matches("[1-9][0-9]*")) throw new IllegalArgumentException(); long n=Long.parseLong(raw); if(n<=0) throw new IllegalArgumentException(); return n; }
}
