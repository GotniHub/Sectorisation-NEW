package fr.sectoris.infrastructure;

import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class WebServerConfiguration {
    @Bean WebServerFactoryCustomizer<TomcatServletWebServerFactory> connectorProtocol() {
        // NIO2 uses asynchronous TCP channels and avoids Windows selector wakeup sockets.
        return factory -> factory.setProtocol("org.apache.coyote.http11.Http11Nio2Protocol");
    }
}
