package com.machinaguard.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;

/**
 * OpenAPI description of the API.
 *
 * <p>Not documentation for its own sake: {@code openapi-typescript} generates
 * the frontend's request and response types from the exported spec, so a
 * backend change that breaks the contract becomes a frontend compile error
 * rather than a runtime surprise.
 */
@Configuration
public class OpenApiConfig {

    private static final String BEARER = "bearerAuth";

    @Bean
    public OpenAPI machinaGuardOpenApi() {
        return new OpenAPI()
                .info(
                        new Info()
                                .title("MachinaGuard API")
                                .version("0.1.0")
                                .description(
                                        "Predictive maintenance and machine health monitoring. "
                                                + "All endpoints are scoped to the caller's organization.")
                                .license(new License().name("MIT")))
                .components(
                        new Components()
                                .addSecuritySchemes(
                                        BEARER,
                                        new SecurityScheme()
                                                .type(SecurityScheme.Type.HTTP)
                                                .scheme("bearer")
                                                .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }
}
