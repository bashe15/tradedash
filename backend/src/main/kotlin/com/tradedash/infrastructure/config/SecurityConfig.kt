package com.tradedash.infrastructure.config

import com.tradedash.application.port.outbound.BrokerCredentialsRepositoryPort
import com.tradedash.application.port.outbound.PasswordHasherPort
import com.tradedash.infrastructure.adapter.outbound.persistence.R2dbcBrokerCredentialsRepository
import com.tradedash.infrastructure.security.BCryptPasswordHasher
import com.tradedash.infrastructure.security.SecretCipher
import com.tradedash.infrastructure.security.SecurityProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.r2dbc.core.DatabaseClient

/** The app refuses to start without a valid CREDENTIALS_ENCRYPTION_KEY. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SecurityProperties::class)
class SecurityConfig {

    @Bean
    fun secretCipher(props: SecurityProperties): SecretCipher = SecretCipher(props.credentialsKey)

    @Bean
    fun passwordHasher(): PasswordHasherPort = BCryptPasswordHasher()

    @Bean
    fun brokerCredentialsRepository(db: DatabaseClient, cipher: SecretCipher): BrokerCredentialsRepositoryPort =
        R2dbcBrokerCredentialsRepository(db, cipher)
}
