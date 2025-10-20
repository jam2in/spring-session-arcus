package com.jam2in.session.data.arcus;

import com.jam2in.session.data.arcus.ArcusSessionRepository.ArcusSession;
import com.jam2in.session.data.arcus.config.annotation.web.http.EnableArcusHttpSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.MapSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.collection.CollectionAttributes;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

@ExtendWith(SpringExtension.class)
@ContextConfiguration
@WebAppConfiguration
@DirtiesContext
class ArcusSessionRepositoryITests extends AbstractArcusITests {

	private final ArcusSessionRepository sessionRepository;

	private final ArcusClientPool arcusClientPool;

	@Autowired
	public ArcusSessionRepositoryITests(ArcusSessionRepository sessionRepository,
										ArcusClientPool arcusClientPool) {
		this.sessionRepository = sessionRepository;
		this.arcusClientPool = arcusClientPool;
	}

	@Test
	void save_NewSession_ShouldSaveSession() {
		ArcusSession session = createAndSaveSession(Instant.now());
		assertThat(session.getMaxInactiveInterval())
				.isEqualTo(Duration.ofSeconds(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS));
		assertThat(session.getAttributeNames()).isEqualTo(Collections.singleton("attribute1"));
		assertThat(session.<String>getAttribute("attribute1")).isEqualTo("value1");
	}

	@Test
	void save_LastAccessedTimeInPast_ShouldExpireSession() {
		assertThat(createAndSaveSession(Instant.EPOCH)).isNull();
	}

	@Test
	void save_DeletedSession_ShouldThrowException() {
		ArcusSession session = createAndSaveSession(Instant.now());
		this.sessionRepository.deleteById(session.getId());
		assertThatIllegalStateException().isThrownBy(() -> this.sessionRepository.save(session))
				.withMessage("Session was invalidated");
	}

	@Test
	void save_ConcurrentUpdates_ShouldSaveSession() {
		ArcusSession copy1 = createAndSaveSession(Instant.now());
		String sessionId = copy1.getId();
		ArcusSession copy2 = this.sessionRepository.findById(sessionId);
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		updateSession(copy1, now.plusSeconds(1L), "attribute2", "value2");
		this.sessionRepository.save(copy1);
		updateSession(copy2, now.plusSeconds(2L), "attribute3", "value3");
		this.sessionRepository.save(copy2);
		ArcusSession session = this.sessionRepository.findById(sessionId);
		assertThat(session.getLastAccessedTime()).isEqualTo(now.plusSeconds(2L));
		assertThat(session.getAttributeNames()).hasSize(3);
		assertThat(session.<String>getAttribute("attribute1")).isEqualTo("value1");
		assertThat(session.<String>getAttribute("attribute2")).isEqualTo("value2");
		assertThat(session.<String>getAttribute("attribute3")).isEqualTo("value3");
	}

	@Test
	void save_ChangeSessionIdAndUpdateAttribute_ShouldChangeSessionId() {
		ArcusSession session = createAndSaveSession(Instant.now());
		String originalSessionId = session.getId();
		updateSession(session, Instant.now(), "attribute1", "value2");
		String newSessionId = session.changeSessionId();
		this.sessionRepository.save(session);
		ArcusSession loaded = this.sessionRepository.findById(newSessionId);
		assertThat(loaded).isNotNull();
		assertThat(loaded.getAttributeNames()).hasSize(1);
		assertThat(loaded.<String>getAttribute("attribute1")).isEqualTo("value2");
		assertThat(this.sessionRepository.findById(originalSessionId)).isNull();
	}

	@Test
	void save_OnlyChangeSessionId_ShouldChangeSessionId() {
		ArcusSession session = createAndSaveSession(Instant.now());
		String originalSessionId = session.getId();
		String newSessionId = session.changeSessionId();
		this.sessionRepository.save(session);
		assertThat(this.sessionRepository.findById(newSessionId)).isNotNull();
		assertThat(this.sessionRepository.findById(originalSessionId)).isNull();
	}

	@Test
	void save_ChangeSessionIdTwice_ShouldChangeSessionId() {
		ArcusSession session = createAndSaveSession(Instant.now());
		String originalSessionId = session.getId();
		updateSession(session, Instant.now(), "attribute1", "value2");
		String newSessionId1 = session.changeSessionId();
		updateSession(session, Instant.now(), "attribute1", "value3");
		String newSessionId2 = session.changeSessionId();
		this.sessionRepository.save(session);
		assertThat(this.sessionRepository.findById(newSessionId1)).isNull();
		assertThat(this.sessionRepository.findById(newSessionId2)).isNotNull();
		assertThat(this.sessionRepository.findById(originalSessionId)).isNull();
	}

	@Test
	void save_ChangeSessionIdOnNewSession_ShouldChangeSessionId() {
		ArcusSession session = this.sessionRepository.createSession();
		String originalSessionId = session.getId();
		updateSession(session, Instant.now(), "attribute1", "value1");
		String newSessionId = session.changeSessionId();
		this.sessionRepository.save(session);
		assertThat(this.sessionRepository.findById(newSessionId)).isNotNull();
		assertThat(this.sessionRepository.findById(originalSessionId)).isNull();
	}

	@Test
	void save_ChangeSessionIdSaveTwice_ShouldChangeSessionId() {
		ArcusSession session = createAndSaveSession(Instant.now());
		String originalSessionId;
		originalSessionId = session.getId();
		updateSession(session, Instant.now(), "attribute1", "value1");
		String newSessionId = session.changeSessionId();
		this.sessionRepository.save(session);
		this.sessionRepository.save(session);
		assertThat(this.sessionRepository.findById(newSessionId)).isNotNull();
		assertThat(this.sessionRepository.findById(originalSessionId)).isNull();
	}

	@Test
	void save_ChangeSessionIdOnDeletedSession_ShouldThrowException() {
		ArcusSession session = createAndSaveSession(Instant.now());
		String originalSessionId = session.getId();
		this.sessionRepository.deleteById(originalSessionId);
		updateSession(session, Instant.now(), "attribute1", "value1");
		String newSessionId = session.changeSessionId();
		assertThatIllegalStateException().isThrownBy(() -> this.sessionRepository.save(session))
				.withMessage("Session was invalidated");
		assertThat(this.sessionRepository.findById(newSessionId)).isNull();
		assertThat(this.sessionRepository.findById(originalSessionId)).isNull();
	}

	@Test
	void save_ChangeSessionIdConcurrent_ShouldThrowException() {
		ArcusSession copy1 = createAndSaveSession(Instant.now());
		String originalSessionId = copy1.getId();
		ArcusSession copy2 = this.sessionRepository.findById(originalSessionId);
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		updateSession(copy1, now.plusSeconds(1L), "attribute2", "value2");
		String newSessionId1 = copy1.changeSessionId();
		this.sessionRepository.save(copy1);
		updateSession(copy2, now.plusSeconds(2L), "attribute3", "value3");
		String newSessionId2 = copy2.changeSessionId();
		assertThatIllegalStateException().isThrownBy(() -> this.sessionRepository.save(copy2))
				.withMessage("Session was invalidated");
		assertThat(this.sessionRepository.findById(newSessionId1)).isNotNull();
		assertThat(this.sessionRepository.findById(newSessionId2)).isNull();
		assertThat(this.sessionRepository.findById(originalSessionId)).isNull();
	}

	@Test
	void deleteById_ValidSession_ShouldDeleteSession() {
		ArcusSession session = createAndSaveSession(Instant.now());
		this.sessionRepository.deleteById(session.getId());
		assertThat(this.sessionRepository.findById(session.getId())).isNull();
	}

	@Test
	void deleteById_DeletedSession_ShouldDoNothing() {
		ArcusSession session = createAndSaveSession(Instant.now());
		this.sessionRepository.deleteById(session.getId());
		this.sessionRepository.deleteById(session.getId());
		assertThat(this.sessionRepository.findById(session.getId())).isNull();
	}

	@Test
	void deleteById_NonexistentSession_ShouldDoNothing() {
		String sessionId = UUID.randomUUID().toString();
		this.sessionRepository.deleteById(sessionId);
		assertThat(this.sessionRepository.findById(sessionId)).isNull();
	}

	@Test
	void setMaxInactiveIntervalNegative() {
		ArcusSession session = this.sessionRepository.createSession();
		session.setMaxInactiveInterval(Duration.ofSeconds(-1));

		this.sessionRepository.save(session);

		ArcusSession loaded = this.sessionRepository.findById(session.getId());
		assertThat(session.getMaxInactiveInterval()).isEqualTo(Duration.ofSeconds(-1));
		assertThat(loaded).isNotNull();
		assertThat(loaded.getMaxInactiveInterval()).isEqualTo(Duration.ofSeconds(-1));
	}

	@Test
	void setMaxInactiveIntervalZero() {
		ArcusSession session = this.sessionRepository.createSession();
		session.setMaxInactiveInterval(Duration.ofSeconds(0));

		this.sessionRepository.save(session);

		ArcusSession loaded = this.sessionRepository.findById(session.getId());
		assertThat(loaded).isNull();
	}

	@Test
	void setMaxInactiveIntervalPositive() throws ExecutionException, InterruptedException {
		ArcusSession session = this.sessionRepository.createSession();
		session.setMaxInactiveInterval(Duration.ofSeconds(60));

		this.sessionRepository.save(session);

		ArcusSession loaded = this.sessionRepository.findById(session.getId());
		assertThat(loaded).isNotNull();
		CollectionAttributes attrForSession =
				this.arcusClientPool.asyncGetAttr(this.sessionRepository.getSessionKey(session.getId())).get();
		assertNotNull(attrForSession);
		assertTrue(attrForSession.getExpireTime() > 0);
	}

	@Test
	void setMaxInactiveIntervalOneMillis() {
		ArcusSession session = this.sessionRepository.createSession();
		session.setMaxInactiveInterval(Duration.ofMillis(1));

		this.sessionRepository.save(session);

		ArcusSession loaded = this.sessionRepository.findById(session.getId());
		assertThat(loaded).isNull();
	}

	private ArcusSession createAndSaveSession(Instant lastAccessedTime) {
		ArcusSession session = this.sessionRepository.createSession();
		session.setLastAccessedTime(lastAccessedTime);
		session.setAttribute("attribute1", "value1");
		this.sessionRepository.save(session);
		return this.sessionRepository.findById(session.getId());
	}

	private static void updateSession(ArcusSession session, Instant lastAccessedTime, String attributeName,
									  Object attributeValue) {
		session.setLastAccessedTime(lastAccessedTime);
		session.setAttribute(attributeName, attributeValue);
	}

	@Configuration
	@EnableArcusHttpSession
	static class Config extends BaseConfig {

	}

}
