package com.yxw1268.fyp.web.filter;

import com.yxw1268.fyp.security.AuthoritiesConstants;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Signs in requests to the MCP endpoint with a personal access token ("Authorization: Bearer
 * ofx_..."). Only that endpoint takes these tokens, and it takes nothing else: an app sign-in token
 * does not work there, and an access token works nowhere else (the JWT check rejects it).
 */
public class AgentTokenFilter extends OncePerRequestFilter {

    public static final String PATH = "/api/mcp";

    /** A token's value to the login it belongs to, if it is a live token. */
    private final Function<String, Optional<String>> tokens;

    public AgentTokenFilter(Function<String, Optional<String>> tokens) {
        this.tokens = tokens;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !PATH.equals(request.getRequestURI()) || "OPTIONS".equals(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        String value = header != null && header.regionMatches(true, 0, "Bearer ", 0, 7) ? header.substring(7).strip() : null;
        Optional<String> login = value == null ? Optional.empty() : tokens.apply(value);
        if (login.isEmpty()) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setHeader("WWW-Authenticate", "Bearer realm=\"OnyxFit\"");
            response.setContentType("application/json");
            response
                .getWriter()
                .write("{\"error\":\"Use a personal access token: OnyxFit app, Settings, Connect an AI assistant.\"}");
            return;
        }
        SecurityContextHolder.getContext()
            .setAuthentication(
                new UsernamePasswordAuthenticationToken(login.orElseThrow(), null, List.of(new SimpleGrantedAuthority(AuthoritiesConstants.USER)))
            );
        try {
            chain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
