package com.jam2in.session.data.arcus.config.auto;

import com.jam2in.session.data.arcus.ArcusIndexedSessionRepository;
import com.jam2in.session.data.arcus.ArcusSessionRepository;
import com.jam2in.session.data.arcus.config.annotation.web.http.ArcusHttpSessionConfiguration;
import com.jam2in.session.data.arcus.config.annotation.web.http.ArcusIndexedHttpSessionConfiguration;
import net.spy.memcached.ArcusClientPool;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.session.SessionProperties;
import org.springframework.boot.autoconfigure.web.ServerProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.PropertyMapper;
import org.springframework.boot.context.properties.source.InvalidConfigurationPropertyValueException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.session.SessionRepository;
import org.springframework.session.config.SessionRepositoryCustomizer;

@Configuration(proxyBeanMethods = false)
@ConditionalOnClass({ArcusIndexedSessionRepository.class})
@ConditionalOnMissingBean(SessionRepository.class)
@ConditionalOnBean(ArcusClientPool.class)
@EnableConfigurationProperties(ArcusSessionProperties.class)
public class ArcusSessionConfiguration {
	@Configuration(proxyBeanMethods = false)
	@ConditionalOnProperty(prefix = "spring.session.arcus", name = "repository-type", havingValue = "default",
			matchIfMissing = true)
	@Import(ArcusHttpSessionConfiguration.class)
	static class DefaultArcusSessionConfiguration {
		@Bean
		@Order(Ordered.HIGHEST_PRECEDENCE)
		SessionRepositoryCustomizer<ArcusSessionRepository> springBootSessionRepositoryCustomizer(
				SessionProperties sessionProperties, ArcusSessionProperties arcusSessionProperties,
				ServerProperties serverProperties) {
			String cleanupCron = arcusSessionProperties.getCleanupCron();
			if (cleanupCron != null) {
				throw new InvalidConfigurationPropertyValueException("spring.session.arcus.cleanup-cron", cleanupCron,
						"Cron-based cleanup is only supported when "
								+ "spring.session.arcus.repository-type is set to indexed.");
			}
			return sessionRepository -> {
				PropertyMapper map = PropertyMapper.get().alwaysApplyingWhenNonNull();
				map.from(sessionProperties
								.determineTimeout(() -> serverProperties.getServlet().getSession().getTimeout()))
						.to(sessionRepository::setDefaultMaxInactiveInterval);
				map.from(arcusSessionProperties::getPrefix).to(sessionRepository::setArcusKeyPrefix);
				map.from(arcusSessionProperties::getFlushMode).to(sessionRepository::setFlushMode);
				map.from(arcusSessionProperties::getSaveMode).to(sessionRepository::setSaveMode);
			};
		}
	}

	@Configuration(proxyBeanMethods = false)
	@ConditionalOnProperty(prefix = "spring.session.arcus", name = "repository-type", havingValue = "indexed")
	@Import(ArcusIndexedHttpSessionConfiguration.class)
	static class IndexedArcusSessionConfiguration {
		@Bean
		@Order(Ordered.HIGHEST_PRECEDENCE)
		SessionRepositoryCustomizer<ArcusIndexedSessionRepository> springBootSessionRepositoryCustomizer(
				SessionProperties sessionProperties, ArcusSessionProperties arcusSessionProperties,
				ServerProperties serverProperties) {
			return sessionRepository -> {
				PropertyMapper map = PropertyMapper.get().alwaysApplyingWhenNonNull();
				map.from(sessionProperties
								.determineTimeout(() -> serverProperties.getServlet().getSession().getTimeout()))
						.to(sessionRepository::setDefaultMaxInactiveInterval);
				map.from(arcusSessionProperties::getPrefix).to(sessionRepository::setArcusKeyPrefix);
				map.from(arcusSessionProperties::getFlushMode).to(sessionRepository::setFlushMode);
				map.from(arcusSessionProperties::getSaveMode).to(sessionRepository::setSaveMode);
				map.from(arcusSessionProperties::getCleanupCron).to(sessionRepository::setCleanupCron);
			};
		}
	}

	private ArcusSessionConfiguration() {
	}

}
