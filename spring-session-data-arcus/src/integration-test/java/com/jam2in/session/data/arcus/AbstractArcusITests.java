package com.jam2in.session.data.arcus;

import net.spy.memcached.ArcusClient;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.ConnectionFactoryBuilder;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.DockerComposeContainer;
import org.testcontainers.containers.wait.strategy.Wait;

import java.io.File;
import java.time.Duration;

public abstract class AbstractArcusITests {

	protected static class BaseConfig {
		@Bean
		DockerComposeContainer dockerComposeContainer() {
			DockerComposeContainer arcusContainer = new DockerComposeContainer(new File("src/integration-test/resources/docker-compose.yml"))
					.withExposedService("zoo1", 2181, Wait.forListeningPort().withStartupTimeout(Duration.ofSeconds(30)))
					.withExposedService("cache1", 11211, Wait.forListeningPort().withStartupTimeout(Duration.ofSeconds(30)));
			arcusContainer.start();
			return arcusContainer;
		}

		@Bean
		ArcusClientPool arcusClientPool(DockerComposeContainer dockerComposeContainer) {
			return ArcusClient.createArcusClientPool("test", new ConnectionFactoryBuilder(), 4);
		}
	}

}
