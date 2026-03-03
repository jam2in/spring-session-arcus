package com.jam2in.session.data.arcus;

import net.spy.memcached.ArcusClient;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.ConnectionFactoryBuilder;

import net.spy.memcached.transcoders.SerializingTranscoder;
import org.springframework.context.annotation.Bean;

import org.testcontainers.containers.ComposeContainer;
import org.testcontainers.containers.wait.strategy.Wait;

import java.io.File;
import java.time.Duration;

public abstract class AbstractArcusITests {

	protected AbstractArcusITests() {
	}

	protected static class BaseConfig {

		private static final File file = new File("src/integration-test/resources/docker-compose.yml");

		@Bean
		ComposeContainer composeContainer() {
			ComposeContainer arcusContainer = new ComposeContainer(file)
					.withExposedService("cache1", 11211,
							Wait.forListeningPort().withStartupTimeout(Duration.ofMinutes(3)))
					.withExposedService("cache2", 11212,
							Wait.forListeningPort().withStartupTimeout(Duration.ofMinutes(3)))
					.withExposedService("cache3", 11213,
							Wait.forListeningPort().withStartupTimeout(Duration.ofMinutes(3)))
					.withLocalCompose(true) // Use local docker-compose if available
					.withBuild(true)
					.withStartupTimeout(Duration.ofMinutes(5));
			arcusContainer.start();
			return arcusContainer;
		}

		@Bean
		ArcusClientPool arcusClientPool(ComposeContainer composeContainer) {
			ConnectionFactoryBuilder cfb = new ConnectionFactoryBuilder();
			cfb.setCollectionTranscoder(SerializingTranscoder.forCollection().forceJDKSerializationForCollection().build());
			return ArcusClient.createArcusClientPool("localhost:2181", "test", cfb, 4);
		}

	}
}
