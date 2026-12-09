package com.jam2in.session.data.arcus.config.annotation.auto;

import com.jam2in.session.data.arcus.ArcusIndexedSessionRepository;
import com.jam2in.session.data.arcus.ArcusSessionRepository;
import com.jam2in.session.data.arcus.config.auto.ArcusClientPoolAutoConfiguration;
import com.jam2in.session.data.arcus.config.auto.ArcusSessionAutoConfiguration;
import net.spy.memcached.ArcusClient;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.ConnectionFactoryBuilder;
import net.spy.memcached.transcoders.SerializingTranscoder;
import org.junit.ClassRule;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.session.SessionAutoConfiguration;
import org.springframework.boot.autoconfigure.web.ServerProperties;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.assertj.AssertableWebApplicationContext;
import org.springframework.boot.test.context.runner.ContextConsumer;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.FlushMode;
import org.springframework.session.SaveMode;
import org.springframework.session.SessionRepository;
import org.springframework.session.config.SessionRepositoryCustomizer;
import org.springframework.session.data.redis.RedisSessionRepository;
import org.springframework.session.web.http.SessionRepositoryFilter;
import org.testcontainers.containers.ComposeContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.File;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class ArcusSessionAutoConfigurationTests {

	private static final File file = new File("src/integration-test/resources/docker-compose.yml");

	@Container
	@ClassRule
	public static final ComposeContainer container = new ComposeContainer(file)
			.withExposedService("cache1", 11211, Wait.forListeningPort().withStartupTimeout(Duration.ofMinutes(3)))
			.withExposedService("cache2", 11212, Wait.forListeningPort().withStartupTimeout(Duration.ofMinutes(3)))
			.withExposedService("cache3", 11213, Wait.forListeningPort().withStartupTimeout(Duration.ofMinutes(3)))
			.withLocalCompose(true)
			.withBuild(true)
			.withStartupTimeout(Duration.ofMinutes(5));

	protected final WebApplicationContextRunner contextRunner = new WebApplicationContextRunner()
			.withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class, ArcusSessionAutoConfiguration.class,
					ArcusClientPoolAutoConfiguration.class));

	@Test
	void defaultConfig() {
		this.contextRunner
				.withUserConfiguration(ArcusConfiguration.class)
				.run(validateSpringSessionUsesDefaultArcus("spring_session", FlushMode.ON_SAVE,
						SaveMode.ON_SET_ATTRIBUTE));
	}

	@Test
	void ArcusTakesPrecedenceMultipleImplementations() {
		this.contextRunner
				.withUserConfiguration(ArcusConfiguration.class)
				.withClassLoader(new FilteredClassLoader(RedisSessionRepository.class))
				.run(validateSpringSessionUsesDefaultArcus("spring_session", FlushMode.ON_SAVE,
						SaveMode.ON_SET_ATTRIBUTE));
	}

	@Test
	void defaultConfigWithCustomTimeout() {
		this.contextRunner
				.withPropertyValues("spring.session.timeout=1m")
				.withUserConfiguration(ArcusConfiguration.class)
				.run((context) -> {
					ArcusSessionRepository repository = validateSessionRepository(context, ArcusSessionRepository.class);
					assertThat(repository).hasFieldOrPropertyWithValue("defaultMaxInactiveInterval", Duration.ofMinutes(1));
				});
	}

	@Test
	void defaultArcusSessionStoreWithCustomizations() {
		this.contextRunner
				.withPropertyValues("spring.session.arcus.prefix=foo", "spring.session.arcus.flush-mode=immediate",
						"spring.session.arcus.save-mode=on-get-attribute")
				.withUserConfiguration(ArcusConfiguration.class)
				.run(validateSpringSessionUsesDefaultArcus("foo", FlushMode.IMMEDIATE, SaveMode.ON_GET_ATTRIBUTE));
	}

	@Test
	void indexedArcusSessionDefaultConfig() {
		this.contextRunner
				.withPropertyValues("spring.session.arcus.repository-type=indexed")
				.withUserConfiguration(ArcusConfiguration.class)
				.run(validateSpringSessionUsesIndexedArcus("spring_session", FlushMode.ON_SAVE, SaveMode.ON_SET_ATTRIBUTE));
	}

	@Test
	void indexedArcusSessionStoreWithCustomizations() {
		this.contextRunner
				.withPropertyValues("spring.session.arcus.repository-type=indexed", "spring.session.arcus.prefix=foo",
						"spring.session.arcus.flush-mode=immediate", "spring.session.arcus.save-mode=on-get-attribute")
				.withUserConfiguration(ArcusConfiguration.class)
				.run(validateSpringSessionUsesIndexedArcus("foo", FlushMode.IMMEDIATE, SaveMode.ON_GET_ATTRIBUTE));
	}

	@Test
	void whenTheUserDefinesTheirOwnSessionRepositoryCustomizerThenDefaultConfigurationIsOverwritten() {
		this.contextRunner
				.withUserConfiguration(CustomizerConfiguration.class, ArcusConfiguration.class)
				.withPropertyValues("spring.session.arcus.flush-mode=immediate")
				.run((context) -> {
					ArcusSessionRepository repository = validateSessionRepository(context, ArcusSessionRepository.class);
					assertThat(repository).hasFieldOrPropertyWithValue("flushMode", FlushMode.ON_SAVE);
				});
	}

	@Test
	void whenIndexedAndTheUserDefinesTheirOwnSessionRepositoryCustomizerThenDefaultConfigurationIsOverwritten() {
		this.contextRunner
				.withUserConfiguration(IndexedCustomizerConfiguration.class, ArcusConfiguration.class)
				.withPropertyValues("spring.session.arcus.repository-type=indexed",
						"spring.session.arcus.flush-mode=immediate")
				.run((context) -> {
					ArcusIndexedSessionRepository repository = validateSessionRepository(context,
							ArcusIndexedSessionRepository.class);
					assertThat(repository).hasFieldOrPropertyWithValue("flushMode", FlushMode.ON_SAVE);
				});
	}

	@Test
	void arcusClientPoolIsCreatedFromProperties() {
		this.contextRunner
				.withPropertyValues("spring.session.arcus.address=127.0.0.1:2181",
						"spring.session.arcus.service-code=test", "spring.session.arcus.pool-size=2")
				.run((context) -> {
					validateSessionRepository(context, ArcusSessionRepository.class);
					assertThat(context).hasSingleBean(ArcusClientPool.class);
					assertThat(context.getBean(ArcusClientPool.class).getCollectionTranscoder()
							.isForceSerializeForCollection()).isTrue();
				});
	}

	@Test
	void userDefinedArcusClientPoolTakesPrecedenceOverProperties() {
		this.contextRunner
				.withPropertyValues("spring.session.arcus.service-code=test")
				.withUserConfiguration(ArcusConfiguration.class)
				.run((context) -> {
					validateSessionRepository(context, ArcusSessionRepository.class);
					assertThat(context.getBeansOfType(ArcusClientPool.class)).containsOnlyKeys("userArcusClientPool");
				});
	}

	private ContextConsumer<AssertableWebApplicationContext> validateSpringSessionUsesDefaultArcus(String prefix,
																								   FlushMode flushMode, SaveMode saveMode) {
		return (context) -> {
			ArcusSessionRepository repository = validateSessionRepository(context, ArcusSessionRepository.class);
			assertThat(repository).hasFieldOrPropertyWithValue("defaultMaxInactiveInterval",
					new ServerProperties().getServlet().getSession().getTimeout());
			assertThat(repository).hasFieldOrPropertyWithValue("prefix", prefix);
			assertThat(repository).hasFieldOrPropertyWithValue("flushMode", flushMode);
			assertThat(repository).hasFieldOrPropertyWithValue("saveMode", saveMode);
		};
	}

	private ContextConsumer<AssertableWebApplicationContext> validateSpringSessionUsesIndexedArcus(String prefix,
																								   FlushMode flushMode,
																								   SaveMode saveMode) {
		return context -> {
			ArcusIndexedSessionRepository repository = validateSessionRepository(context,
					ArcusIndexedSessionRepository.class);
			assertThat(repository).hasFieldOrPropertyWithValue("defaultMaxInactiveInterval",
					new ServerProperties().getServlet().getSession().getTimeout());
			assertThat(repository).hasFieldOrPropertyWithValue("prefix", prefix);
			assertThat(repository).hasFieldOrPropertyWithValue("flushMode", flushMode);
			assertThat(repository).hasFieldOrPropertyWithValue("saveMode", saveMode);
		};
	}

	@Configuration(proxyBeanMethods = false)
	static class CustomizerConfiguration {

		@Bean
		SessionRepositoryCustomizer<ArcusSessionRepository> sessionRepositoryCustomizer() {
			return (repository) -> repository.setFlushMode(FlushMode.ON_SAVE);
		}

	}

	@Configuration(proxyBeanMethods = false)
	static class IndexedCustomizerConfiguration {

		@Bean
		SessionRepositoryCustomizer<ArcusIndexedSessionRepository> sessionRepositoryCustomizer() {
			return (repository) -> repository.setFlushMode(FlushMode.ON_SAVE);
		}

	}

	@Configuration(proxyBeanMethods = false)
	static class ArcusConfiguration {

		@Bean
		ArcusClientPool userArcusClientPool() {
			ConnectionFactoryBuilder cfb = new ConnectionFactoryBuilder();
			cfb.setCollectionTranscoder(SerializingTranscoder.forCollection().forceJDKSerializationForCollection().build());
			return ArcusClient.createArcusClientPool("test", cfb, 4);
		}

	}

	protected <T extends SessionRepository<?>> T validateSessionRepository(AssertableWebApplicationContext context,
																		   Class<T> type) {
		assertThat(context).hasSingleBean(SessionRepositoryFilter.class);
		assertThat(context).hasSingleBean(SessionRepository.class);
		SessionRepository<?> repository = context.getBean(SessionRepository.class);
		assertThat(repository).as("Wrong session repository type").isInstanceOf(type);
		return type.cast(repository);
	}

}
