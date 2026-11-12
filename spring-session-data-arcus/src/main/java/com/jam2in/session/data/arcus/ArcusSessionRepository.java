package com.jam2in.session.data.arcus;

import net.spy.memcached.ArcusClientPool;
import org.springframework.session.MapSession;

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
	 */
	public ArcusSessionRepository(ArcusClientPool arcusClientPool) {
		super(arcusClientPool);
	}

	@Override
	protected ArcusSession createSession(MapSession cached, boolean isNew) {
		return new ArcusSession(cached, isNew);
	}

	@Override
	public ArcusSession findById(String sessionId) {
		ArcusSession session = getSession(sessionId, true);
		if (session != null && session.isExpired()) {
			deleteById(sessionId);
			return null;
		}
		return session;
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
