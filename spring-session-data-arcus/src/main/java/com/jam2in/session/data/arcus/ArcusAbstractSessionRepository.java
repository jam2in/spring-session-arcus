package com.jam2in.session.data.arcus;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.collection.CollectionAttributes;
import net.spy.memcached.collection.CollectionOverflowAction;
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
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiFunction;

/**
 * Abstract base class for Arcus-based {@link SessionRepository} implementations.
 * <p>
 * This class extracts common functionality from concrete implementations and provides
 * template methods and hooks for specialization. Subclasses can override hook methods
 * to add custom behavior such as index management.
 *
 * @param <S> the type of Session this repository manages, must extend {@link ArcusAbstractSessionRepository.ArcusSession}
 */
public abstract class ArcusAbstractSessionRepository<S extends ArcusAbstractSessionRepository<S>.ArcusSession>
		implements SessionRepository<S> {

	/**
	 * The default prefix for each key used by the sessions.
	 */
	public static final String DEFAULT_PREFIX = "spring_session";

	protected final ArcusClientPool arcusClientPool;

	protected final ArcusSessionSerializer arcusSessionSerializer;

	protected Duration defaultMaxInactiveInterval = Duration.ofSeconds(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS);

	protected String prefix = DEFAULT_PREFIX;

	protected FlushMode flushMode = FlushMode.ON_SAVE;

	protected SaveMode saveMode = SaveMode.ON_SET_ATTRIBUTE;

	protected SessionIdGenerator sessionIdGenerator = UuidSessionIdGenerator.getInstance();

	protected BiFunction<String, Map<String, Object>, MapSession> arcusSessionMapper = new ArcusSessionMapper();

	/**
	 * Create a new {@link ArcusAbstractSessionRepository} instance.
	 *
	 * @param arcusClientPool the {@link ArcusClientPool} to use
	 * @param objectMapper    the {@link ObjectMapper} to Serialize and Deserialize
	 */
	protected ArcusAbstractSessionRepository(ArcusClientPool arcusClientPool, ObjectMapper objectMapper) {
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
	public final void setDefaultMaxInactiveInterval(Duration defaultMaxInactiveInterval) {
		Assert.notNull(defaultMaxInactiveInterval, "defaultMaxInactiveInterval must not be null");
		this.defaultMaxInactiveInterval = defaultMaxInactiveInterval;
	}

	/**
	 * Set the Arcus key prefix.
	 *
	 * @param prefix the Arcus key prefix
	 */
	public final void setArcusKeyPrefix(String prefix) {
		Assert.hasText(prefix, "prefix cannot be null or empty");
		Assert.doesNotContain(prefix, ":", "prefix cannot contain ':'");
		this.prefix = prefix.trim();
	}

	/**
	 * Set the flush mode.
	 *
	 * @param flushMode the flush mode
	 */
	public final void setFlushMode(FlushMode flushMode) {
		Assert.notNull(flushMode, "flushMode must not be null");
		this.flushMode = flushMode;
	}

	/**
	 * Set the save mode.
	 *
	 * @param saveMode the save mode
	 */
	public final void setSaveMode(SaveMode saveMode) {
		Assert.notNull(saveMode, "saveMode must not be null");
		this.saveMode = saveMode;
	}

	/**
	 * Set the {@link SessionIdGenerator} to use to generate session ids.
	 *
	 * @param sessionIdGenerator the {@link SessionIdGenerator} to use
	 */
	public final void setSessionIdGenerator(SessionIdGenerator sessionIdGenerator) {
		Assert.notNull(sessionIdGenerator, "sessionIdGenerator cannot be null");
		this.sessionIdGenerator = sessionIdGenerator;
	}

	/**
	 * Set the session mapper used to convert Arcus map data to {@link MapSession}.
	 *
	 * @param arcusSessionMapper the arcus session mapper
	 */
	public final void setArcusSessionMapper(BiFunction<String, Map<String, Object>, MapSession> arcusSessionMapper) {
		Assert.notNull(arcusSessionMapper, "arcusSessionMapper cannot be null");
		this.arcusSessionMapper = arcusSessionMapper;
	}

	/**
	 * @return the {@link ArcusClientPool} used for sessions.
	 */
	public final ArcusClientPool getArcusClientPool() {
		return this.arcusClientPool;
	}

	@Override
	public final S createSession() {
		MapSession cached = new MapSession(this.sessionIdGenerator);
		cached.setMaxInactiveInterval(this.defaultMaxInactiveInterval);
		S session = this.createSession(cached, true);
		session.flushImmediateIfNecessary();
		return session;
	}

	/**
	 * Template method to create a repository-specific session instance.
	 * Subclasses must implement this to return their specific ArcusSession type.
	 *
	 * @param cached the cached MapSession
	 * @param isNew  whether this is a new session
	 * @return the created session instance
	 */
	protected abstract S createSession(MapSession cached, boolean isNew);

	@Override
	public final void save(S session) {
		session.save();
	}

	@Override
	public void deleteById(String sessionId) {
		String key = getSessionKey(sessionId);
		OperationFuture<Boolean> future = this.arcusClientPool.delete(key);
		Boolean succeed = getFromFuture(future);
		if (succeed == null) {
			throw new ArcusSystemException("Failed to delete session: " + sessionId);
		}
	}

	/**
	 * Gets the session data from Arcus.
	 *
	 * @param key the session key
	 * @return the session data map
	 */
	protected final Map<String, Object> getSession(String key) {
		CollectionFuture<Map<String, Object>> future = this.arcusClientPool
				.asyncMopGet(key, false, false);
		return getFromFuture(future);
	}

	/**
	 * Gets the session.
	 *
	 * @param id           the session id
	 * @param allowExpired if true, will also include expired sessions that have not been
	 *                     deleted. If false, will ensure expired sessions are not returned.
	 * @return the Arcus session
	 */
	protected S getSession(String id, boolean allowExpired) {
		String key = getSessionKey(id);
		return mapToArcusSession(id, allowExpired, getSession(key));
	}

	protected S mapToArcusSession(String id, boolean allowExpired, Map<String, Object> entries) {
		if (CollectionUtils.isEmpty(entries)) {
			return null;
		}

		entries = arcusSessionSerializer.deserializeMap(entries);
		MapSession loaded = this.arcusSessionMapper.apply(id, entries);
		if (loaded == null || (!allowExpired && loaded.isExpired())) {
			return null;
		}

		return createSession(loaded, false);
	}

	/**
	 * Gets the Arcus key for the given session ID.
	 *
	 * @param sessionId the session id
	 * @return the Arcus key
	 */
	protected String getSessionKey(String sessionId) {
		return this.prefix + ":" + sessionId;
	}

	/**
	 * Get the attribute key for storing session attributes in Arcus.
	 *
	 * @param attributeName the attribute name
	 * @return the attribute key
	 */
	protected static String getAttributeKey(String attributeName) {
		return ArcusSessionMapper.ATTRIBUTE_PREFIX + attributeName;
	}

	/**
	 * Retrieves a value from a Future with a fixed timeout.
	 *
	 * @param future the future to get value from
	 * @param <T>    the type of value
	 * @return the value from the future
	 * @throws ArcusSystemException if the operation fails or times out
	 */
	protected static <T> T getFromFuture(Future<T> future) {
		try {
			return future.get(1600, TimeUnit.MILLISECONDS);
		}
		catch (ExecutionException | InterruptedException | TimeoutException e) {
			future.cancel(true);
			if (e instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			throw new ArcusSystemException(e);
		}
	}

	/**
	 * An internal {@link Session} implementation used by this {@link SessionRepository}.
	 * This abstract class contains all common session logic. Subclasses can add
	 * additional fields and override hook methods for specialized behavior.
	 */
	public abstract class ArcusSession implements Session {

		protected final MapSession cached;

		protected final Map<String, Object> delta = new HashMap<>();

		protected boolean isNew;

		protected String originalSessionId;

		protected ArcusSession(MapSession cached, boolean isNew) {
			this.cached = cached;
			this.isNew = isNew;
			this.originalSessionId = cached.getId();
			if (this.isNew) {
				this.delta.put(ArcusSessionMapper.CREATION_TIME_KEY, cached.getCreationTime().toEpochMilli());
				this.delta.put(ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY,
						(int) cached.getMaxInactiveInterval().getSeconds());
				this.delta.put(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, cached.getLastAccessedTime().toEpochMilli());
			}
			if (this.isNew || (ArcusAbstractSessionRepository.this.saveMode == SaveMode.ALWAYS)) {
				getAttributeNames().forEach(attributeName ->
						this.delta.put(getAttributeKey(attributeName), cached.getAttribute(attributeName)));
			}
		}

		@Override
		public final String getId() {
			return this.cached.getId();
		}

		@Override
		public final String changeSessionId() {
			String newSessionId = ArcusAbstractSessionRepository.this.sessionIdGenerator.generate();
			this.cached.setId(newSessionId);
			return newSessionId;
		}

		@Override
		public final <T> T getAttribute(String attributeName) {
			T attributeValue = this.cached.getAttribute(attributeName);
			if (attributeValue != null && ArcusAbstractSessionRepository.this.saveMode.equals(SaveMode.ON_GET_ATTRIBUTE)) {
				this.delta.put(getAttributeKey(attributeName), attributeValue);
			}
			return attributeValue;
		}

		@Override
		public final Set<String> getAttributeNames() {
			return this.cached.getAttributeNames();
		}

		@Override
		public final void setAttribute(String attributeName, Object attributeValue) {
			this.cached.setAttribute(attributeName, attributeValue);
			this.delta.put(getAttributeKey(attributeName), attributeValue);
			flushImmediateIfNecessary();
		}

		@Override
		public final void removeAttribute(String attributeName) {
			setAttribute(attributeName, null);
		}

		@Override
		public final Instant getCreationTime() {
			return this.cached.getCreationTime();
		}

		@Override
		public final void setLastAccessedTime(Instant lastAccessedTime) {
			this.cached.setLastAccessedTime(lastAccessedTime);
			this.delta.put(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, getLastAccessedTime().toEpochMilli());
			flushImmediateIfNecessary();
		}

		@Override
		public final Instant getLastAccessedTime() {
			return this.cached.getLastAccessedTime();
		}

		@Override
		public final void setMaxInactiveInterval(Duration interval) {
			this.cached.setMaxInactiveInterval(interval);
			this.delta.put(ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, (int) getMaxInactiveInterval().getSeconds());
			flushImmediateIfNecessary();
		}

		@Override
		public final Duration getMaxInactiveInterval() {
			return this.cached.getMaxInactiveInterval();
		}

		@Override
		public final boolean isExpired() {
			return this.cached.isExpired();
		}

		protected final void flushImmediateIfNecessary() {
			if (ArcusAbstractSessionRepository.this.flushMode == FlushMode.IMMEDIATE) {
				save();
			}
		}

		protected final void save() {
			saveChangeSessionId();
			saveDelta();
			if (this.isNew) {
				this.isNew = false;
			}
		}

		protected final void saveChangeSessionId() {
			if (!hasChangedSessionId()) {
				return;
			}

			if (!this.isNew) {
				String originalSessionIdKey = getSessionKey(this.originalSessionId);
				String sessionIdKey = getSessionKey(getId());

				Map<String, Object> originalSession = getOriginalSession(originalSessionIdKey);
				if (CollectionUtils.isEmpty(originalSession)) {
					cleanMissingSessionIndex(originalSessionId);
					throw new ArcusSystemException("no session data from session id: " + this.originalSessionId);
				}

				CollectionAttributes collectionAttributes = getCollectionAttributes();
				saveChangedSession(sessionIdKey, originalSession, collectionAttributes);
				removeOriginSession(originalSessionIdKey);

				moveSessionIdIndex(this.originalSessionId, getId());
			}
			this.originalSessionId = getId();
		}

		protected void moveSessionIdIndex(String oldSessionId, String newSessionId) {
			// No-op basically. ArcusIndexedSessionRepository should override this.
		}

		protected void cleanMissingSessionIndex(String originSessionId) {
			// No-op basically. ArcusIndexedSessionRepository should override this.
		}

		protected final boolean hasChangedSessionId() {
			return !getId().equals(this.originalSessionId);
		}

		protected final Map<String, Object> getOriginalSession(String originalSessionIdKey) {
			CollectionFuture<Map<String, Object>> future = ArcusAbstractSessionRepository.this
					.arcusClientPool.asyncMopGet(originalSessionIdKey, false, false);
			return getFromFuture(future);
		}

		protected final void saveChangedSession(String sessionIdKey, Map<String, Object> originalSession,
												CollectionAttributes collectionAttributes) {
			CollectionFuture<Map<Integer, CollectionOperationStatus>> insertFuture = ArcusAbstractSessionRepository.this
					.arcusClientPool.asyncMopPipedInsertBulk(sessionIdKey, originalSession, collectionAttributes);

			Map<Integer, CollectionOperationStatus> map = getFromFuture(insertFuture);
			if (!map.isEmpty()) {
				throw new ArcusSystemException("Failed to change session id from " + this.originalSessionId
						+ " to " + getId() + ": " + map.values());
			}
		}

		protected final void removeOriginSession(String originalSessionIdKey) {
			getFromFuture(ArcusAbstractSessionRepository.this.arcusClientPool.delete(originalSessionIdKey));
		}

		protected final void saveDelta() {
			if (this.delta.isEmpty()) {
				return;
			}
			String key = getSessionKey(getId());
			Map<String, Object> session = getSession(key);

			CollectionAttributes collectionAttributes = getCollectionAttributes();

			// if there's no session yet, create new session
			if (CollectionUtils.isEmpty(session)) {
				Map<String, Object> toCreate = new HashMap<>();
				delta.forEach((k, v) -> {
					if (v != null) {
						toCreate.put(k, v);
					}
				});

				if (!toCreate.isEmpty()) {
					CollectionFuture<Map<Integer, CollectionOperationStatus>> future =
							arcusClientPool.asyncMopPipedInsertBulk(key,
									arcusSessionSerializer.serializeMap(toCreate), collectionAttributes);

					Map<Integer, CollectionOperationStatus> map = getFromFuture(future);
					if (!CollectionUtils.isEmpty(map)) {
						throw new ArcusSystemException("Failed to save session data: " + map.values());
					}
				}
			} else {
				// update original session
				Map<String, Object> toInsert = new HashMap<>();
				Map<String, Object> toUpdate = new HashMap<>();
				List<String> toDelete = new ArrayList<>();
				delta.forEach((key1, value) -> {
					if (session.containsKey(key1)) {
						if (value == null) {
							toDelete.add(key1);
						} else {
							toUpdate.put(key1, value);
						}
					} else if (value != null) {
						toInsert.put(key1, value);
					}
				});

				if (!toInsert.isEmpty()) {
					CollectionFuture<Map<Integer, CollectionOperationStatus>> future = ArcusAbstractSessionRepository.this
							.arcusClientPool.asyncMopPipedInsertBulk(key, arcusSessionSerializer.serializeMap(toInsert), collectionAttributes);
					Map<Integer, CollectionOperationStatus> map = getFromFuture(future);
					if (!CollectionUtils.isEmpty(map)) {
						throw new ArcusSystemException("Failed to insert session data: " + map);
					}
				}

				if (!toUpdate.isEmpty()) {
					CollectionFuture<Map<Integer, CollectionOperationStatus>> future = ArcusAbstractSessionRepository.this
							.arcusClientPool.asyncMopPipedUpdateBulk(key, arcusSessionSerializer.serializeMap(toUpdate));
					Map<Integer, CollectionOperationStatus> map = getFromFuture(future);
					if (!CollectionUtils.isEmpty(map)) {
						throw new ArcusSystemException("Failed to update session data: " + map);
					}
				}

				for (String mkey : toDelete) {
					CollectionFuture<Boolean> future = ArcusAbstractSessionRepository.this
							.arcusClientPool.asyncMopDelete(key, mkey, false);
					getFromFuture(future);
				}

				CollectionFuture<Boolean> setAttrFuture = ArcusAbstractSessionRepository.this.arcusClientPool
						.asyncSetAttr(key, collectionAttributes);
				Boolean succeed = getFromFuture(setAttrFuture);
				if (Boolean.FALSE.equals(succeed)) {
					throw new ArcusSystemException("Failed to update session attribute");
				}
			}

			saveSessionIdIndex(this.delta);

			this.delta.clear();
		}

		protected void saveSessionIdIndex(Map<String, Object> delta) {
			// No-op basically. ArcusIndexedSessionRepository should override this.
		}

		protected final CollectionAttributes getCollectionAttributes() {
			CollectionAttributes collectionAttributes = new CollectionAttributes();
			collectionAttributes.setOverflowAction(CollectionOverflowAction.error);
			if (getMaxInactiveInterval().isNegative()) {
				collectionAttributes.setExpireTime(0);
			} else {
				LocalDateTime sessionExpireTime = LocalDateTime.now(ZoneOffset.UTC)
						.plusSeconds(this.getMaxInactiveInterval().getSeconds());
				collectionAttributes.setExpireTime((int) sessionExpireTime.toEpochSecond(ZoneOffset.UTC));
			}
			return collectionAttributes;
		}
	}
}
