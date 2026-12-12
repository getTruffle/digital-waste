package app.gettruffle.support

import org.springframework.core.io.FileSystemResource
import org.springframework.core.io.support.PropertiesLoaderUtils
import java.util.Properties

// Reads the git-ignored local env file the way the local profile does, for capture runs only; values are never printed.
object LocalSecrets {
    private const val PATH = "deploy/.env"

    private val values: Properties by lazy { PropertiesLoaderUtils.loadProperties(FileSystemResource(PATH)) }

    fun require(name: String): String =
        values.getProperty(name)?.takeIf { it.isNotBlank() } ?: error("$name is missing from $PATH")
}
