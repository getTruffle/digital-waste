package app.gettruffle

import org.springframework.boot.fromApplication
import org.springframework.boot.with

fun main(args: Array<String>) {
    fromApplication<TruffleApplication>().with(TestcontainersConfiguration::class).run(*args)
}
