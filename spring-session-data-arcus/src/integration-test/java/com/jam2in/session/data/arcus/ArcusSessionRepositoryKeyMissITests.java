package com.jam2in.session.data.arcus;

import com.jam2in.session.data.arcus.ArcusSessionRepository.ArcusSession;
import com.jam2in.session.data.arcus.config.annotation.web.http.EnableArcusHttpSession;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.internal.CollectionFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.session.MapSession;
import org.springframework.session.config.SessionRepositoryCustomizer;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

@ExtendWith(SpringExtension.class)
@DirtiesContext
public class ArcusSessionRepositoryKeyMissITests extends AbstractArcusITests {
	private ArcusSessionRepository sessionRepository;

	private ArcusClientPool spyArcusClientPool;

	private final AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext();

	@Test
	void findByIdWhenSessionDeletedWhileSavingDeltaThenThrowIllegalStateException() {
		this.context.register(Config.class);
		refreshAndPrepareFields();
		ArcusSession session = createAndSaveSession(Instant.now());
		// session deleted while saving delta.
		// only this attributes will be saved.
		session.setAttribute("new", "value");

		willAnswer(invocation -> {
			this.sessionRepository.deleteById(session.getId());
			return invocation.callRealMethod();
		}).given(spyArcusClientPool).asyncMopPipedInsertBulk(any(), any(), any());

		doReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0))
				.when(spyArcusClientPool).asyncSetAttr(anyString(), any());

		this.sessionRepository.save(session);
		assertThatIllegalStateException().isThrownBy(() -> this.sessionRepository.findById(session.getId()))
				.withMessage("creationTime key must not be null");
		this.context.close();
	}

	@Test
	void findByIdWhenSessionDeletedWhileSavingDeltaAndSafeMapperThenSessionIsNull() {
		this.context.register(ArcusSessionMapperConfig.class);
		refreshAndPrepareFields();
		ArcusSession session = createAndSaveSession(Instant.now());
		session.setAttribute("new", "value");

		willAnswer(invocation -> {
			this.sessionRepository.deleteById(session.getId());
			return invocation.callRealMethod();
		}).given(spyArcusClientPool).asyncMopPipedInsertBulk(any(), any(), any());

		this.sessionRepository.save(session);
		assertThat(this.sessionRepository.findById(session.getId())).isNull();
		this.context.close();
	}

	private void refreshAndPrepareFields() {
		this.context.refresh();
		this.sessionRepository = this.context.getBean(ArcusSessionRepository.class);
		ArcusClientPool arcusClientPool = (ArcusClientPool) ReflectionTestUtils
				.getField(this.sessionRepository, "arcusClientPool");
		this.spyArcusClientPool = spy(arcusClientPool);
		ReflectionTestUtils.setField(this.sessionRepository, "arcusClientPool", this.spyArcusClientPool);
	}

	private ArcusSession createAndSaveSession(Instant lastAccessedTime) {
		ArcusSession session = this.sessionRepository.createSession();
		session.setLastAccessedTime(lastAccessedTime);
		session.setAttribute("attribute1", "value1");
		this.sessionRepository.save(session);
		return this.sessionRepository.findById(session.getId());
	}

	@EnableArcusHttpSession
	static class Config extends BaseConfig {

	}

	@EnableArcusHttpSession
	static class ArcusSessionMapperConfig extends BaseConfig {

		@Bean
		SessionRepositoryCustomizer<ArcusSessionRepository> arcusSessionRepositoryCustomizer() {
			return arcusSessionRepository -> arcusSessionRepository
					.setArcusSessionMapper(new SafeArcusSessionMapper(arcusSessionRepository));
		}

	}

	static class SafeArcusSessionMapper implements BiFunction<String, Map<String, Object>, MapSession> {

		private final ArcusSessionMapper delegate = new ArcusSessionMapper();

		private final ArcusSessionRepository sessionRepository;

		SafeArcusSessionMapper(ArcusSessionRepository sessionRepository) {
			this.sessionRepository = sessionRepository;
		}

		@Override
		public MapSession apply(String sessionId, Map<String, Object> map) {
			try {
				return this.delegate.apply(sessionId, map);
			}
			catch (IllegalStateException ex) {
				this.sessionRepository.deleteById(sessionId);
				return null;
			}
		}

	}
}
