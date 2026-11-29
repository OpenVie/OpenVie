// Copyright 2026 LinkedNodeDigital
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package com.openvie.api.bootstrap.config;

import com.openvie.api.auth.filter.JwtAuthFilter;
import com.openvie.api.common.config.CorsProperties;
import com.openvie.api.common.filter.ConsumerRateLimitFilter;
import com.openvie.api.common.filter.PublicRateLimitFilter;
import com.openvie.api.common.security.AppUserDetailsService;
import lombok.RequiredArgsConstructor;
import jakarta.servlet.DispatcherType;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import static org.springframework.security.config.http.SessionCreationPolicy.STATELESS;

import java.util.List;
import java.util.regex.Pattern;

// Self-hosted boundary: only auth, OpenAPI and health/info are public.
// Everything else requires an authenticated tenant-scoped principal.
@Configuration
@EnableConfigurationProperties(CorsProperties.class)
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {
    private static final Pattern CHAT_MESSAGE_STREAM_PATH =
            Pattern.compile("/api/v1/chat/sessions/[^/]+/messages");

    // Cookie-authenticated state changes still need a CSRF token. Bearer
    // requests and the pre-session auth endpoints are exempt because they do
    // not authenticate with an ambient cookie.
    private static final RequestMatcher CSRF_EXEMPT_REQUESTS = request -> {
        String authorization = request.getHeader("Authorization");
        if (authorization != null && authorization.startsWith("Bearer ")) {
            return true;
        }
        String path = request.getServletPath();
        return path.equals("/api/v1/auth/login")
                || path.equals("/api/v1/auth/register")
                || path.equals("/api/v1/auth/sso/exchange")
                || path.equals("/api/v1/auth/invitations/accept")
                || path.startsWith("/api/v1/setup");
    };

    private final JwtAuthFilter jwtAuthFilter;                  // auth module
    private final PublicRateLimitFilter publicRateLimitFilter;
    private final ConsumerRateLimitFilter consumerRateLimitFilter;
    private final AppUserDetailsService userDetailsService;     // common interface
    private final CorsProperties corsProperties;

    private static final String[] PUBLIC_ENDPOINTS = {
            // Login is password-only; email is optional, so no 2FA routes remain.
            "/api/v1/auth/login",
            "/api/v1/auth/csrf",
            "/api/v1/auth/refresh",
            "/api/v1/auth/logout",
            "/api/v1/auth/sso/exchange",
            "/api/v1/auth/workspaces/switch",
            "/api/v1/auth/registration-status",
            "/api/v1/auth/register",
            "/api/v1/auth/invitations/validate",
            "/api/v1/auth/invitations/accept",
            // One-time claim: the service refuses every call once an account
            // exists, so the route table does not have to close itself.
            "/api/v1/setup",
            "/api/v1/setup/status",
            "/v3/api-docs/**",
            "/swagger-ui/**",
            "/swagger-ui.html",
            "/swagger-resources/**",
            "/webjars/**",
            "/actuator/health",
            "/actuator/health/**",
            "/actuator/info",
            "/logo.png"
    };

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            AuthenticationProvider authenticationProvider
    ) throws Exception {
        http
            .csrf(csrf -> csrf
                .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                .csrfTokenRequestHandler(csrfTokenRequestHandler())
                .ignoringRequestMatchers(CSRF_EXEMPT_REQUESTS)
            )
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .headers(headers -> headers.frameOptions(frame -> frame.disable()))
            .authorizeHttpRequests(request -> request
                .requestMatchers(servletRequest ->
                        servletRequest.getDispatcherType() == DispatcherType.ASYNC
                                && "POST".equals(servletRequest.getMethod())
                                && CHAT_MESSAGE_STREAM_PATH.matcher(servletRequest.getServletPath())
                                .matches()).permitAll()
                .requestMatchers(PUBLIC_ENDPOINTS).permitAll()
                .anyRequest().authenticated()
            )
            .sessionManagement(manager -> manager
                .sessionCreationPolicy(STATELESS)
            )
            .authenticationProvider(authenticationProvider)
            .addFilterBefore(publicRateLimitFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class)
            // Authenticated traffic is metered per tenant+user after the
            // principal attributes exist; SSE async dispatches re-enter here
            // and are skipped (only initial requests carry attributes).
            .addFilterAfter(consumerRateLimitFilter, JwtAuthFilter.class);

        return http.build();
    }

    private static CsrfTokenRequestAttributeHandler csrfTokenRequestHandler() {
        CsrfTokenRequestAttributeHandler handler = new CsrfTokenRequestAttributeHandler();
        handler.setCsrfRequestAttributeName("_csrf");
        return handler;
    }

    @Bean
    public AuthenticationProvider authenticationProvider(PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager(
            AuthenticationConfiguration config
    ) throws Exception {
        return config.getAuthenticationManager();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();

        if (!corsProperties.getAllowedOriginPatterns().isEmpty()) {
            config.setAllowedOriginPatterns(corsProperties.getAllowedOriginPatterns());
        } else {
            // Empty means no browser origin is allowed: same-origin/APISIX only.
            config.setAllowedOrigins(corsProperties.getAllowedOrigins());
        }

        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setExposedHeaders(List.of("X-Total-Count", "X-Next-Cursor"));
        config.setAllowCredentials(true); // required for HttpOnly cookies

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
