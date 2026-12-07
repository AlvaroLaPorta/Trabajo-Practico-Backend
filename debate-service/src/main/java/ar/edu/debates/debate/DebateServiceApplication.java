package ar.edu.debates.debate;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;
import ar.edu.debates.common.security.CorrelationIdConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication(scanBasePackages = "ar.edu.debates.debate")
@Import(CorrelationIdConfiguration.class)
@EntityScan("ar.edu.debates.debate.feature")
@EnableJpaRepositories("ar.edu.debates.debate.feature")
public class DebateServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(DebateServiceApplication.class, args);
    }
}
