package com.example.aep.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.core.jackson.ModelResolver;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class OpenApiConfig implements WebMvcConfigurer {
    @Bean
    public OpenAPI aepOpenApi() {
        return new OpenAPI().info(new Info().title("AEP evidence chain demo API").version("0.1.0")
                .description("Demo evidence service for agentic checkout (ideation only, not for production). "
                        + "Guard rejections return 409 with an error message. PAP and A2A wrappers are demo extensions, not in AEP v1.0.1."));
    }

    /** Makes the generated schemas follow the app's snake_case Jackson naming. */
    @Bean
    public ModelResolver modelResolver(ObjectMapper objectMapper) { return new ModelResolver(objectMapper); }

    /** Demo only: lets a Swagger UI served from another origin call this API. */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**").allowedOrigins("*").allowedMethods("GET", "POST", "OPTIONS");
    }
}
