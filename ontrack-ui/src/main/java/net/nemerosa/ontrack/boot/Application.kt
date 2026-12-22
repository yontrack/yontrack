package net.nemerosa.ontrack.boot

import org.springframework.boot.SpringApplication
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.ApplicationPidFileWriter
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import java.io.File

@SpringBootApplication(scanBasePackages = ["net.nemerosa.ontrack"])
@EnableWebSecurity
class Application {

    companion object {

        /**
         * Start-up point
         *
         * @param args Arguments passed to the program, they may contain configuration variables.
         */
        @JvmStatic
        fun main(args: Array<String>) {

            // PID file
            val pid = File("ontrack.pid")

            // Runs the application
            val application = SpringApplication(Application::class.java)
            application.addListeners(ApplicationPidFileWriter(pid))
            application.run(*args)
        }
    }

}
