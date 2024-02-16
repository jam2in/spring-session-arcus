package com.jam2in.session.data.arcus;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.collection.CollectionAttributes;
import net.spy.memcached.collection.CollectionOverflowAction;
import net.spy.memcached.internal.CollectionFuture;
import net.spy.memcached.internal.OperationFuture;
import net.spy.memcached.ops.CollectionOperationStatus;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.session.*;
import org.springframework.session.events.SessionCreatedEvent;
import org.springframework.session.events.SessionDeletedEvent;
import org.springframework.session.events.SessionExpiredEvent;
import org.springframework.util.Assert;
import org.springframework.util.CollectionUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.function.BiFunction;

public class ArcusIndexedSessionRepository implements FindByIndexNameSessionRepository<ArcusIndexedSessionRepository.ArcusSession> {

	private static final Log logger = LogFactory.getLog(ArcusIndexedSessionRepository.class);

	private static final String SPRING_SECURITY_CONTEXT = "SPRING_SECURITY_CONTEXT";

	/**
	 * The default prefix for each key used by the sessions.
	 */
	public static final String DEFAULT_PREFIX = "spring:session";

	private final ArcusClientPool arcusClientPool;

	private final ArcusSessionSerializer arcusSessionSerializer;
	/**
	 * The namespace for every key used by Spring Session in Arcus.
	 */
	private String prefix = DEFAULT_PREFIX + ":";

	private ApplicationEventPublisher eventPublisher = event -> {
	};

	private Duration defaultMaxInactiveInterval = Duration.ofSeconds(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS);

	private IndexResolver<Session> indexResolver = new DelegatingIndexResolver<>(new PrincipalNameIndexResolver<>());

	private FlushMode flushMode = FlushMode.ON_SAVE;

	private SaveMode saveMode = SaveMode.ON_SET_ATTRIBUTE;

	private SessionIdGenerator sessionIdGenerator = UuidSessionIdGenerator.getInstance();

	private BiFunction<String, Map<String, Object>, MapSession> arcusSessionMapper = new ArcusSessionMapper();

	/**
	 * Creates a new instance. For an example, refer to the class level javadoc.
	 *
	 * @param arcusClientPool the {@link net.spy.memcached.ArcusClientPool} to use for managing the
	 *                        sessions. Cannot be null.
	 */
	public ArcusIndexedSessionRepository(ArcusClientPool arcusClientPool, ObjectMapper objectMapper) {
		Assert.notNull(arcusClientPool, "arcusClientPool cannot be null");
		this.arcusClientPool = arcusClientPool;
		if (objectMapper == null) {
			objectMapper = new ObjectMapper();
		}
		this.arcusSessionSerializer = new ArcusSessionSerializer(objectMapper);
	}

	/**
	 * Sets the {@link ApplicationEventPublisher} that is used to publish
	 * {@link org.springframework.session.events.SessionDestroyedEvent}. The default is to not publish a
	 * {@link org.springframework.session.events.SessionDestroyedEvent}.
	 *
	 * @param applicationEventPublisher the {@link ApplicationEventPublisher} that is used
	 *                                  to publish {@link org.springframework.session.events.SessionDestroyedEvent}. Cannot be null.
	 */
	public void setApplicationEventPublisher(ApplicationEventPublisher applicationEventPublisher) {
		Assert.notNull(applicationEventPublisher, "applicationEventPublisher cannot be null");
		this.eventPublisher = applicationEventPublisher;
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
	 * Set the {@link IndexResolver} to use.
	 *
	 * @param indexResolver the index resolver
	 */
	public void setIndexResolver(IndexResolver<Session> indexResolver) {
		Assert.notNull(indexResolver, "indexResolver cannot be null");
		this.indexResolver = indexResolver;
	}

	/**
	 * Sets the flush mode. Default flush mode is {@link FlushMode#ON_SAVE}.
	 *
	 * @param flushMode the flush mode
	 */
	public void setFlushMode(FlushMode flushMode) {
		Assert.notNull(flushMode, "flushMode cannot be null");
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
	public void save(ArcusSession session) {
		session.save();
	}

	@Override
	public ArcusSession findById(String id) {
		return getSession(id, false);
	}

	@Override
	public Map<String, ArcusSession> findByIndexNameAndIndexValue(String indexName, String indexValue) {
		if (!PRINCIPAL_NAME_INDEX_NAME.equals(indexName)) {
			return Collections.emptyMap();
		}
		String principalKey = getPrincipalKey(indexValue);

		Set<Object> sessionIds;
		CollectionFuture<Set<Object>> future = this.arcusClientPool.asyncSopGet(principalKey, 0, false, false);
		try {
			sessionIds = future.get();
		} catch (Exception e) {
			future.cancel(true);
			if (e instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			throw new RuntimeException(e);

		}

		if (sessionIds == null) {
			return Collections.emptyMap();
		}
		Map<String, ArcusSession> sessions = new HashMap<>(sessionIds.size());
		for (Object id : sessionIds) {
			ArcusSession session = findById((String) id);
			if (session != null) {
				sessions.put(session.getId(), session);
			} else {
				removeSessionIdFromIndex(principalKey, (String) id);
			}
		}
		return sessions;
	}

	/**
	 * Gets the session.
	 *
	 * @param id           the session id
	 * @param allowExpired if true, will also include expired sessions that have not been
	 *                     deleted. If false, will ensure expired sessions are not returned.
	 * @return the Arcus session
	 */
	private ArcusSession getSession(String id, boolean allowExpired) {
		String key = getSessionKey(id);
		Map<String, Object> entries;
		CollectionFuture<Map<String, Object>> future = this.arcusClientPool.asyncMopGet(key, false, false);
		try {
			entries = arcusSessionSerializer.deserializeMap(future.get());
		} catch (InterruptedException | ExecutionException e) {
			future.cancel(true);
			if (e instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			throw new RuntimeException(e);
		}

		if (CollectionUtils.isEmpty(entries)) {
			return null;
		}

		// TODO: handleExpired 처리 필요
		MapSession loaded = this.arcusSessionMapper.apply(id, entries);
		if (loaded == null || (!allowExpired && loaded.isExpired())) {
			return null;
		}

		return new ArcusSession(loaded, false);
	}

	@Override
	public void deleteById(String sessionId) {
		ArcusSession session = getSession(sessionId, true);
		if (session == null) {
			return;
		}

		cleanupPrincipalIndex(session);

		OperationFuture<Boolean> future = this.arcusClientPool.delete(getSessionKey(sessionId));
		Boolean succeed;
		try {
			succeed = future.get();
		} catch (Exception e) {
			future.cancel(true);
			if (e instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			throw new RuntimeException(e);
		}

		if (Boolean.FALSE.equals(succeed)) {
			throw new RuntimeException("Failed to delete session");
		}

		handleDeleted(session);
	}

	@Override
	public ArcusSession createSession() {
		MapSession cached = new MapSession(this.sessionIdGenerator);
		cached.setMaxInactiveInterval(this.defaultMaxInactiveInterval);
		ArcusSession session = new ArcusSession(cached, true);
		session.flushImmediateIfNecessary();
		handleCreated(session);
		return session;
	}

	private void cleanupPrincipalIndex(ArcusSession session) {
		String sessionId = session.getId();
		Map<String, String> indexes = ArcusIndexedSessionRepository.this.indexResolver.resolveIndexesFor(session);
		String principal = indexes.get(PRINCIPAL_NAME_INDEX_NAME);
		if (principal != null) {
			removeSessionIdFromIndex(getPrincipalKey(principal), sessionId);
		}
	}

	private void handleCreated(ArcusSession session) {
		publishEvent(new SessionCreatedEvent(this, session));
	}

	private void handleDeleted(ArcusSession session) {
		publishEvent(new SessionDeletedEvent(this, session));
	}

	private void handleExpired(ArcusSession session) {
		publishEvent(new SessionExpiredEvent(this, session));
	}

	private void publishEvent(ApplicationEvent event) {
		try {
			this.eventPublisher.publishEvent(event);
		} catch (Exception ex) {
			logger.error("Error publishing " + event + ".", ex);
		}
	}

	public void setArcusKeyPrefix(String prefix) {
		Assert.hasText(prefix, "prefix cannot be null or empty");
		this.prefix = prefix.trim() + ":";
	}

	/**
	 * Gets the Hash key for this session by prefixing it appropriately.
	 *
	 * @param sessionId the session id
	 * @return the Hash key for this session by prefixing it appropriately.
	 */
	String getSessionKey(String sessionId) {
		return this.prefix + "sessions:" + sessionId;
	}

	String getPrincipalKey(String principalName) {
		return this.prefix + "index:" + FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME + ":"
				+ principalName;
	}

	/**
	 * Gets the key for the specified session attribute.
	 *
	 * @param attributeName the attribute name
	 * @return the attribute key name
	 */
	static String getSessionAttrNameKey(String attributeName) {
		return ArcusSessionMapper.ATTRIBUTE_PREFIX + attributeName;
	}

	/**
	 * Set the {@link SessionIdGenerator} to use to generate session ids.
	 *
	 * @param sessionIdGenerator the {@link SessionIdGenerator} to use
	 * @since 3.2
	 */
	public void setSessionIdGenerator(SessionIdGenerator sessionIdGenerator) {
		Assert.notNull(sessionIdGenerator, "sessionIdGenerator cannot be null");
		this.sessionIdGenerator = sessionIdGenerator;
	}

	private void removeSessionIdFromIndex(String principalArcusKey, String sessionId) {
		CollectionFuture<Boolean> future = ArcusIndexedSessionRepository.this.arcusClientPool
				.asyncSopDelete(principalArcusKey, sessionId, false);
		try {
			Boolean succeed = future.get();
			if (succeed.equals(false)) {
				throw new RuntimeException("Failed to delete session id from principal index");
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
	 * An internal {@link org.springframework.session.Session} implementation used by this {@link org.springframework.session.SessionRepository}.
	 */
	final class ArcusSession implements Session {

		private final MapSession cached;

		private final Map<String, Object> delta = new HashMap<>();

		private boolean isNew;

		private String originalPrincipalName;

		private String originalSessionId;

		ArcusSession(MapSession cached, boolean isNew) {
			this.cached = cached;
			this.isNew = isNew;
			this.originalSessionId = cached.getId();
			Map<String, String> indexes = ArcusIndexedSessionRepository.this.indexResolver.resolveIndexesFor(this);
			this.originalPrincipalName = indexes.get(PRINCIPAL_NAME_INDEX_NAME);
			if (this.isNew) {
				this.delta.put(ArcusSessionMapper.CREATION_TIME_KEY, cached.getCreationTime().toEpochMilli());
				this.delta.put(ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY,
						(int) cached.getMaxInactiveInterval().getSeconds());
				this.delta.put(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, cached.getLastAccessedTime().toEpochMilli());
			}
			if (this.isNew || (ArcusIndexedSessionRepository.this.saveMode == SaveMode.ALWAYS)) {
				getAttributeNames().forEach(attributeName -> this.delta.put(getSessionAttrNameKey(attributeName),
						cached.getAttribute(attributeName)));
			}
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
		public boolean isExpired() {
			return this.cached.isExpired();
		}

		@Override
		public Instant getCreationTime() {
			return this.cached.getCreationTime();
		}

		@Override
		public String getId() {
			return this.cached.getId();
		}

		@Override
		public String changeSessionId() {
			String newSessionId = ArcusIndexedSessionRepository.this.sessionIdGenerator.generate();
			this.cached.setId(newSessionId);
			return newSessionId;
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
		public <T> T getAttribute(String attributeName) {
			T attributeValue = this.cached.getAttribute(attributeName);
			if (attributeValue != null &&
					ArcusIndexedSessionRepository.this.saveMode.equals(SaveMode.ON_GET_ATTRIBUTE)) {
				this.delta.put(getSessionAttrNameKey(attributeName), attributeValue);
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
			this.delta.put(getSessionAttrNameKey(attributeName), attributeValue);
			flushImmediateIfNecessary();
		}

		@Override
		public void removeAttribute(String attributeName) {
			setAttribute(attributeName, null);
		}

		private void flushImmediateIfNecessary() {
			if (ArcusIndexedSessionRepository.this.flushMode == FlushMode.IMMEDIATE) {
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
					collectionAttributes.setExpireTime((int) defaultMaxInactiveInterval.getSeconds());
					saveChangedSession(sessionIdKey, originalSession, collectionAttributes);

					if (this.originalPrincipalName != null) {
						String originalPrincipalArcusKey = getPrincipalKey(this.originalPrincipalName);
						removeSessionIdFromIndex(originalPrincipalArcusKey, this.originalSessionId);
						addSessionIdToIndex(originalPrincipalArcusKey, getId());
					}
				}
				this.originalSessionId = getId();
			}
		}

		private void saveChangedSession(String sessionIdKey, Map<String, Object> originalSession, CollectionAttributes collectionAttributes) {
			CollectionFuture<Map<Integer, CollectionOperationStatus>> insertFuture = ArcusIndexedSessionRepository.this
					.arcusClientPool.asyncMopPipedInsertBulk(sessionIdKey, originalSession, collectionAttributes);

			try {
				Map<Integer, CollectionOperationStatus> map = insertFuture.get();
				if (!map.isEmpty()) {
					throw new RuntimeException("Failed to change session id from " + this.originalSessionId + " to " + getId());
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
			CollectionFuture<Map<String, Object>> getFuture = ArcusIndexedSessionRepository.this
					.arcusClientPool.asyncMopGet(originalSessionIdKey, false, false);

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
			String sessionId = getId();
			CollectionAttributes collectionAttributes = new CollectionAttributes();
			int expireTime = (int) (Instant.ofEpochMilli(getLastAccessedTime().toEpochMilli())
					.plusSeconds(getMaxInactiveInterval().getSeconds()).toEpochMilli() / 1000);
			collectionAttributes.setExpireTime(expireTime);
			Map<String, Object> deltaMap = arcusSessionSerializer.serializeMap(this.delta);

			String key = getSessionKey(sessionId);
			if (this.isNew) {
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
						ArcusIndexedSessionRepository.this.arcusClientPool.asyncMopPipedUpdateBulk(key, deltaMap);
				CollectionFuture<Boolean> setAttrFuture = ArcusIndexedSessionRepository.this.arcusClientPool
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

			String principalSessionKey = getSessionAttrNameKey(
					FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME);
			String securityPrincipalSessionKey = getSessionAttrNameKey(SPRING_SECURITY_CONTEXT);
			if (this.delta.containsKey(principalSessionKey) || this.delta.containsKey(securityPrincipalSessionKey)) {
				if (this.originalPrincipalName != null) {
					String originalPrincipalArcusKey = getPrincipalKey(this.originalPrincipalName);
					removeSessionIdFromIndex(originalPrincipalArcusKey, sessionId);
				}
				Map<String, String> indexes = ArcusIndexedSessionRepository.this.indexResolver.resolveIndexesFor(this);
				String principal = indexes.get(PRINCIPAL_NAME_INDEX_NAME);
				this.originalPrincipalName = principal;
				if (principal != null) {
					String principalArcusKey = getPrincipalKey(principal);
					addSessionIdToIndex(principalArcusKey, sessionId);
				}
			}

			this.delta.clear();
		}

		private void addSessionIdToIndex(String principalArcusKey, String sessionId) {
			// TODO: CollectionAttributes 기본값 검토
			CollectionFuture<Boolean> future = ArcusIndexedSessionRepository.this.arcusClientPool
					.asyncSopInsert(principalArcusKey, sessionId,
							new CollectionAttributes(0, 4000L, CollectionOverflowAction.error));
			try {
				Boolean succeed = future.get();
				if (succeed.equals(false)) {
					throw new RuntimeException("Failed to add session id to principal index");
				}
			} catch (Exception e) {
				future.cancel(true);
				if (e instanceof InterruptedException) {
					Thread.currentThread().interrupt();
				}
				throw new RuntimeException(e);
			}
		}
	}

}
