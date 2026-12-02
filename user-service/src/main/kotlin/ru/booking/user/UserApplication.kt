package ru.booking.user

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.InitializingBean
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization
import org.springframework.context.annotation.Bean
import kotlin.system.exitProcess

@SpringBootApplication
@EnableConfigurationProperties(UserSettings::class)
class UserApplication {
    private val log = LoggerFactory.getLogger(javaClass)

    @Bean
    @DependsOnDatabaseInitialization
    fun bootstrapAdmin(
        users: UserService,
        settings: UserSettings,
    ) = InitializingBean {
        val bootstrap = settings.bootstrap
        if (bootstrap.rotateAdminKey) {
            if (users.rotateAdminKey(bootstrap.email, bootstrap.apiKey)) log.info("Administrator key rotated")
            return@InitializingBean
        }
        when (users.bootstrapAdmin(bootstrap.name, bootstrap.email, bootstrap.apiKey)) {
            BootstrapResult.CREATED -> log.info("First administrator created")
            BootstrapResult.EXISTING -> Unit
            BootstrapResult.MISSING_KEY -> log.warn("No administrator exists. Set USER_ADMIN_API_KEY to bootstrap the first administrator")
            BootstrapResult.EMAIL_IN_USE ->
                log.warn(
                    "The bootstrap email belongs to an existing profile. Configure a different USER_ADMIN_EMAIL",
                )
        }
    }
}

fun main(args: Array<String>) {
    if (args.contentEquals(arrayOf("--health-check"))) {
        exitProcess(if (checkUserReadiness()) 0 else 1)
    }
    val context =
        SpringApplicationBuilder(UserApplication::class.java)
            .properties("spring.config.name=user-application")
            .run(*args)
    context.getBean(UserGrpcServer::class.java).awaitTermination()
}
