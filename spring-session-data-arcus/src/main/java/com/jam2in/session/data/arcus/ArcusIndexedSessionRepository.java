package com.jam2in.session.data.arcus;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.collection.CollectionAttributes;
import net.spy.memcached.collection.CollectionOverflowAction;
import net.spy.memcached.collection.CollectionResponse;
import net.spy.memcached.internal.CollectionFuture;
import net.spy.memcached.internal.OperationFuture;
import net.spy.memcached.ops.CollectionOperationStatus;
import net.spy.memcached.ops.StatusCode;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.session.DelegatingIndexResolver;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.FlushMode;
import org.springframework.session.IndexResolver;
import org.springframework.session.MapSession;
import org.springframework.session.PrincipalNameIndexResolver;
import org.springframework.session.SaveMode;
import org.springframework.session.Session;
import org.springframework.session.SessionIdGenerator;
import org.springframework.session.UuidSessionIdGenerator;
import org.springframework.session.events.SessionCreatedEvent;
import org.springframework.session.events.SessionDeletedEvent;
import org.springframework.session.events.SessionExpiredEvent;
import org.springframework.util.Assert;
import org.springframework.util.CollectionUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.function.BiFunction;

public class ArcusIndexedSessionRepository implements FindByIndexNameSessionRepository<ArcusIndexedSessionRepository.ArcusSession>, InitializingBean, DisposableBean {

	private static final Log logger = LogFactory.getLog(ArcusIndexedSessionRepository.class);

	private static final String SPRING_SECURITY_CONTEXT = "SPRING_SECURITY_CONTEXT";

	private static final Long PRINCIPAL_SET_SIZE = 4000L;

	/**
	 * The default prefix for each key used by the sessions.
	 */
	public static final String DEFAULT_PREFIX = "spring_session";

	/**
	 * The default cron expression used for expired session cleanup job.
	 */
	public static final String DEFAULT_CLEANUP_CRON = "0 * * * * *";

	private final ArcusClientPool arcusClientPool;

	private final ArcusSessionSerializer arcusSessionSerializer;

	private final ArcusSessionExpirationPolicy expirationPolicy;

	/**
	 * The prefix for every key used by Spring Session in Arcus.
	 * Does not contain colon (":") at the end. It will be added when getting the session key
	 * by {@link com.jam2in.session.data.arcus.ArcusIndexedSessionRepository#getSessionKey(String)}.
	 */
	private String prefix = DEFAULT_PREFIX;

	private ApplicationEventPublisher eventPublisher = event -> {
	};

	private Duration defaultMaxInactiveInterval = Duration.ofSeconds(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS);

	private IndexResolver<Session> indexResolver = new DelegatingIndexResolver<>(new PrincipalNameIndexResolver<>());

	private FlushMode flushMode = FlushMode.ON_SAVE;

	private SaveMode saveMode = SaveMode.ON_SET_ATTRIBUTE;

	private String cleanupCron = DEFAULT_CLEANUP_CRON;

	private ThreadPoolTaskScheduler taskScheduler;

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
		this.expirationPolicy = new ArcusSessionExpirationPolicy(arcusClientPool,
				this::getExpirationsKey, this::getSessionKey, this::handleExpired);
	}

	@Override
	public void afterPropertiesSet() {
		if (!Scheduled.CRON_DISABLED.equals(this.cleanupCron)) {
			this.taskScheduler = createTaskScheduler();
			this.taskScheduler.initialize();
			this.taskScheduler.schedule(this::cleanupExpiredSessions, new CronTrigger(this.cleanupCron));
		}
	}

	private ThreadPoolTaskScheduler createTaskScheduler() {
		ThreadPoolTaskScheduler taskScheduler = new ThreadPoolTaskScheduler();
		taskScheduler.setThreadNamePrefix("spring-session-");
		return taskScheduler;
	}

	@Override
	public void destroy() {
		if (this.taskScheduler != null) {
			this.taskScheduler.destroy();
		}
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

	/**
	 * Set the cleanup cron expression.
	 *
	 * @param cleanupCron the cleanup cron expression
	 * @see CronExpression
	 * @see Scheduled#CRON_DISABLED
	 */
	public void setCleanupCron(String cleanupCron) {
		Assert.notNull(cleanupCron, "cleanupCron must not be null");
		if (!Scheduled.CRON_DISABLED.equals(cleanupCron)) {
			Assert.isTrue(CronExpression.isValidExpression(cleanupCron), "cleanupCron must be valid");
		}
		this.cleanupCron = cleanupCron;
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
		CollectionFuture<Set<Object>> future = this.arcusClientPool.asyncSopGet(principalKey, 0, false, false);

		Set<Object> sessionIds = getFromFuture(future);
		if (sessionIds == null) {
			return Collections.emptyMap();
		}

		return findByIds(sessionIds, principalKey);
	}

	private Map<String, ArcusSession> findByIds(Set<Object> sessionIds, String principalKey) {
		Map<String, ArcusSession> map = new HashMap<>(sessionIds.size());
		Map<String, CollectionFuture<Map<String, Object>>> futures = new HashMap<>(sessionIds.size());

		for (Object id : sessionIds) {
			String sessionId = (String) id;
			String key = getSessionKey(sessionId);
			futures.put(sessionId, this.arcusClientPool.asyncMopGet(key, false, false));
		}

		List<String> invalidSessionIds = new ArrayList<>();
		Map<String, Throwable> throwableMap = new LinkedHashMap<>();
		for (Map.Entry<String, CollectionFuture<Map<String, Object>>> entry : futures.entrySet()) {
			String sessionId = entry.getKey();
			try {
				Map<String, Object> session = getFromFuture(entry.getValue());
				if (session != null) {
					ArcusSession arcusSession = mapToArcusSession(sessionId, false, session);
					if (arcusSession != null) {
						map.put(sessionId, arcusSession);
					} else {
						invalidSessionIds.add(sessionId);
					}
				} else {
					invalidSessionIds.add(sessionId);
				}
			} catch (Exception e) {
				throwableMap.put(sessionId, e);
			}
		}

		if (!throwableMap.isEmpty()) {
			throw new CompositeException("failed to get all sessions by index", throwableMap);
		}

		removeSessionIdsFromIndex(principalKey, invalidSessionIds);
		return map;
	}

	private void removeSessionIdsFromIndex(String principalKey, List<String> invalidSessionIds) {
		Map<String, CollectionFuture<Boolean>> map = new HashMap<>(invalidSessionIds.size());
		for (String sessionId : invalidSessionIds) {
			map.put(sessionId, this.arcusClientPool.asyncSopDelete(principalKey, sessionId, true));
		}

		Map<String, Throwable> throwableMap = new LinkedHashMap<>();
		for (Map.Entry<String, CollectionFuture<Boolean>> entry : map.entrySet()) {
			try {
				getFromFuture(entry.getValue());
			} catch (Exception e) {
				throwableMap.put(entry.getKey(), e);
			}
		}

		if (!throwableMap.isEmpty()) {
			throw new CompositeException("failed to get all sessions by index", throwableMap);
		}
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
		return mapToArcusSession(id, allowExpired, getSession(key));
	}

	private Map<String, Object> getSession(String key) {
		CollectionFuture<Map<String, Object>> future = this.arcusClientPool.asyncMopGet(key, false, false);
		return getFromFuture(future);
	}

	private ArcusSession mapToArcusSession(String id, boolean allowExpired, Map<String, Object> entries) {
		if (CollectionUtils.isEmpty(entries)) {
			return null;
		}

		entries = arcusSessionSerializer.deserializeMap(entries);
		MapSession loaded = this.arcusSessionMapper.apply(id, entries);
		if (loaded == null || (!allowExpired && loaded.isExpired())) {
			return null;
		}

		ArcusSession arcusSession = new ArcusSession(loaded, false);
		arcusSession.originalLastAccessTime = loaded.getLastAccessedTime();
		return arcusSession;
	}

	@Override
	public void deleteById(String sessionId) {
		ArcusSession session = getSession(sessionId, true);
		if (session == null) {
			return;
		}
		cleanupPrincipalIndex(session);
		OperationFuture<Boolean> future = this.arcusClientPool.delete(getSessionKey(sessionId));
		getFromFuture(future);
		handleDeleted(session);
	}

	void cleanupPrincipalIndex(ArcusSession session) {
		String sessionId = session.getId();
		Map<String, String> indexes = this.indexResolver.resolveIndexesFor(session);
		String principal = indexes.get(PRINCIPAL_NAME_INDEX_NAME);
		if (principal != null) {
			removeSessionIdFromIndex(getPrincipalKey(principal), sessionId);
		}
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

	public void cleanupExpiredSessions() {
		logger.debug("cleanup start");
		this.expirationPolicy.cleanExpiredSessions();
	}

	private void handleCreated(ArcusSession session) {
		publishEvent(new SessionCreatedEvent(this, session));
	}

	private void handleDeleted(ArcusSession session) {
		publishEvent(new SessionDeletedEvent(this, session));
	}

	/**
	 * Handles the expiration of a session. Publish Expired Event and delete session and index data.
	 *
	 * @param sessionId the session id
	 */
	void handleExpired(String sessionId) {
		ArcusSession session = getSession(sessionId, true);
		if (session != null) {
			publishEvent(new SessionExpiredEvent(this, session));

			String sessionKey = getSessionKey(sessionId);
			OperationFuture<Boolean> future = this.arcusClientPool.delete(sessionKey);
			Boolean succeed = getFromFuture(future);
			if (Boolean.FALSE.equals(succeed) && !future.getStatus().getStatusCode().equals(StatusCode.ERR_NOT_FOUND)) {
				logger.warn("Failed to delete session(" + sessionKey + ") : " + future.getStatus());
			}

			cleanupPrincipalIndex(session);
		}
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
		Assert.doesNotContain(prefix, ":", "prefix cannot contain ':'");
		this.prefix = prefix.trim();
	}

	/**
	 * @return the {@link net.spy.memcached.ArcusClientPool} used for sessions.
	 */
	public ArcusClientPool getArcusClientPool() {
		return this.arcusClientPool;
	}

	/**
	 * Gets the Hash key for this session by prefixing it appropriately.
	 *
	 * @param sessionId the session id
	 * @return the Hash key for this session by prefixing it appropriately.
	 */
	String getSessionKey(String sessionId) {
		return this.prefix + "_sessions:" + sessionId;
	}

	String getExpirationsKey(long expiration) {
		return this.prefix + "_expirations:" + expiration;
	}

	/**
	 * Gets the Set key for the session index by prefixing it appropriately.
	 *
	 * @param principalName the principal name
	 * @return the Set key for the session index by prefixing it appropriately.
	 */
	String getPrincipalKey(String principalName) {
		return this.prefix + "_index_" + FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME + ":"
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
	 */
	public void setSessionIdGenerator(SessionIdGenerator sessionIdGenerator) {
		Assert.notNull(sessionIdGenerator, "sessionIdGenerator cannot be null");
		this.sessionIdGenerator = sessionIdGenerator;
	}

	public void setArcusSessionMapper(BiFunction<String, Map<String, Object>, MapSession> arcusSessionMapper) {
		Assert.notNull(arcusSessionMapper, "arcusSessionMapper cannot be null");
		this.arcusSessionMapper = arcusSessionMapper;
	}

	private void removeSessionIdFromIndex(String principalArcusKey, String sessionId) {
		CollectionFuture<Boolean> future = this.arcusClientPool.asyncSopDelete(principalArcusKey, sessionId, true);
		Boolean succeed = getFromFuture(future);
		if (Boolean.FALSE.equals(succeed) && !future.getOperationStatus().getResponse().equals(CollectionResponse.NOT_FOUND_ELEMENT)) {
			logger.warn("Failed to remove session id from index(" + principalArcusKey + ") :" + future.getOperationStatus().getResponse());
		}
	}

	/**
	 * An internal {@link org.springframework.session.Session} implementation
	 * used by this {@link org.springframework.session.SessionRepository}.
	 */
	final class ArcusSession implements Session {

		private final MapSession cached;

		private final Map<String, Object> delta = new HashMap<>();

		private boolean isNew;

		private String originalPrincipalName;

		private String originalSessionId;

		private Instant originalLastAccessTime;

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

		private void save() {
			saveChangeSessionId();
			saveDelta();
			if (this.isNew) {
				this.isNew = false;
			}
		}

		private void saveChangeSessionId() {
			if (!hasChangedSessionId()) {
				return;
			}

			if (!this.isNew) {
				String originalSessionIdKey = getSessionKey(this.originalSessionId);
				String sessionIdKey = getSessionKey(getId());

				Map<String, Object> originalSession = getOriginalSession(originalSessionIdKey);
				if (originalSession == null) {
					return;
				}

				// save changed session and remove original session
				CollectionAttributes collectionAttributes = new CollectionAttributes();
				collectionAttributes.setExpireTime((int) defaultMaxInactiveInterval.plusMinutes(5).getSeconds());
				collectionAttributes.setOverflowAction(CollectionOverflowAction.error);
				saveChangedSession(sessionIdKey, originalSession, collectionAttributes);
				removeOriginSession(originalSessionIdKey);

				// save new index and remove old index
				if (this.originalPrincipalName != null) {
					String originalPrincipalArcusKey = getPrincipalKey(this.originalPrincipalName);
					addSessionIdToIndex(originalPrincipalArcusKey, getId());
					removeSessionIdFromIndex(originalPrincipalArcusKey, this.originalSessionId);
				}
			}
			this.originalSessionId = getId();
		}

		private boolean hasChangedSessionId() {
			return !getId().equals(this.originalSessionId);
		}

		private Map<String, Object> getOriginalSession(String originalSessionIdKey) {
			CollectionFuture<Map<String, Object>> future = ArcusIndexedSessionRepository.this
					.arcusClientPool.asyncMopGet(originalSessionIdKey, false, false);

			return getFromFuture(future);
		}

		private void saveChangedSession(String sessionIdKey, Map<String, Object> originalSession,
										CollectionAttributes collectionAttributes) {
			CollectionFuture<Map<Integer, CollectionOperationStatus>> insertFuture = ArcusIndexedSessionRepository.this
					.arcusClientPool.asyncMopPipedInsertBulk(sessionIdKey, originalSession, collectionAttributes);

			Map<Integer, CollectionOperationStatus> map = getFromFuture(insertFuture);
			if (!map.isEmpty()) {
				throw new ArcusSystemException("Failed to change session id from " + this.originalSessionId
						+ " to " + getId() + ": " + map.values());
			}
		}

		private void removeOriginSession(String originalSessionIdKey) {
			OperationFuture<Boolean> future = ArcusIndexedSessionRepository.this.arcusClientPool.delete(originalSessionIdKey);

			Boolean succeed = getFromFuture(future);
			if (Boolean.FALSE.equals(succeed)) {
				throw new ArcusSystemException("Failed to remove original session: " + originalSessionIdKey);
			}
		}

		private void saveDelta() {
			if (this.delta.isEmpty()) {
				return;
			}
			String sessionId = getId();
			CollectionAttributes collectionAttributes = new CollectionAttributes();
			collectionAttributes.setExpireTime((int) getMaxInactiveInterval().plusMinutes(5).getSeconds());
			collectionAttributes.setOverflowAction(CollectionOverflowAction.error);
			Map<String, Object> deltaMap = arcusSessionSerializer.serializeMap(this.delta);

			String key = getSessionKey(sessionId);
			Map<String, Object> session = getSession(key);

			if (CollectionUtils.isEmpty(session)) {
				// if there's no session yet, create new session
				CollectionFuture<Map<Integer, CollectionOperationStatus>> future =
						arcusClientPool.asyncMopPipedInsertBulk(key, deltaMap, collectionAttributes);

				Map<Integer, CollectionOperationStatus> map = getFromFuture(future);
				if (!CollectionUtils.isEmpty(map)) {
					throw new ArcusSystemException("Failed to save session data: " + map.values());
				}
			} else {
				// update original session
				Map<String, Object> toInsert = new HashMap<>();
				Map<String, Object> toUpdate = new HashMap<>();
				deltaMap.forEach((key1, value) -> {
					if (session.containsKey(key1)) {
						toUpdate.put(key1, value);
					} else {
						toInsert.put(key1, value);
					}
				});

				CollectionFuture<Map<Integer, CollectionOperationStatus>> future;
				if (!toInsert.isEmpty()) {
					future = ArcusIndexedSessionRepository.this.arcusClientPool.asyncMopPipedInsertBulk(key, toInsert, collectionAttributes);
					Map<Integer, CollectionOperationStatus> map = getFromFuture(future);
					if (!CollectionUtils.isEmpty(map)) {
						throw new ArcusSystemException("Failed to insert session data: " + map);
					}
				}

				if (!toUpdate.isEmpty()) {
					future = ArcusIndexedSessionRepository.this.arcusClientPool.asyncMopPipedUpdateBulk(key, toUpdate);
					Map<Integer, CollectionOperationStatus> map = getFromFuture(future);
					if (!CollectionUtils.isEmpty(map)) {
						throw new ArcusSystemException("Failed to update session data: " + map);
					}
				}

				CollectionFuture<Boolean> setAttrFuture = ArcusIndexedSessionRepository.this.arcusClientPool
						.asyncSetAttr(key, collectionAttributes);
				Boolean succeed = getFromFuture(setAttrFuture);
				if (Boolean.FALSE.equals(succeed)) {
					throw new ArcusSystemException("Failed to update session attribute");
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
			Long originalExpiration = (this.originalLastAccessTime != null)
					? this.originalLastAccessTime.plus(getMaxInactiveInterval()).toEpochMilli() : null;
			ArcusIndexedSessionRepository.this.expirationPolicy.onExpirationUpdated(originalExpiration, this);
		}

		private void addSessionIdToIndex(String principalArcusKey, String sessionId) {
			// TODO: default collection size should be larger
			CollectionFuture<Boolean> future = ArcusIndexedSessionRepository.this.arcusClientPool
					.asyncSopInsert(principalArcusKey, sessionId,
							new CollectionAttributes(0, PRINCIPAL_SET_SIZE, CollectionOverflowAction.error));

			Boolean succeed = getFromFuture(future);
			if (Boolean.FALSE.equals(succeed)) {
				throw new ArcusSystemException("Failed to add session id to principal index");
			}
		}
	}

	static <T> T getFromFuture(Future<T> future) {
		try {
			return future.get();
		} catch (ExecutionException | InterruptedException e) {
			future.cancel(true);
			if (e instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			throw new ArcusSystemException(e);
		}
	}

}
