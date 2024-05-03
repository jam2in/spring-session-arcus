package com.jam2in.session.data.arcus.config.annotation.auto;

import com.jam2in.session.data.arcus.ArcusIndexedSessionRepository;
import com.jam2in.session.data.arcus.ArcusSessionRepository;
import com.jam2in.session.data.arcus.config.auto.ArcusSessionAutoConfiguration;
import net.spy.memcached.ArcusClient;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.ConnectionFactoryBuilder;
import org.junit.ClassRule;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.session.SessionAutoConfiguration;
import org.springframework.boot.autoconfigure.web.ServerProperties;
import org.springframework.boot.context.properties.source.InvalidConfigurationPropertyValueException;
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
import org.springframework.session.data.redis.RedisIndexedSessionRepository;
import org.springframework.session.data.redis.RedisSessionRepository;
import org.springframework.session.web.http.SessionRepositoryFilter;
import org.testcontainers.containers.DockerComposeContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.File;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class ArcusSessionAutoConfigurationTests {

	@Container
	@ClassRule
	public static DockerComposeContainer container =
			new DockerComposeContainer(new File("src/test/resources/docker-compose.yml"))
					.withExposedService("zoo1", 2181, Wait.forListeningPort().withStartupTimeout(Duration.ofSeconds(30)))
					.withExposedService("cache1", 11211, Wait.forListeningPort().withStartupTimeout(Duration.ofSeconds(30)));

	protected final WebApplicationContextRunner contextRunner = new WebApplicationContextRunner()
			.withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class, ArcusSessionAutoConfiguration.class));

	@Test
	void defaultConfig() {
		this.contextRunner
				.withUserConfiguration(ArcusConfiguration.class)
				.run(validateSpringSessionUsesDefaultArcus("spring_session", FlushMode.ON_SAVE,
						SaveMode.ON_SET_ATTRIBUTE));
	}

	@Test
	void invalidConfigurationPropertyValueWhenDefaultConfigIsUsedWithCustomCronCleanup() {
		this.contextRunner
				.withUserConfiguration(ArcusConfiguration.class)
				.withPropertyValues("spring.session.arcus.cleanup-cron=0 0 * * * *")
				.run((context) -> {
					assertThat(context).hasFailed();
					assertThat(context.getStartupFailure())
							.hasRootCauseExactlyInstanceOf(InvalidConfigurationPropertyValueException.class);
				});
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
				.run(validateSpringSessionUsesIndexedArcus("spring_session", FlushMode.ON_SAVE, SaveMode.ON_SET_ATTRIBUTE,
						"0 * * * * *"));
	}

	@Test
	void indexedArcusSessionStoreWithCustomizations() {
		this.contextRunner
				.withPropertyValues("spring.session.arcus.repository-type=indexed", "spring.session.arcus.prefix=foo",
						"spring.session.arcus.flush-mode=immediate", "spring.session.arcus.save-mode=on-get-attribute",
						"spring.session.arcus.cleanup-cron=0 0 12 * * *")
				.withUserConfiguration(ArcusConfiguration.class)
				.run(validateSpringSessionUsesIndexedArcus("foo", FlushMode.IMMEDIATE, SaveMode.ON_GET_ATTRIBUTE,
						"0 0 12 * * *"));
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
																								   FlushMode flushMode, SaveMode saveMode, String cleanupCron) {
		return (context) -> {
			ArcusIndexedSessionRepository repository = validateSessionRepository(context,
					ArcusIndexedSessionRepository.class);
			assertThat(repository).hasFieldOrPropertyWithValue("defaultMaxInactiveInterval",
					new ServerProperties().getServlet().getSession().getTimeout());
			assertThat(repository).hasFieldOrPropertyWithValue("prefix", prefix);
			assertThat(repository).hasFieldOrPropertyWithValue("flushMode", flushMode);
			assertThat(repository).hasFieldOrPropertyWithValue("saveMode", saveMode);
			assertThat(repository).hasFieldOrPropertyWithValue("cleanupCron", cleanupCron);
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
		ArcusClientPool arcusClientPool() {
			return ArcusClient.createArcusClientPool("test", new ConnectionFactoryBuilder(), 4);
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
