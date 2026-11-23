package com.ssafy.apseogage.gateway.notification;

import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** NOTI requires UUID tracing; the shared filter also permits legacy opaque request IDs. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE+1)
public class NotificationRequestIdFilter extends OncePerRequestFilter {
    @Override protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().matches("/api/v1/businesses/[^/]+/(alerts(?:/.*)?|notification-preferences)");
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
        throws ServletException,IOException {
        String id=(String)request.getAttribute(RequestIdFilter.ATTRIBUTE);
        try { if(id==null||!UUID.fromString(id).toString().equalsIgnoreCase(id))id=null; }
        catch(IllegalArgumentException ex) { id=null; }
        if(id==null)id=UUID.randomUUID().toString();
        request.setAttribute(RequestIdFilter.ATTRIBUTE,id);response.setHeader(RequestIdFilter.HEADER,id);
        MDC.put(RequestIdFilter.MDC_KEY,id);
        chain.doFilter(request,response);
    }
}
