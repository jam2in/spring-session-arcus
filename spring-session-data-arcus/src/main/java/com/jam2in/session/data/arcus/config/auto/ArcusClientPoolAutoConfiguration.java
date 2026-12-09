package com.jam2in.session.data.arcus.config.auto;

import net.spy.memcached.ArcusClient;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.ConnectionFactoryBuilder;
import net.spy.memcached.transcoders.SerializingTranscoder;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Creates an {@link ArcusClientPool} from {@code spring.session.arcus} properties
 * when {@code spring.session.arcus.service-code} is set and no {@link ArcusClientPool} bean is registered.
 */
@AutoConfiguration(before = ArcusSessionAutoConfiguration.class)
@ConditionalOnMissingBean(ArcusClientPool.class)
@ConditionalOnProperty(prefix = "spring.session.arcus", name = "service-code")
@EnableConfigurationProperties(ArcusSessionProperties.class)
public class ArcusClientPoolAutoConfiguration {

	@Bean
	ArcusClientPool arcusClientPool(ArcusSessionProperties arcusSessionProperties) {
		ConnectionFactoryBuilder connectionFactoryBuilder = new ConnectionFactoryBuilder();
		connectionFactoryBuilder.setCollectionTranscoder(
				SerializingTranscoder.forCollection().forceJDKSerializationForCollection().build());
		return ArcusClient.createArcusClientPool(arcusSessionProperties.getAddress(),
				arcusSessionProperties.getServiceCode(), connectionFactoryBuilder,
				arcusSessionProperties.getPoolSize());
	}

}
