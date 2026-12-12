package app.gettruffle.global.config

import org.springframework.context.annotation.Configuration
import org.springframework.core.convert.converter.Converter
import org.springframework.core.convert.converter.ConverterFactory
import org.springframework.format.FormatterRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

@Configuration(proxyBeanMethods = false)
class WebConfig : WebMvcConfigurer {
    override fun addFormatters(registry: FormatterRegistry) {
        registry.addConverterFactory(LowercaseEnumConverterFactory())
    }
}

// Query parameters use the same lowercase enum values as JSON (`?verdict=needs_check`).
class LowercaseEnumConverterFactory : ConverterFactory<String, Enum<*>> {
    override fun <T : Enum<*>> getConverter(targetType: Class<T>): Converter<String, T> =
        Converter { source ->
            targetType.enumConstants.firstOrNull { it.name.lowercase() == source }
                ?: throw IllegalArgumentException("Unknown value for ${targetType.simpleName}")
        }
}
