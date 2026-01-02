package com.jam2in.session.data.arcus;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.spy.memcached.ArcusClientPool;
import org.springframework.session.MapSession;
import org.springframework.util.CollectionUtils;

import java.util.Map;

/**
 * A {@link org.springframework.session.SessionRepository} implementation that uses
 * {@link net.spy.memcached.ArcusClientPool} to store sessions in Arcus.
 * <p>
 * This implementation does not support publishing of session events.
 */
public class ArcusSessionRepository extends ArcusAbstractSessionRepository<ArcusSessionRepository.ArcusSession> {

	/**
	 * Create a new {@link ArcusSessionRepository} instance.
	 *
	 * @param arcusClientPool the {@link net.spy.memcached.ArcusClientPool} to use
	 * @param objectMapper    the {@link com.fasterxml.jackson.databind.ObjectMapper} to Serialize and Deserialize
	 */
	public ArcusSessionRepository(ArcusClientPool arcusClientPool, ObjectMapper objectMapper) {
		super(arcusClientPool, objectMapper);
	}

	@Override
	protected ArcusSession createSession(MapSession cached, boolean isNew) {
		return new ArcusSession(cached, isNew);
	}

	@Override
	public ArcusSession findById(String sessionId) {
		String key = getSessionKey(sessionId);
		Map<String, Object> entries = getSession(key);
		if (CollectionUtils.isEmpty(entries)) {
			return null;
		}

		MapSession session = arcusSessionMapper.apply(sessionId, arcusSessionSerializer.deserializeMap(entries));
		if (session == null || session.isExpired()) {
			deleteById(sessionId);
			return null;
		}

		return new ArcusSession(session, false);
	}

	/**
	 * An internal {@link org.springframework.session.Session} implementation
	 * used by this {@link org.springframework.session.SessionRepository}.
	 */
	final class ArcusSession extends ArcusAbstractSessionRepository<ArcusSessionRepository.ArcusSession>.ArcusSession {

		ArcusSession(MapSession cached, boolean isNew) {
			super(cached, isNew);
		}

	}
}
