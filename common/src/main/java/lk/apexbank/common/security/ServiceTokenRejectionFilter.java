package lk.apexbank.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/** Public {@code /api/v1/**} endpoints accept user tokens only: a service token gets 401. */
class ServiceTokenRejectionFilter extends OncePerRequestFilter {

    // Matches the decoded path, as Spring MVC does, so percent-encoding cannot bypass it.
    private final RequestMatcher publicApi = PathPatternRequestMatcher.withDefaults().matcher("/api/v1/**");
    private final AuthenticationEntryPoint entryPoint;

    ServiceTokenRejectionFilter(AuthenticationEntryPoint entryPoint) {
        this.entryPoint = entryPoint;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (publicApi.matches(request)
                && SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken jwt
                && Subjects.isService(jwt.getToken().getSubject())) {
            SecurityContextHolder.clearContext();
            entryPoint.commence(request, response,
                    new InsufficientAuthenticationException("Service token on a public endpoint"));
            return;
        }
        chain.doFilter(request, response);
    }
}
