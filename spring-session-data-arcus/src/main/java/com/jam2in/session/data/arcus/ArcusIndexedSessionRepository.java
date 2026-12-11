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
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

public class ArcusIndexedSessionRepository
		extends ArcusAbstractSessionRepository<ArcusIndexedSessionRepository.ArcusSession>
		implements FindByIndexNameSessionRepository<ArcusIndexedSessionRepository.ArcusSession> {

	private static final Log logger = LogFactory.getLog(ArcusIndexedSessionRepository.class);

	private static final Long PRINCIPAL_BTREE_SIZE = 4000L;

	private static final int ADDITIONAL_INDEX_EXPTIME = 300;

	private IndexResolver<Session> indexResolver = new DelegatingIndexResolver<>(new PrincipalNameIndexResolver<>());

	private final byte[] startByteBkey = {0};

	private final byte[] endByteBkey = new byte[31];

	private final byte[] maxEFlag = new byte[31];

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

		// Use the principal name resolved by the IndexResolver so that sessions indexed through
		// the Spring Security context are refreshed as well.
		String principalName = session.originalPrincipalName;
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

		return findByIds(sessionIds, principalArcusKey);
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
				ArcusSession arcusSession = mapToArcusSession(sessionId, false, getFromFuture(entry.getValue()));
				if (arcusSession != null) {
					map.put(sessionId, arcusSession);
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
			throw new CompositeException("failed to remove invalid session ids from index", throwableMap);
		}
	}

	@Override
	public void deleteById(String sessionId) {
		ArcusSession session = getSession(sessionId, true);
		if (session == null) {
			return;
		}

		if (session.originalPrincipalName != null) {
			removeSessionIdFromIndex(session.originalPrincipalName, sessionId);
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
		if (maxInactiveInterval.getSeconds() < 0) {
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
		// and new expiration time is longer than origin.
		if (shouldExtendIndexExpireTime(attributes, maxInactiveInterval)) {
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
	 * Whether the expiration time of an existing index btree should be extended.
	 * A never-expiring session (negative maxInactiveInterval) always makes the index never expire.
	 */
	private static boolean shouldExtendIndexExpireTime(CollectionAttributes attributes, Duration maxInactiveInterval) {
		if (attributes == null || attributes.getExpireTime() == 0) {
			return false;
		}
		if (maxInactiveInterval.isNegative()) {
			return true;
		}
		return attributes.getExpireTime() < maxInactiveInterval.plusSeconds(ADDITIONAL_INDEX_EXPTIME).getSeconds();
	}

	private void removeSessionIdFromIndex(String principalName, String sessionId) {
		String principalArcusKey = getPrincipalKey(principalName);
		CollectionFuture<Boolean> future = this.arcusClientPool
				.asyncBopDelete(principalArcusKey, getBkey(sessionId), null, true);
		Boolean succeed = getFromFuture(future);
		if (Boolean.FALSE.equals(succeed) && !future.getOperationStatus().getResponse().equals(CollectionResponse.NOT_FOUND_ELEMENT)) {
			logger.warn("Failed to remove session id from index(" + principalArcusKey + ") :" + future.getOperationStatus().getResponse());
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

		ArcusSession(MapSession cached, boolean isNew) {
			super(cached, isNew);
			this.originalPrincipalName = resolvePrincipalName();
		}

		private String resolvePrincipalName() {
			return ArcusIndexedSessionRepository.this.indexResolver.resolveIndexesFor(this)
					.get(PRINCIPAL_NAME_INDEX_NAME);
		}

		@Override
		protected void moveSessionIdIndex(String oldSessionId, String newSessionId) {
			// Update index when session ID changes
			if (this.originalPrincipalName != null) {
				addSessionIdToIndex(this.originalPrincipalName, newSessionId, getMaxInactiveInterval());
				removeSessionIdFromIndex(this.originalPrincipalName, oldSessionId);
			}
		}

		@Override
		protected void saveSessionIdIndex(Map<String, Object> delta) {
			// Resolve the principal name on every save, so that a principal set through
			// any attribute that the IndexResolver reads is indexed.
			String principalName = resolvePrincipalName();
			boolean principalChanged = !Objects.equals(this.originalPrincipalName, principalName);
			if (principalChanged) {
				if (!this.isNew && this.originalPrincipalName != null) {
					removeSessionIdFromIndex(this.originalPrincipalName, getId());
				}
				this.originalPrincipalName = principalName;
			}
			// Update the index also when maxInactiveInterval changes,
			// so that the index does not expire before the session.
			if (principalName != null
					&& (principalChanged || delta.containsKey(ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY))) {
				addSessionIdToIndex(principalName, getId(), getMaxInactiveInterval());
			}
		}

		@Override
		protected void cleanMissingSessionIndex(String originSessionId) {
			if (this.originalPrincipalName != null) {
				removeSessionIdFromIndex(this.originalPrincipalName, originSessionId);
			}
		}
	}
}
