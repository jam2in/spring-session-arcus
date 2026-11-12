package com.jam2in.session.data.arcus.config.annotation.web.http;

import com.jam2in.session.data.arcus.ArcusSessionRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.lang.annotation.Annotation;

/**
 * Exposes the {@link org.springframework.session.web.http.SessionRepositoryFilter} as a bean named
 * {@code springSessionRepositoryFilter} backed by {@link ArcusSessionRepository}. In
 * order to use this a single {@link net.spy.memcached.ArcusClientPool} must be exposed as a Bean.
 */
@Configuration(proxyBeanMethods = false)
public class ArcusHttpSessionConfiguration extends AbstractArcusHttpSessionConfiguration<ArcusSessionRepository> {

	@Bean
	@Override
	public ArcusSessionRepository sessionRepository() {
		return configureSessionRepository(new ArcusSessionRepository(getArcusClientPool()));
	}

	@Override
	protected Class<? extends Annotation> getEnableAnnotationType() {
		return EnableArcusHttpSession.class;
	}

}
