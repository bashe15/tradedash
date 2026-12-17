package com.tradedash

import com.tradedash.infrastructure.config.AppConfig
import com.tradedash.infrastructure.config.configureApplication
import io.ktor.server.config.ApplicationConfig
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty

fun main() {
    val config = AppConfig.from(ApplicationConfig("application.yaml"))
    embeddedServer(Netty, port = config.port, host = "0.0.0.0") {
        configureApplication(config)
    }.start(wait = true)
}
