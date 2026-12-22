package com.tomatolive.common;

import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.core.jackson.ModelResolver;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import org.springdoc.core.customizers.GlobalOpenApiCustomizer;
import org.springdoc.core.providers.ObjectMapperProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.PropertyNamingStrategies;

@Configuration
@OpenAPIDefinition(
        info = @Info(title = "Tomato Live", version = "1",
                description = "Order dispatch and live tracking. Get a token from /api/auth/login, then use Authorize."),
        security = @SecurityRequirement(name = "bearer"))
@SecurityScheme(name = "bearer", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
class OpenApiConfig implements WebMvcConfigurer {

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addRedirectViewController("/", "/docs");
    }

    @Bean
    ModelResolver snakeCaseSchemas(ObjectMapperProvider mappers) {
        return new ModelResolver(mappers.jsonMapper().rebuild()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE).build());
    }

    @Bean
    GlobalOpenApiCustomizer documentErrors(ObjectMapperProvider mappers) {
        return api -> {
            var error = ModelConverters.getInstance(mappers.isOpenapi31())
                    .resolveAsResolvedSchema(new AnnotatedType(ErrorResponse.class).resolveAsRef(true));
            error.referencedSchemas.forEach(api.getComponents()::addSchemas);
            var response = new ApiResponse().description("Any error: 400, 401, 403, 404, 409 ...")
                    .content(new Content().addMediaType("application/json",
                            new MediaType().schema(new Schema<>().$ref("ErrorResponse"))));
            api.getPaths().values().stream().flatMap(path -> path.readOperations().stream())
                    .forEach(operation -> operation.getResponses().addApiResponse("default", response));
        };
    }
}
