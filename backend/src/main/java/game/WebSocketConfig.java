package game;

import org.apache.tomcat.websocket.server.WsSci;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Tomcat brings WebSockets with it, but an embedded one has to be told to use them. This needs no other library. */
@Configuration
class WebSocketConfig {

	@Bean
	WebServerFactoryCustomizer<TomcatServletWebServerFactory> webSockets() {
		return server -> server.addContextCustomizers(context -> context.addServletContainerInitializer(new WsSci(), null));
	}
}
