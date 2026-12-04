package eu.ciechanowiec.airness.spring.fixtures;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@Configuration(proxyBeanMethods = false)
@EnableWebMvc
public final class StreamingWeb {

    @Bean
    StreamingEndpoints streamingEndpoints() {
        return new StreamingEndpoints();
    }
}
