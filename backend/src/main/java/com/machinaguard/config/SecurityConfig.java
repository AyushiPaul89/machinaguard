package com.machinaguard.config;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import com.machinaguard.iam.security.JwtAuthenticationFilter;

/**
 * Authentication and authorization.
 *
 * <p>Deny by default: anything not explicitly permitted requires an
 * authenticated caller. Role checks live on service methods via
 * {@code @PreAuthorize} rather than in URL patterns, because a URL pattern is
 * easy to bypass by adding a new endpoint and forgetting the matcher, while a
 * method annotation travels with the method.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtFilter;

    @Value("${machinaguard.cors.allowed-origins:http://localhost:5173}")
    private List<String> allowedOrigins;

    public SecurityConfig(JwtAuthenticationFilter jwtFilter) {
        this.jwtFilter = jwtFilter;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        return http
                // CSRF is not applicable: authentication is a bearer token in a
                // header, which a cross-site form post cannot set. Revisit if
                // refresh tokens ever move into cookies.
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(
                        auth ->
                                auth.requestMatchers("/actuator/health", "/actuator/info")
                                        .permitAll()
                                        .requestMatchers(
                                                "/v3/api-docs/**",
                                                "/swagger-ui/**",
                                                "/swagger-ui.html")
                                        .permitAll()
                                        .requestMatchers(
                                                HttpMethod.POST,
                                                "/api/v1/auth/login",
                                                "/api/v1/auth/refresh")
                                        .permitAll()
                                        .anyRequest()
                                        .authenticated())
                .exceptionHandling(
                        handling ->
                                handling
                                        // 401 when unauthenticated, 403 when
                                        // authenticated but not permitted. Spring's
                                        // default returns 403 for both, which is
                                        // confusing for a client deciding whether
                                        // to refresh its token.
                                        .authenticationEntryPoint(
                                                (request, response, ex) ->
                                                        writeProblem(
                                                                response,
                                                                401,
                                                                "UNAUTHENTICATED",
                                                                "Authentication is required"))
                                        .accessDeniedHandler(
                                                (request, response, ex) ->
                                                        writeProblem(
                                                                response,
                                                                403,
                                                                "FORBIDDEN",
                                                                "Your role does not permit this action")))
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    private static void writeProblem(
            jakarta.servlet.http.HttpServletResponse response,
            int status,
            String code,
            String detail)
            throws java.io.IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter()
                .write(
                        """
                        {"status":%d,"code":"%s","detail":"%s"}"""
                                .formatted(status, code, detail));
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(allowedOrigins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }

    /**
     * BCrypt at strength 12. The default of 10 is dated for current hardware;
     * 12 costs roughly 250ms per hash, which is tolerable for login and
     * expensive for an attacker working through a leaked table.
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }
}
