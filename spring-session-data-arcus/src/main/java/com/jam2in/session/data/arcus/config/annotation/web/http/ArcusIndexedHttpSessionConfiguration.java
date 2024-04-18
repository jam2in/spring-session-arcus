package com.jam2in.session.data.arcus.config.annotation.web.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jam2in.session.data.arcus.ArcusIndexedSessionRepository;
import net.spy.memcached.ArcusClientPool;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.EmbeddedValueResolverAware;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ImportAware;
import org.springframework.core.annotation.AnnotationAttributes;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.session.IndexResolver;
import org.springframework.session.Session;
import org.springframework.session.SessionIdGenerator;
import org.springframework.session.UuidSessionIdGenerator;
import org.springframework.util.StringUtils;
import org.springframework.util.StringValueResolver;

import java.time.Duration;
import java.util.Map;

@Configuration(proxyBeanMethods = false)
public class ArcusIndexedHttpSessionConfiguration extends AbstractArcusHttpSessionConfiguration<ArcusIndexedSessionRepository>
		implements EmbeddedValueResolverAware, ImportAware {

	private String cleanupCron = ArcusIndexedSessionRepository.DEFAULT_CLEANUP_CRON;

	private IndexResolver<Session> indexResolver;

	private ApplicationEventPublisher applicationEventPublisher;

	private StringValueResolver embeddedValueResolver;

	private SessionIdGenerator sessionIdGenerator = UuidSessionIdGenerator.getInstance();

	@Bean
	@Override
	public ArcusIndexedSessionRepository sessionRepository(ArcusClientPool arcusClientPool, ObjectMapper objectMapper) {
		ArcusIndexedSessionRepository sessionRepository = new ArcusIndexedSessionRepository(arcusClientPool, objectMapper);
		sessionRepository.setApplicationEventPublisher(this.applicationEventPublisher);
		if (this.indexResolver != null) {
			sessionRepository.setIndexResolver(this.indexResolver);
		}
		sessionRepository.setDefaultMaxInactiveInterval(getMaxInactiveInterval());
		if (StringUtils.hasText(getArcusPrefix())) {
			sessionRepository.setArcusKeyPrefix(getArcusPrefix());
		}
		sessionRepository.setFlushMode(getFlushMode());
		sessionRepository.setSaveMode(getSaveMode());
		sessionRepository.setCleanupCron(this.cleanupCron);
		sessionRepository.setSessionIdGenerator(this.sessionIdGenerator);
		getSessionRepositoryCustomizers()
				.forEach(sessionRepositoryCustomizer -> sessionRepositoryCustomizer.customize(sessionRepository));
		return sessionRepository;
	}

	public void setCleanupCron(String cleanupCron) {
		this.cleanupCron = cleanupCron;
	}

	@Autowired
	public void setApplicationEventPublisher(ApplicationEventPublisher applicationEventPublisher) {
		this.applicationEventPublisher = applicationEventPublisher;
	}

	@Autowired(required = false)
	public void setIndexResolver(IndexResolver<Session> indexResolver) {
		this.indexResolver = indexResolver;
	}

	@Override
	public void setEmbeddedValueResolver(StringValueResolver resolver) {
		this.embeddedValueResolver = resolver;
	}

	@Override
	public void setImportMetadata(AnnotationMetadata importMetadata) {
		Map<String, Object> attributeMap = importMetadata
				.getAnnotationAttributes(EnableArcusIndexedHttpSession.class.getName());
		AnnotationAttributes attributes = AnnotationAttributes.fromMap(attributeMap);
		if (attributes == null) {
			return;
		}
		setMaxInactiveInterval(Duration.ofSeconds(attributes.<Integer>getNumber("maxInactiveIntervalInSeconds")));
		String arcusPrefixValue = attributes.getString("prefix");
		if (StringUtils.hasText(arcusPrefixValue)) {
			setArcusPrefix(this.embeddedValueResolver.resolveStringValue(arcusPrefixValue));
		}
		setFlushMode(attributes.getEnum("flushMode"));
		setSaveMode(attributes.getEnum("saveMode"));
		String cleanupCronValue = attributes.getString("cleanupCron");
		if (StringUtils.hasText(cleanupCronValue)) {
			setCleanupCron(cleanupCronValue);
		}
	}

	@Autowired(required = false)
	public void setSessionIdGenerator(SessionIdGenerator sessionIdGenerator) {
		this.sessionIdGenerator = sessionIdGenerator;
	}
}
