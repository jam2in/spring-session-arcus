package com.jam2in.session.data.arcus;

import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.collection.Attributes;
import net.spy.memcached.collection.ByteArrayBKey;
import net.spy.memcached.collection.CollectionAttributes;
import net.spy.memcached.collection.CollectionOverflowAction;
import net.spy.memcached.collection.CollectionResponse;
import net.spy.memcached.collection.Element;
import net.spy.memcached.collection.ElementFlagFilter;
import net.spy.memcached.internal.CollectionFuture;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.session.DelegatingIndexResolver;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.IndexResolver;
import org.springframework.session.MapSession;
import org.springframework.session.PrincipalNameIndexResolver;
import org.springframework.session.Session;
import org.springframework.util.Assert;
import org.springframework.util.CollectionUtils;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public class ArcusIndexedSessionRepository
		extends ArcusAbstractSessionRepository<ArcusIndexedSessionRepository.ArcusSession>
		implements FindByIndexNameSessionRepository<ArcusIndexedSessionRepository.ArcusSession> {

	private static final Log logger = LogFactory.getLog(ArcusIndexedSessionRepository.class);

	private static final String SPRING_SECURITY_CONTEXT = "SPRING_SECURITY_CONTEXT";

	private static final Long PRINCIPAL_BTREE_SIZE = 4000L;

	private static final int ADDITIONAL_INDEX_EXPTIME = 300;

	private IndexResolver<Session> indexResolver = new DelegatingIndexResolver<>(new PrincipalNameIndexResolver<>());

	final byte[] startByteBkey = {0};

	final byte[] endByteBkey = new byte[31];

	final byte[] maxEFlag = new byte[31];

	/**
	 * Filter to find elements of never-expiring sessions in the index btree.
	 */
	private final ElementFlagFilter neverExpiringEFlagFilter;

	private final MessageDigest messageDigest;

	/**
	 * Creates a new instance. For an example, refer to the class level javadoc.
	 *
	 * @param arcusClientPool the {@link net.spy.memcached.ArcusClientPool} to use for managing the
	 *                        sessions. Cannot be null.
	 */
	public ArcusIndexedSessionRepository(ArcusClientPool arcusClientPool) {
		super(arcusClientPool);
		Arrays.fill(endByteBkey, (byte) 0xFF);
		Arrays.fill(maxEFlag, (byte) 0xFF);
		this.neverExpiringEFlagFilter = new ElementFlagFilter(ElementFlagFilter.CompOperands.Equal, maxEFlag);
		try {
			this.messageDigest = MessageDigest.getInstance("SHA-224");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("No SHA-224 algorithm found", e);
		}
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

	@Override
	protected ArcusSession createSession(MapSession cached, boolean isNew) {
		return new ArcusSession(cached, isNew);
	}

	@Override
	public ArcusSession findById(String id) {
		ArcusSession session = getSession(id, false);
		if (session == null) {
			return null;
		}

		String principalName = session.getAttribute(PRINCIPAL_NAME_INDEX_NAME);
		if (principalName != null) {
			addSessionIdToIndex(principalName, session.getId(), session.getMaxInactiveInterval());
			deleteInvalidSessionIDs(principalName);
		}

		return session;
	}

	private void deleteInvalidSessionIDs(String principalName) {
		String principalArcusKey = getPrincipalKey(principalName);
		byte[] now = getEFlag(LocalDateTime.now(ZoneOffset.UTC));
		ElementFlagFilter eFlagFilter = new ElementFlagFilter(ElementFlagFilter.CompOperands.LessThan, now);
		CollectionFuture<Boolean> future = arcusClientPool
				.asyncBopDelete(principalArcusKey, startByteBkey, endByteBkey, eFlagFilter, 0, true);
		Boolean succeed = getFromFuture(future);
		if (Boolean.FALSE.equals(succeed)
				&& !future.getOperationStatus().getResponse().equals(CollectionResponse.NOT_FOUND)
				&& !future.getOperationStatus().getResponse().equals(CollectionResponse.NOT_FOUND_ELEMENT)) {
			logger.error("Failed to delete invalid session ids in index btree(" + principalArcusKey
					+ ") Cause: " + future.getOperationStatus().getResponse());
		}
	}

	@Override
	public Map<String, ArcusSession> findByIndexNameAndIndexValue(String indexName, String indexValue) {
		if (!PRINCIPAL_NAME_INDEX_NAME.equals(indexName) || indexValue == null) {
			return Collections.emptyMap();
		}

		deleteInvalidSessionIDs(indexValue);

		String principalArcusKey = getPrincipalKey(indexValue);
		CollectionFuture<Map<ByteArrayBKey, Element<Object>>> future = this.arcusClientPool
				.asyncBopGet(principalArcusKey, startByteBkey, endByteBkey, null, 0, 0, false, false);

		Map<ByteArrayBKey, Element<Object>> map = getFromFuture(future);
		if (CollectionUtils.isEmpty(map)) {
			return Collections.emptyMap();
		}
		Set<String> sessionIds = map.values()
				.stream().map(element -> (String) element.getValue())
				.collect(Collectors.toSet());

		Map<String, ArcusSession> sessions = findByIds(sessionIds, principalArcusKey);
		if (isLastNeverExpiringSessionRemovedFromMixedIndex(map.values(), sessions.keySet())) {
			renewIndexExpireTime(principalArcusKey);
		}
		return sessions;
	}

	/**
	 * Check with the elements already read from the index btree whether the expiration time of the index btree
	 * has to be renewed, so that no additional operation is needed unless sessions with and without expiration
	 * time are mixed in the index btree.
	 *
	 * @param elements elements of the index btree
	 * @param remainingSessionIds ids of the sessions that remain in the index btree
	 * @return true if all never-expiring sessions have been removed and sessions with expiration time remain
	 */
	private boolean isLastNeverExpiringSessionRemovedFromMixedIndex(Collection<Element<Object>> elements,
			Set<String> remainingSessionIds) {
		boolean neverExpiringSessionRemoved = false;
		boolean expiringSessionRemains = false;
		for (Element<Object> element : elements) {
			boolean remains = remainingSessionIds.contains((String) element.getValue());
			if (Arrays.equals(element.getEFlag(), maxEFlag)) {
				if (remains) {
					// a never-expiring session remains, so the index btree keeps never expiring.
					return false;
				}
				neverExpiringSessionRemoved = true;
			} else if (remains) {
				expiringSessionRemains = true;
			}
		}
		// if no session remains, the index btree has been removed by dropIfEmpty.
		return neverExpiringSessionRemoved && expiringSessionRemains;
	}

	private Map<String, ArcusSession> findByIds(Set<String> sessionIds, String principalArcusKey) {
		Map<String, ArcusSession> map = new HashMap<>(sessionIds.size());
		Map<String, CollectionFuture<Map<String, Object>>> futures = new HashMap<>(sessionIds.size());

		for (String sessionId : sessionIds) {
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

		removeSessionIdsFromIndex(principalArcusKey, invalidSessionIds);
		return map;
	}

	private void removeSessionIdsFromIndex(String principalKey, List<String> invalidSessionIds) {
		Map<String, CollectionFuture<Boolean>> map = new HashMap<>(invalidSessionIds.size());
		for (String sessionId : invalidSessionIds) {
			map.put(sessionId, this.arcusClientPool.asyncBopDelete(principalKey, getBkey(sessionId), null, true));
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

	@Override
	public void deleteById(String sessionId) {
		ArcusSession session = getSession(sessionId, true);
		if (session == null) {
			return;
		}

		Map<String, String> indexes = this.indexResolver.resolveIndexesFor(session);
		String principalName = indexes.get(PRINCIPAL_NAME_INDEX_NAME);
		if (principalName != null) {
			removeSessionIdFromIndex(principalName, sessionId, session.getMaxInactiveInterval().isNegative());
		}
		super.deleteById(sessionId);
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
	 * add session id into index btree and set expiration time of index btree as session expiration time + 5 minutes
	 */
	private void addSessionIdToIndex(String principalName, String sessionId, Duration maxInactiveInterval) {
		String principalArcusKey = getPrincipalKey(principalName);
		// get origin expiration unix time of index btree
		CollectionFuture<CollectionAttributes> future = ArcusIndexedSessionRepository.this.arcusClientPool
				.asyncGetAttr(principalArcusKey);
		CollectionAttributes attributes = getFromFuture(future);

		// upsert this session id into the index btree
		int indexExpireTime;
		byte[] eFlag;
		if (maxInactiveInterval.isNegative()) {
			// should not expire the element and the index tree
			indexExpireTime = 0;
			eFlag = maxEFlag;
		} else {
			LocalDateTime sessionExpireTime = LocalDateTime.now(ZoneOffset.UTC)
					.plusSeconds(maxInactiveInterval.getSeconds());
			eFlag = getEFlag(sessionExpireTime);
			indexExpireTime = (int) sessionExpireTime.plusSeconds(ADDITIONAL_INDEX_EXPTIME)
					.toEpochSecond(ZoneOffset.UTC);
		}

		CollectionFuture<Boolean> upsertFuture = ArcusIndexedSessionRepository.this.arcusClientPool
				.asyncBopUpsert(principalArcusKey, getBkey(sessionId), eFlag, sessionId,
						new CollectionAttributes(indexExpireTime, PRINCIPAL_BTREE_SIZE, CollectionOverflowAction.error));
		Boolean succeed = getFromFuture(upsertFuture);
		if (Boolean.FALSE.equals(succeed)) {
			throw new ArcusSystemException("Failed to add or update session id(" + sessionId
					+ ") into index btree(" + principalArcusKey + "): " + upsertFuture.getOperationStatus());
		}

		// update expiration time only if index btree already exists before upsert
		// and new expiration time is longer than origin (0 means the index never expires).
		boolean neverExpire = indexExpireTime == 0;
		if (attributes != null && attributes.getExpireTime() != 0 && (neverExpire
				|| attributes.getExpireTime() < maxInactiveInterval.plusSeconds(ADDITIONAL_INDEX_EXPTIME).getSeconds())) {
			CollectionFuture<Boolean> setAttrFuture = ArcusIndexedSessionRepository.this.arcusClientPool
					.asyncSetAttr(principalArcusKey, new Attributes(indexExpireTime));
			succeed = getFromFuture(setAttrFuture);
			if (Boolean.FALSE.equals(succeed)) {
				throw new ArcusSystemException("Failed to update new expire time(" + indexExpireTime
						+ ") for index btree(" + principalArcusKey + "): " + setAttrFuture.getOperationStatus());
			}
		}
	}

	/**
	 * remove session id from index btree.
	 * The index btree is removed by dropIfEmpty when the last session id is removed.
	 *
	 * @param checkIndexExpireTime true if a never-expiring session is removed, so the expiration time
	 *                             of index btree may have to be renewed
	 */
	private void removeSessionIdFromIndex(String principalName, String sessionId, boolean checkIndexExpireTime) {
		String principalArcusKey = getPrincipalKey(principalName);
		CollectionFuture<Boolean> future = this.arcusClientPool
				.asyncBopDelete(principalArcusKey, getBkey(sessionId), null, true);
		Boolean succeed = getFromFuture(future);
		if (Boolean.FALSE.equals(succeed) && !future.getOperationStatus().getResponse().equals(CollectionResponse.NOT_FOUND_ELEMENT)) {
			logger.warn("Failed to remove session id from index(" + principalArcusKey + ") :" + future.getOperationStatus().getResponse());
		}
		// DELETED_DROPPED means the index btree has been removed because it became empty.
		if (checkIndexExpireTime && Boolean.TRUE.equals(succeed)
				&& future.getOperationStatus().getResponse() == CollectionResponse.DELETED) {
			renewIndexExpireTimeIfNoNeverExpiringSession(principalArcusKey);
		}
	}

	/**
	 * Renew the expiration time of index btree if no never-expiring session remains in it.
	 * If all sessions of the principal never expire, this only checks that another never-expiring session
	 * remains with a lightweight lookup, and the index btree keeps never expiring.
	 * Only when sessions with and without expiration time are mixed in the index btree,
	 * all elements are read to renew the expiration time.
	 */
	private void renewIndexExpireTimeIfNoNeverExpiringSession(String principalArcusKey) {
		CollectionFuture<Map<ByteArrayBKey, Element<Object>>> future = this.arcusClientPool
				.asyncBopGet(principalArcusKey, startByteBkey, endByteBkey, this.neverExpiringEFlagFilter, 0, 1,
						false, false);
		if (!CollectionUtils.isEmpty(getFromFuture(future))) {
			return;
		}
		renewIndexExpireTime(principalArcusKey);
	}

	/**
	 * Renew the expiration time of index btree after all never-expiring sessions are removed from it.
	 * Its expiration time is set to the latest session expiration time + 5 minutes,
	 * so that the index btree does not remain forever after all sessions expire.
	 * The index btree keeps never expiring if a never-expiring session is added in the meantime.
	 * This reads all elements of the index btree, so it should be called only when sessions with
	 * and without expiration time are mixed in the index btree.
	 */
	private void renewIndexExpireTime(String principalArcusKey) {
		CollectionFuture<Map<ByteArrayBKey, Element<Object>>> getFuture = this.arcusClientPool
				.asyncBopGet(principalArcusKey, startByteBkey, endByteBkey, null, 0, 0, false, false);
		Map<ByteArrayBKey, Element<Object>> elements = getFromFuture(getFuture);
		if (CollectionUtils.isEmpty(elements)) {
			// the index btree has already been removed because it became empty.
			return;
		}

		long latestSessionExpireTime = 0;
		for (Element<Object> element : elements.values()) {
			byte[] eFlag = element.getEFlag();
			if (Arrays.equals(eFlag, maxEFlag)) {
				// another never-expiring session remains.
				return;
			}
			if (eFlag != null && eFlag.length == Long.BYTES) {
				latestSessionExpireTime = Math.max(latestSessionExpireTime, ByteBuffer.wrap(eFlag).getLong());
			}
		}

		int indexExpireTime = (int) (latestSessionExpireTime + ADDITIONAL_INDEX_EXPTIME);
		CollectionFuture<Boolean> setAttrFuture = this.arcusClientPool
				.asyncSetAttr(principalArcusKey, new Attributes(indexExpireTime));
		Boolean succeed = getFromFuture(setAttrFuture);
		if (Boolean.FALSE.equals(succeed)
				&& !setAttrFuture.getOperationStatus().getResponse().equals(CollectionResponse.NOT_FOUND)) {
			throw new ArcusSystemException("Failed to renew expire time(" + indexExpireTime
					+ ") for index btree(" + principalArcusKey + "): " + setAttrFuture.getOperationStatus());
		}
	}

	/**
	 * convert sessionId string into byte array
	 */
	byte[] getBkey(String sessionId) {
		try {
			MessageDigest md = (MessageDigest) messageDigest.clone();
			md.update(sessionId.getBytes(StandardCharsets.UTF_8));
			return md.digest();
		} catch (CloneNotSupportedException e) {
			throw new IllegalStateException("Failed to clone message digest", e);
		}
	}

	byte[] getEFlag(LocalDateTime localDateTime) {
		ByteBuffer byteBuffer = ByteBuffer.allocate(8);
		byteBuffer.putLong(localDateTime.toEpochSecond(ZoneOffset.UTC));
		return byteBuffer.array();
	}

	/**
	 * An internal {@link org.springframework.session.Session} implementation
	 * used by this {@link org.springframework.session.SessionRepository}.
	 */
	final class ArcusSession extends ArcusAbstractSessionRepository<ArcusIndexedSessionRepository.ArcusSession>.ArcusSession {

		private String originalPrincipalName;

		/**
		 * maxInactiveInterval used when this session was added into the index btree.
		 */
		private Duration indexedMaxInactiveInterval;

		ArcusSession(MapSession cached, boolean isNew) {
			super(cached, isNew);
			Map<String, String> indexes = ArcusIndexedSessionRepository.this.indexResolver.resolveIndexesFor(this);
			this.originalPrincipalName = indexes.get(PRINCIPAL_NAME_INDEX_NAME);
			this.indexedMaxInactiveInterval = cached.getMaxInactiveInterval();
		}

		@Override
		protected void moveSessionIdIndex(String oldSessionId, String newSessionId) {
			// Update index when session ID changes
			if (this.originalPrincipalName != null) {
				addSessionIdToIndex(this.originalPrincipalName, newSessionId, getMaxInactiveInterval());
				// if the new session id never expires, it keeps the index btree never expiring.
				removeSessionIdFromIndex(this.originalPrincipalName, oldSessionId,
						this.indexedMaxInactiveInterval.isNegative() && !getMaxInactiveInterval().isNegative());
				this.indexedMaxInactiveInterval = getMaxInactiveInterval();
			}
		}

		@Override
		protected void saveSessionIdIndex(Map<String, Object> delta) {
			// Update index when principal changes
			String principalSessionKey = getSessionAttrNameKey(PRINCIPAL_NAME_INDEX_NAME);
			String securityPrincipalSessionKey = getSessionAttrNameKey(SPRING_SECURITY_CONTEXT);
			if (delta.containsKey(principalSessionKey) || delta.containsKey(securityPrincipalSessionKey)) {
				if (!this.isNew && this.originalPrincipalName != null) {
					removeSessionIdFromIndex(this.originalPrincipalName, getId(),
							this.indexedMaxInactiveInterval.isNegative());
				}
				Map<String, String> indexes = ArcusIndexedSessionRepository.this.indexResolver.resolveIndexesFor(this);
				String principalName = indexes.get(PRINCIPAL_NAME_INDEX_NAME);
				this.originalPrincipalName = principalName;
				if (principalName != null) {
					addSessionIdToIndex(principalName, getId(), getMaxInactiveInterval());
				}
				this.indexedMaxInactiveInterval = getMaxInactiveInterval();
			} else if (!this.isNew && this.originalPrincipalName != null
					&& !getMaxInactiveInterval().equals(this.indexedMaxInactiveInterval)) {
				// Update index when maxInactiveInterval changes, so that the index btree never expires
				// or can expire according to the new maxInactiveInterval.
				addSessionIdToIndex(this.originalPrincipalName, getId(), getMaxInactiveInterval());
				if (this.indexedMaxInactiveInterval.isNegative() && !getMaxInactiveInterval().isNegative()) {
					renewIndexExpireTimeIfNoNeverExpiringSession(getPrincipalKey(this.originalPrincipalName));
				}
				this.indexedMaxInactiveInterval = getMaxInactiveInterval();
			}
		}

		@Override
		protected void cleanMissingSessionIndex(String originSessionId) {
			if (this.originalPrincipalName != null) {
				removeSessionIdFromIndex(this.originalPrincipalName, originSessionId,
						this.indexedMaxInactiveInterval.isNegative());
			}
		}
	}
}
