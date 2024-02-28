package com.jam2in.session.data.arcus;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.spy.memcached.ArcusClientPool;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.session.*;
import org.springframework.session.events.SessionCreatedEvent;
import org.springframework.session.events.SessionDeletedEvent;
import org.springframework.session.events.SessionExpiredEvent;
import org.springframework.util.Assert;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

public class ArcusIndexedSessionRepository implements FindByIndexNameSessionRepository<ArcusIndexedSessionRepository.ArcusSession> {

	private static final Log logger = LogFactory.getLog(ArcusIndexedSessionRepository.class);

	private static final String SPRING_SECURITY_CONTEXT = "SPRING_SECURITY_CONTEXT";

	/**
	 * The default prefix for each key used by the sessions.
	 */
	public static final String DEFAULT_PREFIX = "spring_session";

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
		return null;
	}

	@Override
	public Map<String, ArcusSession> findByIndexNameAndIndexValue(String indexName, String indexValue) {
		return new HashMap<>();
	}

	@Override
	public void deleteById(String sessionId) {
	}

	@Override
	public ArcusSession createSession() {
		return null;
	}

	private void handleCreated(ArcusSession session) {
		publishEvent(new SessionCreatedEvent(this, session));
	}

	private void handleDeleted(ArcusSession session) {
		publishEvent(new SessionDeletedEvent(this, session));
	}

	void handleExpired(String sessionId) {
		ArcusSession session = findById(sessionId);
		if (session != null) {
			publishEvent(new SessionExpiredEvent(this, session));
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
		}

		private void saveDelta() {
		}
	}

}
