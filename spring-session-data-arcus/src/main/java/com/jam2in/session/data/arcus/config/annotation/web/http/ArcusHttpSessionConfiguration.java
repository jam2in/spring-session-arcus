package com.jam2in.session.data.arcus.config.annotation.web.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jam2in.session.data.arcus.ArcusSessionRepository;
import net.spy.memcached.ArcusClient;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.ConnectionFactoryBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.EmbeddedValueResolverAware;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ImportAware;
import org.springframework.core.annotation.AnnotationAttributes;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.session.SessionIdGenerator;
import org.springframework.session.UuidSessionIdGenerator;
import org.springframework.util.StringUtils;
import org.springframework.util.StringValueResolver;

import java.time.Duration;
import java.util.Map;

/**
 * Exposes the {@link org.springframework.session.web.http.SessionRepositoryFilter} as a bean named
 * {@code springSessionRepositoryFilter} backed by {@link ArcusSessionRepository}. In
 * order to use this a single {@link net.spy.memcached.ArcusClientPool} must be exposed as a Bean.
 */
@Configuration(proxyBeanMethods = false)
public class ArcusHttpSessionConfiguration extends AbstractArcusHttpSessionConfiguration<ArcusSessionRepository> implements EmbeddedValueResolverAware, ImportAware {

	private StringValueResolver embeddedValueResolver;
	private SessionIdGenerator sessionIdGenerator = UuidSessionIdGenerator.getInstance();

	// TODO: ConnectionFactoryBuilder 설정 빈으로 받도록 수정
	@Bean
	protected ArcusClientPool arcusClientPool(@Value("${arcus.host-ports}") String hostPorts,
											  @Value("${arcus.service-code}") String serviceCode,
											  @Value("${arcus.pool-size}") int poolSize) {
		return ArcusClient.createArcusClientPool(hostPorts, serviceCode, new ConnectionFactoryBuilder(), poolSize);
	}

	// TODO: objectMapper가 사용자에 의해 빈으로 등록되지 않았으면 기본 objectMapper를 사용하도록 수정
	@Bean
	@Override
	public ArcusSessionRepository sessionRepository(ArcusClientPool arcusClientPool, ObjectMapper objectMapper) {
		ArcusSessionRepository sessionRepository = new ArcusSessionRepository(arcusClientPool, objectMapper);

		sessionRepository.setDefaultMaxInactiveInterval(getMaxInactiveInterval());
		if (StringUtils.hasText(getArcusPrefix())) {
			sessionRepository.setArcusKeyPrefix(getArcusPrefix());
		}
		sessionRepository.setFlushMode(getFlushMode());
		sessionRepository.setSaveMode(getSaveMode());
		sessionRepository.setSessionIdGenerator(this.sessionIdGenerator);
		getSessionRepositoryCustomizers()
				.forEach(sessionRepositoryCustomizer -> sessionRepositoryCustomizer.customize(sessionRepository));
		return sessionRepository;
	}

	@Override
	public void setEmbeddedValueResolver(StringValueResolver resolver) {
		this.embeddedValueResolver = resolver;
	}

	@Override
	public void setImportMetadata(AnnotationMetadata importMetadata) {
		Map<String, Object> attributeMap = importMetadata
				.getAnnotationAttributes(EnableArcusHttpSession.class.getName());
		AnnotationAttributes attributes = AnnotationAttributes.fromMap(attributeMap);
		if (attributes == null) {
			return;
		}
		setMaxInactiveInterval(
				Duration.ofSeconds(attributes.<Integer>getNumber("maxInactiveIntervalInSeconds")));
		String redisNamespaceValue = attributes.getString("namespace");
		if (StringUtils.hasText(redisNamespaceValue)) {
			setArcusPrefix(this.embeddedValueResolver.resolveStringValue(redisNamespaceValue));
		}
		setFlushMode(attributes.getEnum("flushMode"));
		setSaveMode(attributes.getEnum("saveMode"));
	}

	@Autowired(required = false)
	public void setSessionIdGenerator(SessionIdGenerator sessionIdGenerator) {
		this.sessionIdGenerator = sessionIdGenerator;
	}

}
