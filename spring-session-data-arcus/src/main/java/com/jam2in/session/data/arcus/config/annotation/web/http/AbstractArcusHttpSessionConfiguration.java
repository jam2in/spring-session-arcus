package com.jam2in.session.data.arcus.config.annotation.web.http;


import com.jam2in.session.data.arcus.ArcusSessionRepository;
import net.spy.memcached.ArcusClientPool;
import org.springframework.beans.factory.BeanClassLoaderAware;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.session.FlushMode;
import org.springframework.session.MapSession;
import org.springframework.session.SaveMode;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.session.config.SessionRepositoryCustomizer;
import org.springframework.session.config.annotation.web.http.SpringHttpSessionConfiguration;
import org.springframework.util.Assert;

import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Base configuration class for Arcus based {@link SessionRepository} implementations.
 *
 * @param <T> the {@link SessionRepository} type
 */
@Configuration(proxyBeanMethods = false)
@Import(SpringHttpSessionConfiguration.class)
public abstract class AbstractArcusHttpSessionConfiguration <T extends SessionRepository<? extends Session>> implements BeanClassLoaderAware {

	private Duration maxInactiveInterval = MapSession.DEFAULT_MAX_INACTIVE_INTERVAL;

	private String prefix = ArcusSessionRepository.DEFAULT_KEY_PREFIX;

	private FlushMode flushMode = FlushMode.ON_SAVE;

	private SaveMode saveMode = SaveMode.ON_SET_ATTRIBUTE;

	private List<SessionRepositoryCustomizer<T>> sessionRepositoryCustomizers;

	public abstract T sessionRepository(ArcusClientPool arcusClientPool);

	public void setMaxInactiveInterval(Duration maxInactiveInterval) {
		this.maxInactiveInterval = maxInactiveInterval;
	}

	protected Duration getMaxInactiveInterval() {
		return this.maxInactiveInterval;
	}

	public void setArcusPrefix(String prefix) {
		Assert.hasText(prefix, "namespace must not be empty");
		this.prefix = prefix;
	}

	protected String getArcusPrefix() {
		return this.prefix;
	}

	public void setFlushMode(FlushMode flushMode) {
		Assert.notNull(flushMode, "flushMode must not be null");
		this.flushMode = flushMode;
	}

	protected FlushMode getFlushMode() {
		return this.flushMode;
	}

	public void setSaveMode(SaveMode saveMode) {
		Assert.notNull(saveMode, "saveMode must not be null");
		this.saveMode = saveMode;
	}

	protected SaveMode getSaveMode() {
		return this.saveMode;
	}

	@Autowired(required = false)
	public void setSessionRepositoryCustomizer(
			ObjectProvider<SessionRepositoryCustomizer<T>> sessionRepositoryCustomizers) {
		this.sessionRepositoryCustomizers = sessionRepositoryCustomizers.orderedStream().toList();
	}

	protected List<SessionRepositoryCustomizer<T>> getSessionRepositoryCustomizers() {
		return this.sessionRepositoryCustomizers;
	}
}
