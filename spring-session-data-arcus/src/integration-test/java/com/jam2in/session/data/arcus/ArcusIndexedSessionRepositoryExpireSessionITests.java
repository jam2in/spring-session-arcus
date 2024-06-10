package com.jam2in.session.data.arcus;

import com.jam2in.session.data.arcus.config.annotation.web.http.EnableArcusIndexedHttpSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.session.events.SessionExpiredEvent;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(SpringExtension.class)
@ContextConfiguration
@WebAppConfiguration
@DirtiesContext
public class ArcusIndexedSessionRepositoryExpireSessionITests<S extends Session> extends AbstractArcusITests {

	private final Object lock = new Object();

	@Autowired
	private SessionRepository<S> repository;

	@Autowired
	private SessionExpiredEventRegistry registry;

	@BeforeEach
	void setup() {
		this.registry.setLock(this.lock);
	}

	@Test
	void expireFiresSessionExpiredEvent() throws InterruptedException {
		S toSave = this.repository.createSession();
		toSave.setAttribute("a", "b");
		Authentication toSaveToken = new UsernamePasswordAuthenticationToken("user", "password",
				AuthorityUtils.createAuthorityList("ROLE_USER"));
		SecurityContext toSaveContext = SecurityContextHolder.createEmptyContext();
		toSaveContext.setAuthentication(toSaveToken);
		toSave.setAttribute("SPRING_SECURITY_CONTEXT", toSaveContext);

		this.repository.save(toSave);

		synchronized (this.lock) {
			this.lock.wait(toSave.getMaxInactiveInterval().plusMillis(1).toMillis());
		}
		if (!this.registry.receivedEvent()) {
			// Arcus makes no guarantees on when an expired event will be fired
			// we can ensure it gets fired by trying to get the session
			this.repository.findById(toSave.getId());
			synchronized (this.lock) {
				if (!this.registry.receivedEvent()) {
					// wait at most a minute
					this.lock.wait(TimeUnit.MINUTES.toMillis(1));
				}
			}
		}
		assertThat(this.registry.receivedEvent()).isTrue();
	}

	static class SessionExpiredEventRegistry implements ApplicationListener<SessionExpiredEvent> {

		private boolean receivedEvent;

		private Object lock;

		@Override
		public void onApplicationEvent(SessionExpiredEvent event) {
			synchronized (this.lock) {
				this.receivedEvent = true;
				this.lock.notifyAll();
			}
		}

		boolean receivedEvent() {
			return this.receivedEvent;
		}

		void setLock(Object lock) {
			this.lock = lock;
		}

	}

	@Configuration
	@EnableArcusIndexedHttpSession(maxInactiveIntervalInSeconds = 1)
	static class Config extends BaseConfig {

		@Bean
		SessionExpiredEventRegistry sessionDestroyedEventRegistry() {
			return new SessionExpiredEventRegistry();
		}

	}

}
