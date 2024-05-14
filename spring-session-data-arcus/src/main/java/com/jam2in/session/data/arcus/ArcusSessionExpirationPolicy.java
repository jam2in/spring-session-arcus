package com.jam2in.session.data.arcus;

import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.collection.CollectionAttributes;
import net.spy.memcached.collection.CollectionOverflowAction;
import net.spy.memcached.collection.CollectionResponse;
import net.spy.memcached.internal.CollectionFuture;
import net.spy.memcached.internal.OperationFuture;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.session.Session;
import org.springframework.util.CollectionUtils;

import java.util.Calendar;
import java.util.Date;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * A strategy for expiring {@link com.jam2in.session.data.arcus.ArcusIndexedSessionRepository.ArcusSession} instances.
 * If Arcus session is expired and removed from the Arcus server,
 * {@link org.springframework.session.events.SessionExpiredEvent} cannot be published with the session information.
 * In order to ensure expired session events are processed properly, the expiration(rounded to the nearest minute) is
 * mapped to all the sessions that expire at that time.
 * The sessions for the previous minute are the expired sessions from the Arcus server.
 */
final class ArcusSessionExpirationPolicy {
	private static final Log logger = LogFactory.getLog(ArcusSessionExpirationPolicy.class);

	private final ArcusClientPool arcusClientPool;

	private final Function<Long, String> lookupExpirationKey;

	private final UnaryOperator<String> lookupSessionKey;

	private final Consumer<String> handleExpiredEvent;

	ArcusSessionExpirationPolicy(ArcusClientPool arcusClientPool,
								 Function<Long, String> lookupExpirationKey, UnaryOperator<String> lookupSessionKey,
								 Consumer<String> handleExpiredEvent) {
		this.arcusClientPool = arcusClientPool;
		this.lookupExpirationKey = lookupExpirationKey;
		this.lookupSessionKey = lookupSessionKey;
		this.handleExpiredEvent = handleExpiredEvent;
	}

	void onDelete(Session session) {
		long toExpire = roundUpToNextMinute(expiresInMillis(session));
		String expireKey = getExpirationKey(toExpire);

		removeExpirationKey(expireKey, session.getId());
	}

	private void removeExpirationKey(String expireKey, String entryToRemove) {
		CollectionFuture<Boolean> future = arcusClientPool.asyncSopDelete(expireKey, entryToRemove, true);
		try {
			Boolean b = future.get();
			if (Boolean.FALSE.equals(b)) {
				throw new RuntimeException("Failed to delete the expiration key for session: " + entryToRemove);
			}
		} catch (ExecutionException | InterruptedException e) {
			future.cancel(true);
			if (e instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			logger.error("Failed to delete the expiration key for session: " + entryToRemove, e);
			throw new RuntimeException(e);
		}
	}

	void onExpirationUpdated(Long originalExpirationTimeInMilli, Session session) {
		long toExpire = roundUpToNextMinute(expiresInMillis(session));
		String sessionId = session.getId();

		if (originalExpirationTimeInMilli != null) {
			long originalRoundedUp = roundUpToNextMinute(originalExpirationTimeInMilli);
			if (toExpire != originalRoundedUp) {
				String expireKey = getExpirationKey(originalRoundedUp);
				removeExpirationKey(expireKey, sessionId);
			}
		}

		long sessionExpireInSeconds = session.getMaxInactiveInterval().getSeconds();

		if (sessionExpireInSeconds <= 0) {
			// If maxInactiveInternal is negative, the session never expires.
			// And if maxInactiveInterval is 0, the session should be removed immediately.
			// Therefore, the expiration key should not be added.
			return;
		}

		String expireKey = getExpirationKey(toExpire);
		int fiveMinutesAfterExpires = (int) (sessionExpireInSeconds + TimeUnit.MINUTES.toSeconds(5));
		addExpirationKey(expireKey, sessionId, fiveMinutesAfterExpires);
	}

	private void addExpirationKey(String expireKey, String expireSessionId, int expiresInMillis) {
		// TODO: set size should be changed
		CollectionFuture<Boolean> future = arcusClientPool.asyncSopInsert(expireKey, expireSessionId,
				new CollectionAttributes(expiresInMillis, 4000L, CollectionOverflowAction.error));
		try {
			Boolean b = future.get();
			if (Boolean.FALSE.equals(b) && future.getOperationStatus().getResponse()
					.equals(CollectionResponse.OVERFLOWED)) {
				throw new RuntimeException("Failed to add the expiration key: " + expireSessionId);
			}
		} catch (ExecutionException | InterruptedException e) {
			future.cancel(true);
			if (e instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			logger.error("Failed to add the expiration key: " + expireSessionId, e);
			throw new RuntimeException(e);
		}
	}

	String getExpirationKey(long expires) {
		return this.lookupExpirationKey.apply(expires);
	}

	String getSessionKey(String sessionId) {
		return this.lookupSessionKey.apply(sessionId);
	}

	void cleanExpiredSessions() {
		long now = System.currentTimeMillis();
		long prevMin = roundDownMinute(now);

		if (logger.isDebugEnabled()) {
			logger.debug("Cleaning up sessions expiring at " + new Date(prevMin));
		}

		String expirationKey = getExpirationKey(prevMin);
		CollectionFuture<Set<Object>> future = arcusClientPool.asyncSopGet(expirationKey, 0, true, true);
		try {
			Set<Object> sessionsToExpire = future.get();
			if (!CollectionUtils.isEmpty(sessionsToExpire)) {
				for (Object sessionId : sessionsToExpire) {
					handleExpiredEvent.accept((String) sessionId);
					deleteSession(getSessionKey((String) sessionId));
				}
			}
		} catch (ExecutionException | InterruptedException e) {
			future.cancel(true);
			if (e instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			logger.error("Failed to get the expiration key from set", e);
		}
	}

	private void deleteSession(String sessionKey) {
		OperationFuture<Boolean> deleteFuture = arcusClientPool.delete(sessionKey);
		try {
			Boolean b = deleteFuture.get();
			if (Boolean.FALSE.equals(b)) {
				logger.error("Failed to delete session: " + sessionKey);
			}
		} catch (ExecutionException | InterruptedException e) {
			deleteFuture.cancel(true);
			if (e instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			logger.error("Failed to delete session: " + sessionKey, e);
		}
	}

	static long expiresInMillis(Session session) {
		int maxInactiveInSeconds = (int) session.getMaxInactiveInterval().getSeconds();
		long lastAccessedTimeInMillis = session.getLastAccessedTime().toEpochMilli();
		return lastAccessedTimeInMillis + TimeUnit.SECONDS.toMillis(maxInactiveInSeconds);
	}

	static long roundUpToNextMinute(long timeInMs) {
		Calendar date = Calendar.getInstance();
		date.setTimeInMillis(timeInMs);
		date.add(Calendar.MINUTE, 1);
		date.clear(Calendar.SECOND);
		date.clear(Calendar.MILLISECOND);
		return date.getTimeInMillis();
	}

	static long roundDownMinute(long timeInMs) {
		Calendar date = Calendar.getInstance();
		date.setTimeInMillis(timeInMs);
		date.clear(Calendar.SECOND);
		date.clear(Calendar.MILLISECOND);
		return date.getTimeInMillis();
	}
}
