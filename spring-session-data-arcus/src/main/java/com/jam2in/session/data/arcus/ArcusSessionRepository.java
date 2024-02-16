package com.jam2in.session.data.arcus;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.collection.CollectionAttributes;
import net.spy.memcached.internal.CollectionFuture;
import net.spy.memcached.internal.OperationFuture;
import net.spy.memcached.ops.CollectionOperationStatus;
import org.springframework.session.FlushMode;
import org.springframework.session.MapSession;
import org.springframework.session.SaveMode;
import org.springframework.session.Session;
import org.springframework.session.SessionIdGenerator;
import org.springframework.session.SessionRepository;
import org.springframework.session.UuidSessionIdGenerator;
import org.springframework.util.Assert;
import org.springframework.util.CollectionUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * A {@link org.springframework.session.SessionRepository} implementation that uses
 * {@link net.spy.memcached.ArcusClientPool} to store sessions is Arcus.
 * <p>
 * This implementation does not support publishing of session events.
 */
public class ArcusSessionRepository implements SessionRepository<ArcusSessionRepository.ArcusSession> {
	/**
	 * The default prefix for each key used by the sessions.
	 */
	public static final String DEFAULT_KEY_PREFIX = "spring:session";

	private final ArcusClientPool arcusClientPool;

	private final ArcusSessionSerializer arcusSessionSerializer;

	private final BiFunction<String, Map<String, Object>, MapSession> arcusSessionMapper = new ArcusSessionMapper();

	private Duration defaultMaxInactiveInterval = Duration.ofSeconds(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS);

	private String keyPrefix = DEFAULT_KEY_PREFIX + ":";

	private FlushMode flushMode = FlushMode.ON_SAVE;

	private SaveMode saveMode = SaveMode.ON_SET_ATTRIBUTE;

	private SessionIdGenerator sessionIdGenerator = UuidSessionIdGenerator.getInstance();

	/**
	 * Create a new {@link ArcusSessionRepository} instance.
	 *
	 * @param arcusClientPool the {@link net.spy.memcached.ArcusClientPool} to use
	 * @param objectMapper    the {@link com.fasterxml.jackson.databind.ObjectMapper} to Serialize and Deserialize
	 */
	public ArcusSessionRepository(ArcusClientPool arcusClientPool, ObjectMapper objectMapper) {
		Assert.notNull(arcusClientPool, "arcusClientPool cannot be null");
		this.arcusClientPool = arcusClientPool;
		if (objectMapper == null) {
			objectMapper = new ObjectMapper();
		}
		this.arcusSessionSerializer = new ArcusSessionSerializer(objectMapper);
	}

	/**
	 * Set the maximum inactive interval in seconds between requests before newly created
	 * sessions will be invalidated. A negative time indicates that the session will never
	 * time out. The default is 30 minutes.
	 *
	 * @param defaultMaxInactiveInterval the default maxInactiveInterval
	 */
	public void setDefaultMaxInactiveInterval(Duration defaultMaxInactiveInterval) {
		Assert.notNull(defaultMaxInactiveInterval, "defaultMaxInactiveInterval must not be null");
		this.defaultMaxInactiveInterval = defaultMaxInactiveInterval;
	}

	/**
	 * Set the Arcus key prefix.
	 *
	 * @param prefix the Arcus key prefix
	 */
	public void setArcusKeyPrefix(String prefix) {
		Assert.hasText(prefix, "prefix must not be empty");
		this.keyPrefix = prefix.trim() + ":";
	}

	/**
	 * Set the flush mode.
	 *
	 * @param flushMode the flush mode
	 */
	public void setFlushMode(FlushMode flushMode) {
		Assert.notNull(flushMode, "flushMode must not be null");
		this.flushMode = flushMode;
	}

	/**
	 * Set the save mode.
	 *
	 * @param saveMode the save mode
	 */
	public void setSaveMode(SaveMode saveMode) {
		Assert.notNull(saveMode, "saveMode must not be null");
		this.saveMode = saveMode;
	}

	@Override
	public ArcusSession createSession() {
		MapSession cached = new MapSession(this.sessionIdGenerator);
		cached.setMaxInactiveInterval(this.defaultMaxInactiveInterval);
		ArcusSession session = new ArcusSession(cached, true);
		session.flushImmediateIfNecessary();
		return session;
	}

	@Override
	public void save(ArcusSession session) {
		if (!session.isNew) {
			String key = getSessionKey(session.hasChangedSessionId() ? session.originalSessionId : session.getId());
			Boolean sessionExists;
			CollectionFuture<CollectionAttributes> future = this.arcusClientPool.asyncGetAttr(key);
			try {
				sessionExists = future.get() != null;
			} catch (Exception e) {
				future.cancel(true);
				if (e instanceof InterruptedException) {
					Thread.currentThread().interrupt();
				}
				throw new RuntimeException(e);
			}

			if (Boolean.FALSE.equals(sessionExists)) {
				throw new IllegalStateException("Session was invalidated");
			}
		}
		session.save();
	}


	@Override
	public ArcusSession findById(String sessionId) {
		String key = getSessionKey(sessionId);
		Map<String, Object> entries;
		CollectionFuture<Map<String, Object>> future = this.arcusClientPool.asyncMopGet(key, false, false);

		try {
			entries = future.get();
		} catch (Exception e) {
			future.cancel(true);
			if (e instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			throw new RuntimeException(e);
		}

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

	@Override
	public void deleteById(String sessionId) {
		String key = getSessionKey(sessionId);
		OperationFuture<Boolean> future = this.arcusClientPool.delete(key);
		try {
			Boolean b = future.get();
			if (Boolean.FALSE.equals(b)) {
				throw new RuntimeException("Failed to delete session: " + sessionId);
			}
		} catch (Exception e) {
			future.cancel(true);
			if (e instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			throw new RuntimeException(e);
		}
	}

	/**
	 * @return the {@link net.spy.memcached.ArcusClientPool} used for sessions.
	 */
	public ArcusClientPool getArcusClientPool() {
		return this.arcusClientPool;
	}

	private String getSessionKey(String sessionId) {
		return this.keyPrefix + "sessions:" + sessionId;
	}

	private static String getAttributeKey(String attributeName) {
		return ArcusSessionMapper.ATTRIBUTE_PREFIX + attributeName;
	}

	public void setSessionIdGenerator(SessionIdGenerator sessionIdGenerator) {
		Assert.notNull(sessionIdGenerator, "sessionIdGenerator cannot be null");
		this.sessionIdGenerator = sessionIdGenerator;
	}

	/**
	 * An internal {@link org.springframework.session.Session} implementation
	 * used by this {@link org.springframework.session.SessionRepository}.
	 */
	final class ArcusSession implements Session {

		private final MapSession cached;

		private final Map<String, Object> delta = new HashMap<>();

		private boolean isNew;

		private String originalSessionId;

		ArcusSession(MapSession cached, boolean isNew) {
			this.cached = cached;
			this.isNew = isNew;
			this.originalSessionId = cached.getId();
			if (this.isNew) {
				this.delta.put(ArcusSessionMapper.CREATION_TIME_KEY, cached.getCreationTime().toEpochMilli());
				this.delta.put(ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY,
						(int) cached.getMaxInactiveInterval().getSeconds());
				this.delta.put(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, cached.getLastAccessedTime().toEpochMilli());
			}
			if (this.isNew || (ArcusSessionRepository.this.saveMode == SaveMode.ALWAYS)) {
				getAttributeNames().forEach(attributeName -> this.delta.put(getAttributeKey(attributeName),
						cached.getAttribute(attributeName)));
			}
		}

		@Override
		public String getId() {
			return this.cached.getId();
		}

		@Override
		public String changeSessionId() {
			String newSessionId = ArcusSessionRepository.this.sessionIdGenerator.generate();
			this.cached.setId(newSessionId);
			return newSessionId;
		}

		@Override
		public <T> T getAttribute(String attributeName) {
			T attributeValue = this.cached.getAttribute(attributeName);
			if (attributeValue != null && ArcusSessionRepository.this.saveMode.equals(SaveMode.ON_GET_ATTRIBUTE)) {
				this.delta.put(getAttributeKey(attributeName), attributeValue);
			}
			return attributeValue;
		}

		@Override
		public Set<String> getAttributeNames() {
			return this.cached.getAttributeNames();
		}

		@Override
		public void setAttribute(String attributeName, Object attributeValue) {
			this.cached.setAttribute(attributeName, attributeValue);
			this.delta.put(getAttributeKey(attributeName), attributeValue);
			flushImmediateIfNecessary();
		}

		@Override
		public void removeAttribute(String attributeName) {
			setAttribute(attributeName, null);
		}

		@Override
		public Instant getCreationTime() {
			return this.cached.getCreationTime();
		}

		@Override
		public void setLastAccessedTime(Instant lastAccessedTime) {
			this.cached.setLastAccessedTime(lastAccessedTime);
			this.delta.put(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, getLastAccessedTime().toEpochMilli());
			flushImmediateIfNecessary();
		}

		@Override
		public Instant getLastAccessedTime() {
			return this.cached.getLastAccessedTime();
		}

		@Override
		public void setMaxInactiveInterval(Duration interval) {
			this.cached.setMaxInactiveInterval(interval);
			this.delta.put(ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, (int) getMaxInactiveInterval().getSeconds());
			flushImmediateIfNecessary();
		}

		@Override
		public Duration getMaxInactiveInterval() {
			return this.cached.getMaxInactiveInterval();
		}

		@Override
		public boolean isExpired() {
			return this.cached.isExpired();
		}

		private void flushImmediateIfNecessary() {
			if (ArcusSessionRepository.this.flushMode == FlushMode.IMMEDIATE) {
				save();
			}
		}

		private boolean hasChangedSessionId() {
			return !getId().equals(this.originalSessionId);
		}

		private void save() {
			saveChangeSessionId();
			saveDelta();
			if (this.isNew) {
				this.isNew = false;
			}
		}

		private void saveChangeSessionId() {
			if (hasChangedSessionId()) {
				if (!this.isNew) {
					String originalSessionIdKey = getSessionKey(this.originalSessionId);
					String sessionIdKey = getSessionKey(getId());

					Map<String, Object> originalSession = getOriginalSession(originalSessionIdKey);

					// set new session id to original session
					CollectionAttributes collectionAttributes = new CollectionAttributes();
					int expireTime = (int) (Instant.ofEpochMilli(getLastAccessedTime().toEpochMilli())
							.plusSeconds(getMaxInactiveInterval().getSeconds()).toEpochMilli() / 1000);
					collectionAttributes.setExpireTime(expireTime);
					saveChangedSession(sessionIdKey, originalSession, collectionAttributes);
				}
				this.originalSessionId = getId();
			}
		}

		private void saveChangedSession(String sessionIdKey, Map<String, Object> originalSession,
										CollectionAttributes collectionAttributes) {
			CollectionFuture<Map<Integer, CollectionOperationStatus>> insertFuture = ArcusSessionRepository.this
					.arcusClientPool.asyncMopPipedInsertBulk(sessionIdKey, originalSession, collectionAttributes);

			try {
				Map<Integer, CollectionOperationStatus> map = insertFuture.get();
				if (!map.isEmpty()) {
					throw new RuntimeException("Failed to change session id because insertion failed");
				}
			} catch (Exception e) {
				insertFuture.cancel(true);
				if (e instanceof InterruptedException) {
					Thread.currentThread().interrupt();
				}
				throw new RuntimeException(e);
			}
		}

		private Map<String, Object> getOriginalSession(String originalSessionIdKey) {
			CollectionFuture<Map<String, Object>> getFuture = ArcusSessionRepository.this
					.arcusClientPool.asyncMopGet(originalSessionIdKey, true, false);

			Map<String, Object> originalSession;
			try {
				originalSession = getFuture.get();
			} catch (Exception e) {
				getFuture.cancel(true);
				if (e instanceof InterruptedException) {
					Thread.currentThread().interrupt();
				}
				throw new RuntimeException(e);
			}
			if (originalSession == null) {
				throw new RuntimeException("no session data from session id: " + this.originalSessionId);
			}
			return originalSession;
		}

		private void saveDelta() {
			if (this.delta.isEmpty()) {
				return;
			}
			String key = getSessionKey(getId());
			ArcusSession session = findById(getId());

			CollectionAttributes collectionAttributes = new CollectionAttributes();
			int expireTime = (int) (Instant.ofEpochMilli(getLastAccessedTime().toEpochMilli())
					.plusSeconds(getMaxInactiveInterval().getSeconds()).toEpochMilli() / 1000);
			collectionAttributes.setExpireTime(expireTime);
			Map<String, Object> deltaMap = arcusSessionSerializer.serializeMap(this.delta);

			if (session == null) {
				// if there's no session yet, create new session
				CollectionFuture<Map<Integer, CollectionOperationStatus>> future =
						arcusClientPool.asyncMopPipedInsertBulk(key, deltaMap, collectionAttributes);

				Map<Integer, CollectionOperationStatus> map;
				try {
					map = future.get();
				} catch (Exception e) {
					future.cancel(true);
					if (e instanceof InterruptedException) {
						Thread.currentThread().interrupt();
					}
					throw new RuntimeException(e);
				}

				if (!CollectionUtils.isEmpty(map)) {
					throw new RuntimeException("Failed to save session");
				}
			} else {
				// update original session
				CollectionFuture<Map<Integer, CollectionOperationStatus>> updateFuture =
						ArcusSessionRepository.this.arcusClientPool.asyncMopPipedUpdateBulk(key, deltaMap);
				CollectionFuture<Boolean> setAttrFuture = ArcusSessionRepository.this.arcusClientPool
						.asyncSetAttr(key, collectionAttributes);
				try {
					Map<Integer, CollectionOperationStatus> map = updateFuture.get();
					if (!CollectionUtils.isEmpty(map)) {
						throw new RuntimeException("Failed to update session data: " + map);
					}
				} catch (Exception e) {
					updateFuture.cancel(true);
					if (e instanceof InterruptedException) {
						Thread.currentThread().interrupt();
					}
					throw new RuntimeException(e);
				}

				try {
					Boolean b = setAttrFuture.get();
					if (Boolean.FALSE.equals(b)) {
						throw new RuntimeException("Failed to update session attribute");
					}
				} catch (Exception e) {
					setAttrFuture.cancel(true);
					if (e instanceof InterruptedException) {
						Thread.currentThread().interrupt();
					}
					throw new RuntimeException(e);
				}
			}

			this.delta.clear();
		}
	}
}
