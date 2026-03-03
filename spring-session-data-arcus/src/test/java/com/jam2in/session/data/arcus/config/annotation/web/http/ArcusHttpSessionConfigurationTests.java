package com.jam2in.session.data.arcus.config.annotation.web.http;

import com.jam2in.session.data.arcus.ArcusSessionRepository;
import com.jam2in.session.data.arcus.config.annotation.SpringSessionArcusClientPool;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.transcoders.SerializingTranscoder;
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
import org.springframework.session.SaveMode;
import org.springframework.session.SessionIdGenerator;
import org.springframework.session.UuidSessionIdGenerator;
import org.springframework.session.config.SessionRepositoryCustomizer;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * Tests for {@link ArcusHttpSessionConfiguration}.
 */
class ArcusHttpSessionConfigurationTests {

	private static final int MAX_INACTIVE_INTERVAL_IN_SECONDS = 600;

	private AnnotationConfigApplicationContext context;

	private static ArcusClientPool mockArcusClientPool() {
		ArcusClientPool arcusClientPool = mock(ArcusClientPool.class);
		given(arcusClientPool.getCollectionTranscoder()).willReturn(
				SerializingTranscoder.forCollection().forceJDKSerializationForCollection().build());
		return arcusClientPool;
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
				.isThrownBy(() -> registerAndRefresh(DefaultConfiguration.class))
				.havingRootCause()
				.isInstanceOf(NoSuchBeanDefinitionException.class)
				.withMessageContaining("ArcusClientPool");
	}

	@Test
	void resolveValue() {
		registerAndRefresh(ArcusConfig.class, CustomArcusHttpSessionConfiguration.class);
		ArcusHttpSessionConfiguration configuration = this.context.getBean(ArcusHttpSessionConfiguration.class);
		assertThat(ReflectionTestUtils.getField(configuration, "prefix")).isEqualTo("myArcusPrefix");
	}

	@Test
	void resolveValueByPlaceholder() {
		this.context
				.setEnvironment(new MockEnvironment().withProperty("session.arcus.prefix", "myArcusPrefix"));
		registerAndRefresh(ArcusConfig.class, PropertySourceConfiguration.class,
				CustomArcusHttpSessionConfiguration2.class);
		ArcusHttpSessionConfiguration configuration = this.context.getBean(ArcusHttpSessionConfiguration.class);
		assertThat(ReflectionTestUtils.getField(configuration, "prefix")).isEqualTo("myArcusPrefix");
	}

	@Test
	void customFlushModeAnnotation() {
		registerAndRefresh(ArcusConfig.class, CustomFlushModeExpressionAnnotationConfiguration.class);
		ArcusSessionRepository sessionRepository = this.context.getBean(ArcusSessionRepository.class);
		assertThat(sessionRepository).isNotNull();
		assertThat(ReflectionTestUtils.getField(sessionRepository, "flushMode")).isEqualTo(FlushMode.IMMEDIATE);
	}

	@Test
	void customFlushModeSetter() {
		registerAndRefresh(ArcusConfig.class, CustomFlushModeExpressionSetterConfiguration.class);
		ArcusSessionRepository sessionRepository = this.context.getBean(ArcusSessionRepository.class);
		assertThat(sessionRepository).isNotNull();
		assertThat(ReflectionTestUtils.getField(sessionRepository, "flushMode")).isEqualTo(FlushMode.IMMEDIATE);
	}

	@Test
	void customSaveModeAnnotation() {
		registerAndRefresh(ArcusConfig.class, CustomSaveModeExpressionAnnotationConfiguration.class);
		assertThat(this.context.getBean(ArcusSessionRepository.class)).hasFieldOrPropertyWithValue("saveMode",
				SaveMode.ALWAYS);
	}

	@Test
	void customSaveModeSetter() {
		registerAndRefresh(ArcusConfig.class, CustomSaveModeExpressionSetterConfiguration.class);
		assertThat(this.context.getBean(ArcusSessionRepository.class)).hasFieldOrPropertyWithValue("saveMode",
				SaveMode.ALWAYS);
	}

	@Test
	void qualifiedArcusClientPoolConfig() {
		registerAndRefresh(ArcusConfig.class, QualifiedArcusClientPoolConfig.class);

		ArcusSessionRepository repository = this.context.getBean(ArcusSessionRepository.class);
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

		ArcusSessionRepository repository = this.context.getBean(ArcusSessionRepository.class);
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

		ArcusSessionRepository repository = this.context.getBean(ArcusSessionRepository.class);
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

		ArcusSessionRepository repository = this.context.getBean(ArcusSessionRepository.class);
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
	void sessionRepositoryCustomizer() {
		registerAndRefresh(ArcusConfig.class, SessionRepositoryCustomizerConfiguration.class);
		ArcusSessionRepository sessionRepository = this.context.getBean(ArcusSessionRepository.class);
		assertThat(sessionRepository).hasFieldOrPropertyWithValue("defaultMaxInactiveInterval",
				Duration.ofSeconds(MAX_INACTIVE_INTERVAL_IN_SECONDS));
	}

	@Test
	void importConfigAndCustomize() {
		registerAndRefresh(ArcusConfig.class, ImportConfigAndCustomizeConfiguration.class);
		ArcusSessionRepository sessionRepository = this.context.getBean(ArcusSessionRepository.class);
		assertThat(sessionRepository).extracting("defaultMaxInactiveInterval").isEqualTo(Duration.ZERO);
	}

	@Test
	void registerWhenSessionIdGeneratorBeanThenUses() {
		registerAndRefresh(ArcusConfig.class, SessionIdGeneratorConfiguration.class);
		ArcusSessionRepository sessionRepository = this.context.getBean(ArcusSessionRepository.class);
		assertThat(sessionRepository).extracting("sessionIdGenerator").isInstanceOf(TestSessionIdGenerator.class);
	}

	@Test
	void registerWhenNoSessionIdGeneratorBeanThenDefault() {
		registerAndRefresh(ArcusConfig.class, DefaultConfiguration.class);
		ArcusSessionRepository sessionRepository = this.context.getBean(ArcusSessionRepository.class);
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
			return mockArcusClientPool();
		}

	}


	@Configuration(proxyBeanMethods = false)
	@EnableArcusHttpSession(flushMode = FlushMode.IMMEDIATE)
	static class CustomFlushModeExpressionAnnotationConfiguration {


	}

	@Configuration
	static class CustomFlushModeExpressionSetterConfiguration extends ArcusHttpSessionConfiguration {


		CustomFlushModeExpressionSetterConfiguration() {
			setFlushMode(FlushMode.IMMEDIATE);
		}

	}

	@Configuration(proxyBeanMethods = false)
	@EnableArcusHttpSession(saveMode = SaveMode.ALWAYS)
	static class CustomSaveModeExpressionAnnotationConfiguration {

	}

	@Configuration
	static class CustomSaveModeExpressionSetterConfiguration extends ArcusHttpSessionConfiguration {

		CustomSaveModeExpressionSetterConfiguration() {
			setSaveMode(SaveMode.ALWAYS);
		}

	}

	@Configuration
	@EnableArcusHttpSession
	static class QualifiedArcusClientPoolConfig {

		@Bean
		@SpringSessionArcusClientPool
		ArcusClientPool qualifiedArcusClientPool() {
			return mockArcusClientPool();
		}

	}

	@Configuration
	@EnableArcusHttpSession
	static class PrimaryArcusClientPoolConfig {

		@Bean
		@Primary
		ArcusClientPool primaryArcusClientPool() {
			return mockArcusClientPool();
		}

	}

	@Configuration
	@EnableArcusHttpSession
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
	@EnableArcusHttpSession
	static class NamedArcusClientPoolConfig {

		@Bean
		ArcusClientPool arcusClientPool() {
			return mockArcusClientPool();
		}

	}

	@Configuration
	@EnableArcusHttpSession
	static class MultipleArcusClientPoolConfig {

		@Bean
		ArcusClientPool secondaryArcusClientPool() {
			return mockArcusClientPool();
		}

	}

	@Configuration
	@EnableArcusHttpSession(prefix = "myArcusPrefix")
	static class CustomArcusHttpSessionConfiguration {

	}

	@Configuration
	@EnableArcusHttpSession(prefix = "${session.arcus.prefix}")
	static class CustomArcusHttpSessionConfiguration2 {

	}

	@Configuration(proxyBeanMethods = false)
	@EnableArcusHttpSession
	static class SessionRepositoryCustomizerConfiguration {

		@Bean
		@Order(0)
		SessionRepositoryCustomizer<ArcusSessionRepository> sessionRepositoryCustomizerOne() {
			return (sessionRepository) -> sessionRepository.setDefaultMaxInactiveInterval(Duration.ZERO);
		}

		@Bean
		@Order(1)
		SessionRepositoryCustomizer<ArcusSessionRepository> sessionRepositoryCustomizerTwo() {
			return (sessionRepository) -> sessionRepository
					.setDefaultMaxInactiveInterval(Duration.ofSeconds(MAX_INACTIVE_INTERVAL_IN_SECONDS));
		}

	}

	@Configuration(proxyBeanMethods = false)
	@Import(ArcusHttpSessionConfiguration.class)
	static class ImportConfigAndCustomizeConfiguration {

		@Bean
		SessionRepositoryCustomizer<ArcusSessionRepository> sessionRepositoryCustomizer() {
			return (sessionRepository) -> sessionRepository.setDefaultMaxInactiveInterval(Duration.ZERO);
		}

	}

	@Configuration(proxyBeanMethods = false)
	@EnableArcusHttpSession
	static class SessionIdGeneratorConfiguration {

		@Bean
		SessionIdGenerator sessionIdGenerator() {
			return new TestSessionIdGenerator();
		}

	}

	@Configuration(proxyBeanMethods = false)
	@EnableArcusHttpSession
	static class DefaultConfiguration {

	}

	static class TestSessionIdGenerator implements SessionIdGenerator {

		@Override
		public String generate() {
			return "test";
		}

	}

}
