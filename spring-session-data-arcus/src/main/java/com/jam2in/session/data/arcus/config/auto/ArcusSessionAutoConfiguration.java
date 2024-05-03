package com.jam2in.session.data.arcus.config.auto;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.session.SessionAutoConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;

@AutoConfiguration(after = { SessionAutoConfiguration.class })
@ConditionalOnClass(Session.class)
@ConditionalOnWebApplication
public class ArcusSessionAutoConfiguration {
	@Configuration(proxyBeanMethods = false)
	@ConditionalOnMissingBean(SessionRepository.class)
	@Import({ ArcusSessionConfiguration.class })
	static class ArcusServletSessionRepositoryConfiguration {

	}

	private ArcusSessionAutoConfiguration() {
	}
}
