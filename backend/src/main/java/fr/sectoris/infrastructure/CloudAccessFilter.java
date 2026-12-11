package fr.sectoris.infrastructure;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** A shared private workspace served behind the hosting provider's HTTPS endpoint. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@ConditionalOnProperty(name="sectoris.cloud", havingValue="true")
public class CloudAccessFilter extends OncePerRequestFilter {
    private final byte[] authorization;

    public CloudAccessFilter(@Value("${SECTORIS_ACCESS_PASSWORD:}") String password,
                             @Value("${SECTORIS_DB_URL:}") String databaseUrl,
                             @Value("${SECTORIS_DB_USER:}") String databaseUser,
                             @Value("${SECTORIS_DB_PASSWORD:}") String databasePassword) {
        if (password.isBlank() || password.length() < 20) {
            throw new IllegalStateException("SECTORIS_ACCESS_PASSWORD doit contenir au moins 20 caractères.");
        }
        if (databaseUrl.isBlank() || databaseUser.isBlank() || databasePassword.isBlank()) {
            throw new IllegalStateException("La connexion à la base est obligatoire en hébergement cloud.");
        }
        String credentials = Base64.getEncoder().encodeToString(("sectoris:" + password).getBytes(StandardCharsets.UTF_8));
        authorization = ("Basic " + credentials).getBytes(StandardCharsets.US_ASCII);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String method = request.getMethod();
        boolean read = method.equals("GET") || method.equals("HEAD");
        response.setHeader("Cache-Control", "private, no-store");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Referrer-Policy", "no-referrer");
        if (read && request.getRequestURI().equals("/api/health")) {
            chain.doFilter(request, response);
            return;
        }
        String header = request.getHeader("Authorization");
        if (header == null || !MessageDigest.isEqual(authorization, header.getBytes(StandardCharsets.US_ASCII))) {
            response.setHeader("WWW-Authenticate", "Basic realm=\"Sectoris\", charset=\"UTF-8\"");
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        // Same-origin fetch can set this header. A cross-origin form cannot.
        if (!read && !"1".equals(request.getHeader("X-Sectoris-Request"))) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        chain.doFilter(request, response);
    }
}
