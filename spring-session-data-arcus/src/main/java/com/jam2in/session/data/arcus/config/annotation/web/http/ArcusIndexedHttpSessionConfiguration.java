package com.jam2in.session.data.arcus.config.annotation.web.http;

import com.jam2in.session.data.arcus.ArcusIndexedSessionRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.IndexResolver;
import org.springframework.session.Session;

import java.lang.annotation.Annotation;

/**
 * Exposes the {@link org.springframework.session.web.http.SessionRepositoryFilter} as a bean named
 * {@code springSessionRepositoryFilter} backed by {@link ArcusIndexedSessionRepository}. In
 * order to use this a single {@link net.spy.memcached.ArcusClientPool} must be exposed as a Bean.
 */
@Configuration(proxyBeanMethods = false)
public class ArcusIndexedHttpSessionConfiguration
		extends AbstractArcusHttpSessionConfiguration<ArcusIndexedSessionRepository> {

	private IndexResolver<Session> indexResolver;

	@Bean
	@Override
	public ArcusIndexedSessionRepository sessionRepository() {
		ArcusIndexedSessionRepository sessionRepository = new ArcusIndexedSessionRepository(getArcusClientPool());
		if (this.indexResolver != null) {
			sessionRepository.setIndexResolver(this.indexResolver);
		}
		return configureSessionRepository(sessionRepository);
	}

	@Override
	protected Class<? extends Annotation> getEnableAnnotationType() {
		return EnableArcusIndexedHttpSession.class;
	}

	@Autowired(required = false)
	public void setIndexResolver(IndexResolver<Session> indexResolver) {
		this.indexResolver = indexResolver;
	}

}
