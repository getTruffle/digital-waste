package app.gettruffle.support

import org.springframework.core.io.FileSystemResource
import org.springframework.core.io.support.PropertiesLoaderUtils
import java.io.File
import java.util.Properties

// Reads the git-ignored local env file the way the local profile does, for capture runs only; values are never printed.
// A linked worktree has no copy of the git-ignored file, so it reads the main checkout's.
object LocalSecrets {
    private const val PATH = "deploy/.env"

    private val values: Properties by lazy { PropertiesLoaderUtils.loadProperties(FileSystemResource(file())) }

    private fun file(): File {
        val local = File(PATH)
        val marker = File(".git").takeIf { it.isFile } ?: return local
        // A worktree's .git file reads "gitdir: <main>/.git/worktrees/<name>".
        val main = File(marker.readText().removePrefix("gitdir:").trim()).parentFile?.parentFile?.parentFile
        return main?.resolve(PATH)?.takeIf { it.isFile } ?: local
    }

    fun require(name: String): String =
        values.getProperty(name)?.takeIf { it.isNotBlank() } ?: error("$name is missing from $PATH")
}
