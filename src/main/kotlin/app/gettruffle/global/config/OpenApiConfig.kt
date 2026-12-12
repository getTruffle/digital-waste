package app.gettruffle.global.config

import app.gettruffle.global.security.SessionCookies
import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.security.SecurityRequirement
import io.swagger.v3.oas.models.security.SecurityScheme
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration(proxyBeanMethods = false)
class OpenApiConfig {
    @Bean
    fun openApi(): OpenAPI =
        OpenAPI()
            .info(Info().title("Truffle API").version("v1"))
            .components(
                Components().addSecuritySchemes(
                    SESSION,
                    SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY)
                        .`in`(SecurityScheme.In.COOKIE)
                        .name(SessionCookies.NAME),
                ),
            ).addSecurityItem(SecurityRequirement().addList(SESSION))

    private companion object {
        const val SESSION = "session"
    }
}
