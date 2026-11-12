package com.jam2in.session.data.arcus.config.annotation.web.http;

import com.jam2in.session.data.arcus.ArcusAbstractSessionRepository;
import com.jam2in.session.data.arcus.config.annotation.SpringSessionArcusClientPool;
import net.spy.memcached.ArcusClientPool;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.EmbeddedValueResolverAware;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.ImportAware;
import org.springframework.core.annotation.AnnotationAttributes;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.session.FlushMode;
import org.springframework.session.MapSession;
import org.springframework.session.SaveMode;
import org.springframework.session.SessionIdGenerator;
import org.springframework.session.SessionRepository;
import org.springframework.session.UuidSessionIdGenerator;
import org.springframework.session.config.SessionRepositoryCustomizer;
import org.springframework.session.config.annotation.web.http.SpringHttpSessionConfiguration;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;
import org.springframework.util.StringValueResolver;

import java.lang.annotation.Annotation;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Base configuration class for Arcus based {@link SessionRepository} implementations.
 *
 * @param <T> the {@link SessionRepository} type
 */
@Configuration(proxyBeanMethods = false)
@Import(SpringHttpSessionConfiguration.class)
public abstract class AbstractArcusHttpSessionConfiguration<T extends ArcusAbstractSessionRepository<?>>
		implements EmbeddedValueResolverAware, ImportAware {

	private Duration maxInactiveInterval = MapSession.DEFAULT_MAX_INACTIVE_INTERVAL;

	private String prefix = ArcusAbstractSessionRepository.DEFAULT_PREFIX;

	private FlushMode flushMode = FlushMode.ON_SAVE;

	private SaveMode saveMode = SaveMode.ON_SET_ATTRIBUTE;

	private SessionIdGenerator sessionIdGenerator = UuidSessionIdGenerator.getInstance();

	private ArcusClientPool arcusClientPool;

	private List<SessionRepositoryCustomizer<T>> sessionRepositoryCustomizers;

	private StringValueResolver embeddedValueResolver;

	public abstract T sessionRepository();

	/**
	 * @return the {@code @Enable...} annotation whose attributes configure this class
	 */
	protected abstract Class<? extends Annotation> getEnableAnnotationType();

	/**
	 * Apply the common settings and the registered {@link SessionRepositoryCustomizer}s.
	 *
	 * @param sessionRepository the session repository to configure
	 * @return the configured session repository
	 */
	protected T configureSessionRepository(T sessionRepository) {
		sessionRepository.setDefaultMaxInactiveInterval(this.maxInactiveInterval);
		if (StringUtils.hasText(this.prefix)) {
			sessionRepository.setArcusKeyPrefix(this.prefix);
		}
		sessionRepository.setFlushMode(this.flushMode);
		sessionRepository.setSaveMode(this.saveMode);
		sessionRepository.setSessionIdGenerator(this.sessionIdGenerator);
		this.sessionRepositoryCustomizers.forEach(customizer -> customizer.customize(sessionRepository));
		return sessionRepository;
	}

	protected Duration getMaxInactiveInterval() {
		return this.maxInactiveInterval;
	}

	public void setMaxInactiveInterval(Duration maxInactiveInterval) {
		Assert.notNull(maxInactiveInterval, "maxInactiveInterval must not be null");
		this.maxInactiveInterval = maxInactiveInterval;
	}

	protected String getArcusPrefix() {
		return this.prefix;
	}

	public void setArcusPrefix(String prefix) {
		Assert.hasText(prefix, "prefix must not be empty");
		this.prefix = prefix;
	}

	protected FlushMode getFlushMode() {
		return this.flushMode;
	}

	public void setFlushMode(FlushMode flushMode) {
		Assert.notNull(flushMode, "flushMode must not be null");
		this.flushMode = flushMode;
	}

	protected SaveMode getSaveMode() {
		return this.saveMode;
	}

	public void setSaveMode(SaveMode saveMode) {
		Assert.notNull(saveMode, "saveMode must not be null");
		this.saveMode = saveMode;
	}

	@Autowired(required = false)
	public void setSessionIdGenerator(SessionIdGenerator sessionIdGenerator) {
		this.sessionIdGenerator = sessionIdGenerator;
	}

	@Autowired
	public void setArcusClientPool(@SpringSessionArcusClientPool ObjectProvider<ArcusClientPool> springSessionArcusClientPool,
			ObjectProvider<ArcusClientPool> arcusClientPool) {
		this.arcusClientPool = springSessionArcusClientPool.getIfAvailable(arcusClientPool::getObject);
	}

	public ArcusClientPool getArcusClientPool() {
		return this.arcusClientPool;
	}

	@Autowired(required = false)
	public void setSessionRepositoryCustomizer(
			ObjectProvider<SessionRepositoryCustomizer<T>> sessionRepositoryCustomizers) {
		this.sessionRepositoryCustomizers = sessionRepositoryCustomizers.orderedStream().toList();
	}

	protected List<SessionRepositoryCustomizer<T>> getSessionRepositoryCustomizers() {
		return this.sessionRepositoryCustomizers;
	}

	@Override
	public void setEmbeddedValueResolver(StringValueResolver resolver) {
		this.embeddedValueResolver = resolver;
	}

	@Override
	public void setImportMetadata(AnnotationMetadata importMetadata) {
		Map<String, Object> attributeMap = importMetadata
				.getAnnotationAttributes(getEnableAnnotationType().getName());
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
	}

}
