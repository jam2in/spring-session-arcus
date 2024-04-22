package com.jam2in.session.data.arcus.config.annotation.web.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jam2in.session.data.arcus.ArcusIndexedSessionRepository;
import com.jam2in.session.data.arcus.config.annotation.SpringSessionArcusClientPool;
import net.spy.memcached.ArcusClientPool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;
import org.springframework.core.annotation.Order;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.session.FlushMode;
import org.springframework.session.IndexResolver;
import org.springframework.session.SaveMode;
import org.springframework.session.Session;
import org.springframework.session.SessionIdGenerator;
import org.springframework.session.UuidSessionIdGenerator;
import org.springframework.session.config.SessionRepositoryCustomizer;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;

/**
 * Tests for {@link ArcusIndexedHttpSessionConfiguration}.
 */
class ArcusIndexedHttpSessionConfigurationTests {
	private static final int MAX_INACTIVE_INTERVAL_IN_SECONDS = 600;

	private static final String CLEANUP_CRON_EXPRESSION = "0 0 * * * *";

	private AnnotationConfigApplicationContext context;

	private static ArcusClientPool mockArcusClientPool() {
		return mock(ArcusClientPool.class);
	}

	@BeforeEach
	void before() {
		this.context = new AnnotationConfigApplicationContext();
	}

	@AfterEach
	void after() {
		if (this.context != null) {
			this.context.close();
		}
	}

	@Test
	void noArcusClientPoolConfiguration() {
		assertThatExceptionOfType(BeanCreationException.class)
				.isThrownBy(() -> registerAndRefresh(ArcusHttpSessionConfigurationTests.DefaultConfiguration.class))
				.havingRootCause()
				.isInstanceOf(NoSuchBeanDefinitionException.class)
				.withMessageContaining("ArcusClientPool");
	}

	@Test
	void resolveValue() {
		registerAndRefresh(ArcusConfig.class, CustomArcusHttpSessionConfiguration.class);
		ArcusIndexedHttpSessionConfiguration configuration = this.context
				.getBean(ArcusIndexedHttpSessionConfiguration.class);
		assertThat(ReflectionTestUtils.getField(configuration, "prefix")).isEqualTo("myArcusPrefix");
	}

	@Test
	void resolveValueByPlaceholder() {
		this.context
				.setEnvironment(new MockEnvironment().withProperty("session.arcus.prefix", "myArcusPrefix"));
		registerAndRefresh(ArcusConfig.class, PropertySourceConfiguration.class,
				CustomArcusHttpSessionConfiguration2.class);
		ArcusIndexedHttpSessionConfiguration configuration = this.context
				.getBean(ArcusIndexedHttpSessionConfiguration.class);
		assertThat(ReflectionTestUtils.getField(configuration, "prefix")).isEqualTo("myArcusPrefix");
	}

	@Test
	void customCleanupCronAnnotation() {
		registerAndRefresh(ArcusConfig.class, CustomCleanupCronExpressionAnnotationConfiguration.class);

		ArcusIndexedSessionRepository sessionRepository = this.context.getBean(ArcusIndexedSessionRepository.class);
		assertThat(sessionRepository).extracting("cleanupCron").isEqualTo(CLEANUP_CRON_EXPRESSION);
	}

	@Test
	void customCleanupCronSetter() {
		registerAndRefresh(ArcusConfig.class, CustomCleanupCronExpressionSetterConfiguration.class);

		ArcusIndexedSessionRepository sessionRepository = this.context.getBean(ArcusIndexedSessionRepository.class);
		assertThat(sessionRepository).extracting("cleanupCron").isEqualTo(CLEANUP_CRON_EXPRESSION);
	}

	@Test
	void customFlushModeAnnotation() {
		registerAndRefresh(ArcusConfig.class, CustomFlushModeExpressionAnnotationConfiguration.class);
		ArcusIndexedSessionRepository sessionRepository = this.context.getBean(ArcusIndexedSessionRepository.class);
		assertThat(sessionRepository).isNotNull();
		assertThat(ReflectionTestUtils.getField(sessionRepository, "flushMode")).isEqualTo(FlushMode.IMMEDIATE);
	}

	@Test
	void customFlushModeSetter() {
		registerAndRefresh(ArcusConfig.class, CustomFlushModeExpressionSetterConfiguration.class);
		ArcusIndexedSessionRepository sessionRepository = this.context.getBean(ArcusIndexedSessionRepository.class);
		assertThat(sessionRepository).isNotNull();
		assertThat(ReflectionTestUtils.getField(sessionRepository, "flushMode")).isEqualTo(FlushMode.IMMEDIATE);
	}

	@Test
	void customSaveModeAnnotation() {
		registerAndRefresh(ArcusConfig.class, CustomSaveModeExpressionAnnotationConfiguration.class);
		assertThat(this.context.getBean(ArcusIndexedSessionRepository.class)).hasFieldOrPropertyWithValue("saveMode",
				SaveMode.ALWAYS);
	}

	@Test
	void customSaveModeSetter() {
		registerAndRefresh(ArcusConfig.class, CustomSaveModeExpressionSetterConfiguration.class);
		assertThat(this.context.getBean(ArcusIndexedSessionRepository.class)).hasFieldOrPropertyWithValue("saveMode",
				SaveMode.ALWAYS);
	}

	@Test
	void qualifiedArcusClientPoolConfig() {
		registerAndRefresh(ArcusConfig.class, QualifiedArcusClientPoolConfig.class);

		ArcusIndexedSessionRepository repository = this.context.getBean(ArcusIndexedSessionRepository.class);
		ArcusClientPool arcusClientPool = this.context.getBean("qualifiedArcusClientPool",
				ArcusClientPool.class);
		assertThat(repository).isNotNull();
		assertThat(arcusClientPool).isNotNull();
		assertThat(ReflectionTestUtils.getField(repository, "arcusClientPool"))
				.isEqualTo(arcusClientPool);
	}

	@Test
	void primaryArcusClientPoolConfig() {
		registerAndRefresh(ArcusConfig.class, PrimaryArcusClientPoolConfig.class);

		ArcusIndexedSessionRepository repository = this.context.getBean(ArcusIndexedSessionRepository.class);
		ArcusClientPool arcusClientPool = this.context.getBean("primaryArcusClientPool",
				ArcusClientPool.class);
		assertThat(repository).isNotNull();
		assertThat(arcusClientPool).isNotNull();
		assertThat(ReflectionTestUtils.getField(repository, "arcusClientPool"))
				.isEqualTo(arcusClientPool);
	}

	@Test
	void qualifiedAndPrimaryArcusClientPoolConfig() {
		registerAndRefresh(ArcusConfig.class, QualifiedAndPrimaryArcusClientPoolConfig.class);

		ArcusIndexedSessionRepository repository = this.context.getBean(ArcusIndexedSessionRepository.class);
		ArcusClientPool arcusClientPool = this.context.getBean("qualifiedArcusClientPool",
				ArcusClientPool.class);
		assertThat(repository).isNotNull();
		assertThat(arcusClientPool).isNotNull();
		assertThat(ReflectionTestUtils.getField(repository, "arcusClientPool"))
				.isEqualTo(arcusClientPool);
	}

	@Test
	void namedArcusClientPoolConfig() {
		registerAndRefresh(ArcusConfig.class, NamedArcusClientPoolConfig.class);

		ArcusIndexedSessionRepository repository = this.context.getBean(ArcusIndexedSessionRepository.class);
		ArcusClientPool arcusClientPool = this.context.getBean("arcusClientPool",
				ArcusClientPool.class);
		assertThat(repository).isNotNull();
		assertThat(arcusClientPool).isNotNull();
		assertThat(ReflectionTestUtils.getField(repository, "arcusClientPool"))
				.isEqualTo(arcusClientPool);
	}

	@Test
	void multipleArcusClientPoolConfig() {
		assertThatExceptionOfType(BeanCreationException.class)
				.isThrownBy(() -> registerAndRefresh(ArcusConfig.class, MultipleArcusClientPoolConfig.class))
				.havingRootCause()
				.withMessageContaining("expected single matching bean but found 2");
	}

	@Test
	void customIndexResolverConfiguration() {
		registerAndRefresh(ArcusConfig.class, CustomIndexResolverConfiguration.class);
		ArcusIndexedSessionRepository repository = this.context.getBean(ArcusIndexedSessionRepository.class);
		@SuppressWarnings("unchecked")
		IndexResolver<Session> indexResolver = this.context.getBean(IndexResolver.class);
		assertThat(repository).isNotNull();
		assertThat(indexResolver).isNotNull();
		assertThat(repository).hasFieldOrPropertyWithValue("indexResolver", indexResolver);
	}

	@Test
	void sessionRepositoryCustomizer() {
		registerAndRefresh(ArcusConfig.class, SessionRepositoryCustomizerConfiguration.class);
		ArcusIndexedSessionRepository sessionRepository = this.context.getBean(ArcusIndexedSessionRepository.class);
		assertThat(sessionRepository).extracting("defaultMaxInactiveInterval")
				.isEqualTo(Duration.ofSeconds(MAX_INACTIVE_INTERVAL_IN_SECONDS));
	}

	@Test
	void importConfigAndCustomize() {
		registerAndRefresh(ArcusConfig.class, ImportConfigAndCustomizeConfiguration.class);
		ArcusIndexedSessionRepository sessionRepository = this.context.getBean(ArcusIndexedSessionRepository.class);
		assertThat(sessionRepository).extracting("defaultMaxInactiveInterval").isEqualTo(Duration.ZERO);
	}

	@Test
	void registerWhenSessionIdGeneratorBeanThenUses() {
		registerAndRefresh(ArcusConfig.class, SessionIdGeneratorConfiguration.class);
		ArcusIndexedSessionRepository sessionRepository = this.context.getBean(ArcusIndexedSessionRepository.class);
		assertThat(sessionRepository).extracting("sessionIdGenerator").isInstanceOf(TestSessionIdGenerator.class);
	}

	@Test
	void registerWhenNoSessionIdGeneratorBeanThenDefault() {
		registerAndRefresh(ArcusConfig.class, DefaultConfiguration.class);
		ArcusIndexedSessionRepository sessionRepository = this.context.getBean(ArcusIndexedSessionRepository.class);
		assertThat(sessionRepository).extracting("sessionIdGenerator").isInstanceOf(UuidSessionIdGenerator.class);
	}

	private void registerAndRefresh(Class<?>... annotatedClasses) {
		this.context.register(annotatedClasses);
		this.context.refresh();
	}

	@Configuration
	static class PropertySourceConfiguration {

		@Bean
		PropertySourcesPlaceholderConfigurer propertySourcesPlaceholderConfigurer() {
			return new PropertySourcesPlaceholderConfigurer();
		}

	}

	@Configuration
	static class ArcusConfig {

		@Bean
		ArcusClientPool defaultArcusClientPool() {
			return mock(ArcusClientPool.class);
		}

		@Bean
		ObjectMapper objectMapper() {
			return mock(ObjectMapper.class);
		}

	}

	@Configuration(proxyBeanMethods = false)
	@EnableArcusIndexedHttpSession(cleanupCron = CLEANUP_CRON_EXPRESSION)
	static class CustomCleanupCronExpressionAnnotationConfiguration {


	}

	@Configuration
	static class CustomCleanupCronExpressionSetterConfiguration extends ArcusIndexedHttpSessionConfiguration {

		CustomCleanupCronExpressionSetterConfiguration() {
			setCleanupCron(CLEANUP_CRON_EXPRESSION);
		}


	}

	@Configuration(proxyBeanMethods = false)
	@EnableArcusIndexedHttpSession(flushMode = FlushMode.IMMEDIATE)
	static class CustomFlushModeExpressionAnnotationConfiguration {


	}

	@Configuration
	static class CustomFlushModeExpressionSetterConfiguration extends ArcusIndexedHttpSessionConfiguration {


		CustomFlushModeExpressionSetterConfiguration() {
			setFlushMode(FlushMode.IMMEDIATE);
		}

	}

	@Configuration(proxyBeanMethods = false)
	@EnableArcusIndexedHttpSession(saveMode = SaveMode.ALWAYS)
	static class CustomSaveModeExpressionAnnotationConfiguration {

	}

	@Configuration
	static class CustomSaveModeExpressionSetterConfiguration extends ArcusIndexedHttpSessionConfiguration {

		CustomSaveModeExpressionSetterConfiguration() {
			setSaveMode(SaveMode.ALWAYS);
		}

	}

	@Configuration
	@EnableArcusIndexedHttpSession
	static class QualifiedArcusClientPoolConfig {

		@Bean
		@SpringSessionArcusClientPool
		ArcusClientPool qualifiedArcusClientPool() {
			return mockArcusClientPool();
		}

	}

	@Configuration
	@EnableArcusIndexedHttpSession
	static class PrimaryArcusClientPoolConfig {

		@Bean
		@Primary
		ArcusClientPool primaryArcusClientPool() {
			return mockArcusClientPool();
		}

	}

	@Configuration
	@EnableArcusIndexedHttpSession
	static class QualifiedAndPrimaryArcusClientPoolConfig {

		@Bean
		@SpringSessionArcusClientPool
		ArcusClientPool qualifiedArcusClientPool() {
			return mockArcusClientPool();
		}

		@Bean
		@Primary
		ArcusClientPool primaryArcusClientPool() {
			return mockArcusClientPool();
		}

	}

	@Configuration
	@EnableArcusIndexedHttpSession
	static class NamedArcusClientPoolConfig {

		@Bean
		ArcusClientPool arcusClientPool() {
			return mockArcusClientPool();
		}

	}

	@Configuration
	@EnableArcusIndexedHttpSession
	static class MultipleArcusClientPoolConfig {

		@Bean
		ArcusClientPool secondaryArcusClientPool() {
			return mockArcusClientPool();
		}

	}

	@Configuration
	@EnableArcusIndexedHttpSession(prefix = "myArcusPrefix")
	static class CustomArcusHttpSessionConfiguration {

	}

	@Configuration
	@EnableArcusIndexedHttpSession(prefix = "${session.arcus.prefix}")
	static class CustomArcusHttpSessionConfiguration2 {

	}

	@Configuration
	@EnableArcusIndexedHttpSession
	static class CustomIndexResolverConfiguration {

		@Bean
		@SuppressWarnings("unchecked")
		IndexResolver<Session> indexResolver() {
			return mock(IndexResolver.class);
		}

	}

	@Configuration(proxyBeanMethods = false)
	@EnableArcusIndexedHttpSession
	static class SessionRepositoryCustomizerConfiguration {

		@Bean
		@Order(0)
		SessionRepositoryCustomizer<ArcusIndexedSessionRepository> sessionRepositoryCustomizerOne() {
			return (sessionRepository) -> sessionRepository.setDefaultMaxInactiveInterval(Duration.ZERO);
		}

		@Bean
		@Order(1)
		SessionRepositoryCustomizer<ArcusIndexedSessionRepository> sessionRepositoryCustomizerTwo() {
			return (sessionRepository) -> sessionRepository
					.setDefaultMaxInactiveInterval(Duration.ofSeconds(MAX_INACTIVE_INTERVAL_IN_SECONDS));
		}

	}

	@Configuration(proxyBeanMethods = false)
	@Import(ArcusIndexedHttpSessionConfiguration.class)
	static class ImportConfigAndCustomizeConfiguration {

		@Bean
		SessionRepositoryCustomizer<ArcusIndexedSessionRepository> sessionRepositoryCustomizer() {
			return (sessionRepository) -> sessionRepository.setDefaultMaxInactiveInterval(Duration.ZERO);
		}

	}

	@Configuration(proxyBeanMethods = false)
	@EnableArcusIndexedHttpSession
	static class SessionIdGeneratorConfiguration {

		@Bean
		SessionIdGenerator sessionIdGenerator() {
			return new TestSessionIdGenerator();
		}

	}

	@Configuration(proxyBeanMethods = false)
	@EnableArcusIndexedHttpSession
	static class DefaultConfiguration {

	}

	static class TestSessionIdGenerator implements SessionIdGenerator {

		@Override
		public String generate() {
			return "test";
		}

	}

}
