package com.jam2in.session.data.arcus;

import com.jam2in.session.data.arcus.ArcusIndexedSessionRepository.ArcusSession;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.collection.Attributes;
import net.spy.memcached.collection.ByteArrayBKey;
import net.spy.memcached.collection.CollectionAttributes;
import net.spy.memcached.collection.CollectionResponse;
import net.spy.memcached.collection.Element;
import net.spy.memcached.collection.ElementFlagFilter;
import net.spy.memcached.internal.CollectionFuture;
import net.spy.memcached.internal.OperationFuture;
import net.spy.memcached.ops.CollectionOperationStatus;
import net.spy.memcached.ops.Operation;
import net.spy.memcached.transcoders.SerializingTranscoder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.FlushMode;
import org.springframework.session.MapSession;
import org.springframework.session.SaveMode;
import org.springframework.session.Session;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

/**
 * Tests for {@link ArcusIndexedSessionRepository}.
 */
@ExtendWith(MockitoExtension.class)
class ArcusIndexedSessionRepositoryTests {
	@Mock
	private ArcusClientPool arcusClientPool;

	@Captor
	private ArgumentCaptor<Map<String, Object>> delta;

	@Captor
	private ArgumentCaptor<CollectionAttributes> collectionAttributes;

	@Captor
	private ArgumentCaptor<String> removeAttributeKey;

	private MapSession cached;

	private ArcusIndexedSessionRepository arcusRepository;

	@BeforeEach
	void setup() {
		given(this.arcusClientPool.getCollectionTranscoder()).willReturn(
				SerializingTranscoder.forCollection().forceJDKSerializationForCollection().build());

		this.arcusRepository = new ArcusIndexedSessionRepository(this.arcusClientPool);

		this.cached = new MapSession();
		this.cached.setId("session-id");
		this.cached.setCreationTime(Instant.ofEpochMilli(1404360000000L));
		this.cached.setLastAccessedTime(Instant.ofEpochMilli(1404360000000L));
	}

	@Test
	void changeSessionIdWhenNotSaved() {
		CollectionFuture<Map<Integer, CollectionOperationStatus>> collectionFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(collectionFuture);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(null), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		ArcusSession session = this.arcusRepository.createSession();
		String originalId = session.getId();
		String changeSessionId = session.changeSessionId();
		this.arcusRepository.save(session);

		verify(this.arcusClientPool, times(1)).asyncMopPipedInsertBulk(anyString(), any(), any());

		assertThat(originalId).isNotEqualTo(changeSessionId);
		assertThat(session.getId()).isEqualTo(changeSessionId);
	}

	@Test
	void changeSessionIdWhenSaved() {
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS,
						ArcusSessionMapper.CREATION_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + "attribute1", "value1")), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);
		CollectionFuture<Map<Integer, CollectionOperationStatus>> insertFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(insertFuture);
		CollectionFuture<Map<Integer, CollectionOperationStatus>> updateFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedUpdateBulk(any(), anyMap()))
				.willReturn(updateFuture);
		given(this.arcusClientPool.asyncSetAttr(anyString(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		given(this.arcusClientPool.delete(anyString()))
				.willReturn(new OperationFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		ArcusSession session = this.arcusRepository.new ArcusSession(this.cached, false);
		session.setLastAccessedTime(session.getLastAccessedTime());
		String originalId = session.getId();
		String changeSessionId = session.changeSessionId();
		this.arcusRepository.save(session);

		verify(this.arcusClientPool, times(1)).asyncMopPipedInsertBulk(anyString(), any(), any());
		verify(this.arcusClientPool, times(1)).asyncMopPipedUpdateBulk(anyString(), any());

		assertThat(originalId).isNotEqualTo(changeSessionId);
		assertThat(session.getId()).isEqualTo(changeSessionId);
	}

	@Test
	void createSessionDefaultMaxInactiveInterval() {
		Session session = this.arcusRepository.createSession();
		assertThat(session.getMaxInactiveInterval()).isEqualTo(new MapSession().getMaxInactiveInterval());
	}

	@Test
	void createSessionCustomMaxInactiveInterval() {
		Duration interval = Duration.ofSeconds(1);
		this.arcusRepository.setDefaultMaxInactiveInterval(interval);
		Session session = this.arcusRepository.createSession();
		assertThat(session.getMaxInactiveInterval()).isEqualTo(interval);
	}

	@Test
	void saveNewSession() {
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(null), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);
		CollectionFuture<Map<Integer, CollectionOperationStatus>> insertFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(insertFuture);

		ArcusSession session = this.arcusRepository.createSession();

		this.arcusRepository.save(session);

		verify(this.arcusClientPool, times(1))
				.asyncMopPipedInsertBulk(anyString(), this.delta.capture(), this.collectionAttributes.capture());
		Map<String, Object> delta = this.delta.getValue();
		assertThat(delta).hasSize(3);
		Object creationTime = delta.get(ArcusSessionMapper.CREATION_TIME_KEY);
		assertEquals(creationTime, session.getCreationTime().toEpochMilli());
		assertEquals((int) Duration.ofSeconds(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS).getSeconds(),
				delta.get(ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY));
		assertEquals(session.getCreationTime().toEpochMilli(),
				delta.get(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY));
	}

	@Test
	void saveSessionNothingChanged() {
		ArcusSession session = this.arcusRepository.new ArcusSession(this.cached, false);

		this.arcusRepository.save(session);

		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void saveLastAccessChanged() {
		CollectionFuture<Map<Integer, CollectionOperationStatus>> updateFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedUpdateBulk(any(), anyMap()))
				.willReturn(updateFuture);
		given(this.arcusClientPool.asyncSetAttr(anyString(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS,
						ArcusSessionMapper.CREATION_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + "attribute1", "value1")), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		ArcusSession session = this.arcusRepository.new ArcusSession(this.cached, false);
		session.setLastAccessedTime(Instant.ofEpochMilli(12345678L));

		this.arcusRepository.save(session);

		verify(this.arcusClientPool, times(1)).asyncMopPipedUpdateBulk(anyString(), this.delta.capture());
		assertEquals(map(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, session.getLastAccessedTime().toEpochMilli()),
				this.delta.getValue());
	}

	@Test
	void saveSetAttribute() {
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS,
						ArcusSessionMapper.CREATION_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + "attribute1", "value1")), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);
		CollectionFuture<Map<Integer, CollectionOperationStatus>> insertFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(insertFuture);
		given(this.arcusClientPool.asyncSetAttr(anyString(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		String attrName = "attrName";
		ArcusSession session = this.arcusRepository.new ArcusSession(new MapSession(), false);
		session.setAttribute(attrName, "attrValue");

		this.arcusRepository.save(session);

		verify(this.arcusClientPool, times(1)).asyncMopPipedInsertBulk(anyString(), this.delta.capture(), this.collectionAttributes.capture());
		assertEquals(map(ArcusIndexedSessionRepository.getAttributeKey(attrName), session.getAttribute(attrName)),
				this.delta.getValue());
	}

	@Test
	void saveRemoveAttribute() {
		String attrName = "attrName";
		CollectionFuture<Boolean> deleteFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0);
		given(this.arcusClientPool.asyncMopDelete(anyString(), anyString(), eq(false)))
				.willReturn(deleteFuture);
		given(this.arcusClientPool.asyncSetAttr(anyString(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS,
						ArcusSessionMapper.CREATION_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + attrName, "value1")), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);
		given(this.arcusClientPool.asyncMopDelete(anyString(), anyString(), eq(false))).willReturn(
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		ArcusSession session = this.arcusRepository.new ArcusSession(new MapSession(), false);
		session.removeAttribute(attrName);

		this.arcusRepository.save(session);

		verify(this.arcusClientPool, times(1)).asyncMopDelete(anyString(), this.removeAttributeKey.capture(), eq(false));
		String attributeKey = removeAttributeKey.getValue();
		assertEquals("sessionAttr:" + attrName, attributeKey);
	}

	@Test
	void saveExpired() {
		CollectionFuture<Map<Integer, CollectionOperationStatus>> updateFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedUpdateBulk(any(), anyMap()))
				.willReturn(updateFuture);
		given(this.arcusClientPool.asyncSetAttr(anyString(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS,
						ArcusSessionMapper.CREATION_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + "attribute1", "value1")), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		ArcusSession session = this.arcusRepository.new ArcusSession(new MapSession(), false);
		session.setMaxInactiveInterval(Duration.ZERO);

		this.arcusRepository.save(session);

		verify(this.arcusClientPool, atLeastOnce()).asyncMopPipedUpdateBulk(anyString(), anyMap());
		verify(this.arcusClientPool, times(1)).asyncSetAttr(anyString(), this.collectionAttributes.capture());

		// Cache Item will be expired immediately
		assertTrue(this.collectionAttributes.getValue().getExpireTime() <= Instant.now().getEpochSecond());
	}

	@Test
	void saveNegativeMaxInactiveInterval() {
		CollectionFuture<Map<Integer, CollectionOperationStatus>> updateFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedUpdateBulk(any(), anyMap()))
				.willReturn(updateFuture);
		given(this.arcusClientPool.asyncSetAttr(anyString(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS,
						ArcusSessionMapper.CREATION_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + "attribute1", "value1")), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		ArcusSession session = this.arcusRepository.new ArcusSession(new MapSession(), false);
		session.setMaxInactiveInterval(Duration.ofSeconds(-10));

		this.arcusRepository.save(session);

		verify(this.arcusClientPool, atLeastOnce()).asyncMopPipedUpdateBulk(anyString(), anyMap());
		verify(this.arcusClientPool, times(1)).asyncSetAttr(anyString(), this.collectionAttributes.capture());

		// Cache Item will be expired immediately
		assertEquals(0, this.collectionAttributes.getValue().getExpireTime());
	}

	@Test
	void ArcusSessionGetAttributes() {
		String attrName = "attrName";
		ArcusSession session = this.arcusRepository.createSession();
		assertThat(session.getAttributeNames()).isEmpty();
		session.setAttribute(attrName, "attrValue");
		assertThat(session.getAttributeNames()).containsOnly(attrName);
		session.removeAttribute(attrName);
		assertThat(session.getAttributeNames()).isEmpty();
	}

	@Test
	void getSessionNotFound() {
		String id = "abc";
		given(this.arcusClientPool.asyncMopGet(anyString(), eq(false), eq(false)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map()), 0));

		assertThat(this.arcusRepository.findById(id)).isNull();
	}

	@Test
	void getSessionFound() {
		String attribute1 = "attribute1";
		String attribute2 = "attribute2";
		MapSession expected = new MapSession();
		expected.setLastAccessedTime(Instant.now().minusSeconds(60));
		expected.setAttribute(attribute1, "test");
		expected.setAttribute(attribute2, null);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(
						map(ArcusIndexedSessionRepository.getAttributeKey(attribute1),
								expected.getAttribute(attribute1),
								ArcusIndexedSessionRepository.getAttributeKey(attribute2),
								expected.getAttribute(attribute2),
								ArcusSessionMapper.CREATION_TIME_KEY,
								expected.getCreationTime().toEpochMilli(),
								ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY,
								(int) expected.getMaxInactiveInterval().getSeconds(),
								ArcusSessionMapper.LAST_ACCESSED_TIME_KEY,
								expected.getLastAccessedTime().toEpochMilli())), 0);
		given(this.arcusClientPool.asyncMopGet(anyString(), eq(false), eq(false))).willReturn(getFuture);

		ArcusSession session = this.arcusRepository.findById(expected.getId());
		assertThat(session.getId()).isEqualTo(expected.getId());
		assertThat(session.getAttributeNames()).isEqualTo(expected.getAttributeNames());
		assertThat(session.<String>getAttribute(attribute1)).isEqualTo(expected.getAttribute(attribute1));
		assertThat(session.<String>getAttribute(attribute2)).isEqualTo(expected.getAttribute(attribute2));
		assertThat(session.getCreationTime().truncatedTo(ChronoUnit.MILLIS))
				.isEqualTo(expected.getCreationTime().truncatedTo(ChronoUnit.MILLIS));
		assertThat(session.getMaxInactiveInterval()).isEqualTo(expected.getMaxInactiveInterval());
		assertThat(session.getLastAccessedTime().truncatedTo(ChronoUnit.MILLIS))
				.isEqualTo(expected.getLastAccessedTime().truncatedTo(ChronoUnit.MILLIS));
	}

	@Test
	void getSessionExpired() {
		String expiredId = "expired-id";
		Map<String, Object> map = map(ArcusSessionMapper.CREATION_TIME_KEY,
				Instant.EPOCH.toEpochMilli(),
				ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY,
				1, ArcusSessionMapper.LAST_ACCESSED_TIME_KEY,
				Instant.now().minus(5, ChronoUnit.MINUTES).toEpochMilli());
		given(this.arcusClientPool.asyncMopGet(anyString(), eq(false), eq(false))).willReturn(
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map), 0));

		assertThat(this.arcusRepository.findById(expiredId)).isNull();
	}

	@Test
	void findByPrincipalNameExpired() {
		String sessionId = "expired-id";
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(null), 0);
		given(this.arcusClientPool.asyncMopGet(eq(getKey(sessionId)), eq(false), eq(false))).willReturn(getFuture);
		byte[] bkey = this.arcusRepository.getBkey(sessionId);
		Map<ByteArrayBKey, Element<Object>> map = Map.of(new ByteArrayBKey(bkey),
				new Element<>(bkey, sessionId, this.arcusRepository.getEFlag(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(1))));
		given(this.arcusClientPool.asyncBopGet(anyString(), any(), any(), eq(null), eq(0), eq(0), eq(false), eq(false)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map), 0));
		given(this.arcusClientPool.asyncBopDelete(anyString(), any(), any(), any(), eq(0), eq(true)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		given(this.arcusClientPool.asyncBopDelete(anyString(), any(), any(), eq(true)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		assertThat(this.arcusRepository
				.findByIndexNameAndIndexValue(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, "principal"))
				.isEmpty();
	}

	@Test
	void findByPrincipalName() {
		Instant lastAccessed = Instant.now().minusMillis(10);
		Instant createdTime = lastAccessed.minusMillis(10);
		Duration maxInactive = Duration.ofHours(1);
		String sessionId = "some-id";
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(
						map(ArcusSessionMapper.CREATION_TIME_KEY,
								createdTime.toEpochMilli(),
								ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY,
								(int) maxInactive.getSeconds(),
								ArcusSessionMapper.LAST_ACCESSED_TIME_KEY,
								lastAccessed.toEpochMilli())), 0);
		given(this.arcusClientPool.asyncMopGet(anyString(), eq(false), eq(false))).willReturn(getFuture);
		byte[] bkey = this.arcusRepository.getBkey(sessionId);
		Map<ByteArrayBKey, Element<Object>> map = Map.of(new ByteArrayBKey(bkey),
				new Element<>(bkey, sessionId, this.arcusRepository.getEFlag(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(1))));
		given(this.arcusClientPool.asyncBopGet(anyString(), any(), any(), eq(null), eq(0), eq(0), eq(false), eq(false)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map), 0));
		given(this.arcusClientPool.asyncBopDelete(anyString(), any(), any(), any(), eq(0), eq(true)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		Map<String, ArcusSession> sessionIdToSessions = this.arcusRepository
				.findByIndexNameAndIndexValue(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, "principal");

		assertThat(sessionIdToSessions).hasSize(1);
		ArcusSession session = sessionIdToSessions.get(sessionId);
		assertThat(session).isNotNull();
		assertThat(session.getId()).isEqualTo(sessionId);
		assertThat(session.getLastAccessedTime().truncatedTo(ChronoUnit.MILLIS))
				.isEqualTo(lastAccessed.truncatedTo(ChronoUnit.MILLIS));
		assertThat(session.getMaxInactiveInterval()).isEqualTo(maxInactive);
		assertThat(session.getCreationTime().truncatedTo(ChronoUnit.MILLIS))
				.isEqualTo(createdTime.truncatedTo(ChronoUnit.MILLIS));
	}

	@Test
	void findMultipleSessionsByPrincipalName() {
		Instant lastAccessed = Instant.now().minusMillis(10);
		Instant createdTime = lastAccessed.minusMillis(10);
		Duration maxInactive = Duration.ofHours(1);
		Set<Object> sessionIds = Set.of("session1", "session2", "session3");
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(
						map(ArcusSessionMapper.CREATION_TIME_KEY,
								createdTime.toEpochMilli(),
								ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY,
								(int) maxInactive.getSeconds(),
								ArcusSessionMapper.LAST_ACCESSED_TIME_KEY,
								lastAccessed.toEpochMilli())), 0);
		given(this.arcusClientPool.asyncMopGet(anyString(), eq(false), eq(false))).willReturn(getFuture);
		Map<ByteArrayBKey, Element<Object>> map = new HashMap<>();
		sessionIds.forEach(
				sessionId -> {
					byte[] bkey = this.arcusRepository.getBkey((String) sessionId);
					map.put(new ByteArrayBKey(bkey),
							new Element<>(bkey, sessionId, this.arcusRepository.getEFlag(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(1))));
				}
		);
		given(this.arcusClientPool.asyncBopGet(anyString(), any(), any(), eq(null), eq(0), eq(0), eq(false), eq(false)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map), 0));
		given(this.arcusClientPool.asyncBopDelete(anyString(), any(), any(), any(), anyInt(), eq(true)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		Map<String, ArcusSession> sessionIdToSessions = this.arcusRepository
				.findByIndexNameAndIndexValue(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, "principal");

		verify(this.arcusClientPool, times(sessionIds.size())).asyncMopGet(anyString(), eq(false), eq(false));
		assertThat(sessionIdToSessions).hasSize(3);
	}

	@Test
	void findByIdWithPrincipalDeletesExpiredIndexElementsFromPrincipalKey() {
		String principalKey = this.arcusRepository.getPrincipalKey("john");
		Instant now = Instant.now();
		given(this.arcusClientPool.asyncMopGet(getKey("session-id"), false, false))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS,
						ArcusSessionMapper.ATTRIBUTE_PREFIX + FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME,
						"john")), 0));
		given(this.arcusClientPool.asyncGetAttr(principalKey))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(null), 0));
		given(this.arcusClientPool.asyncBopUpsert(eq(principalKey), any(byte[].class), any(byte[].class), any(),
				any(CollectionAttributes.class)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		given(this.arcusClientPool.asyncBopDelete(anyString(), any(byte[].class), any(byte[].class), any(), eq(0),
				eq(true)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		assertThat(this.arcusRepository.findById("session-id")).isNotNull();

		verify(this.arcusClientPool).asyncBopDelete(eq(principalKey), any(byte[].class), any(byte[].class), any(),
				eq(0), eq(true));
	}

	@Test
	void delete() {
		String attrName = "attrName";
		MapSession expected = new MapSession();
		expected.setLastAccessedTime(Instant.now().minusSeconds(60));
		expected.setAttribute(attrName, "attrValue");
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(
						map(ArcusIndexedSessionRepository.getAttributeKey(attrName),
								expected.getAttribute(attrName),
								ArcusSessionMapper.CREATION_TIME_KEY,
								expected.getCreationTime().toEpochMilli(),
								ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY,
								(int) expected.getMaxInactiveInterval().getSeconds(),
								ArcusSessionMapper.LAST_ACCESSED_TIME_KEY,
								expected.getLastAccessedTime().toEpochMilli())), 0);
		given(this.arcusClientPool.asyncMopGet(anyString(), eq(false), eq(false))).willReturn(getFuture);
		given(this.arcusClientPool.delete(anyString()))
				.willReturn(new OperationFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		String id = expected.getId();
		this.arcusRepository.deleteById(id);

		verify(this.arcusClientPool, atLeastOnce()).delete(getKey(id));
		verify(this.arcusClientPool, never()).asyncBopDelete(anyString(), any(), any(), eq(false));
	}

	@Test
	void deleteWithIndex() {
		String attrName = "attrName";
		MapSession expected = new MapSession();
		expected.setLastAccessedTime(Instant.now().minusSeconds(60));
		expected.setAttribute(attrName, "attrValue");
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(
						map(ArcusIndexedSessionRepository.getAttributeKey(attrName),
								expected.getAttribute(attrName),
								ArcusSessionMapper.CREATION_TIME_KEY,
								expected.getCreationTime().toEpochMilli(),
								ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY,
								(int) expected.getMaxInactiveInterval().getSeconds(),
								ArcusSessionMapper.LAST_ACCESSED_TIME_KEY,
								expected.getLastAccessedTime().toEpochMilli(),
								"sessionAttr:" + FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME,
								"john")), 0);
		given(this.arcusClientPool.asyncMopGet(anyString(), eq(false), eq(false))).willReturn(getFuture);
		given(this.arcusClientPool.delete(anyString()))
				.willReturn(new OperationFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		given(this.arcusClientPool.asyncBopDelete(anyString(), any(), any(), eq(true)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		String id = expected.getId();
		this.arcusRepository.deleteById(id);

		verify(this.arcusClientPool, atLeastOnce()).delete(getKey(id));
		verify(this.arcusClientPool, times(1)).asyncBopDelete(anyString(), any(), any(), eq(true));
	}

	@Test
	void deleteNullSession() {
		String id = "abc";
		given(this.arcusClientPool.asyncMopGet(anyString(), eq(false), eq(false)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map()), 0));

		this.arcusRepository.deleteById(id);
		verify(this.arcusClientPool, times(0)).delete(anyString());
	}

	@Test
	void flushModeOnSaveCreate() {
		this.arcusRepository.createSession();

		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void flushModeOnSaveSetAttribute() {
		ArcusSession session = this.arcusRepository.createSession();
		session.setAttribute("something", "here");

		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void flushModeOnSaveRemoveAttribute() {
		ArcusSession session = this.arcusRepository.createSession();
		session.removeAttribute("remove");

		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void flushModeOnSaveSetLastAccessedTime() {
		ArcusSession session = this.arcusRepository.createSession();
		session.setLastAccessedTime(Instant.ofEpochMilli(1L));

		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void flushModeOnSaveSetMaxInactiveIntervalInSeconds() {
		ArcusSession session = this.arcusRepository.createSession();
		session.setMaxInactiveInterval(Duration.ofSeconds(1));

		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void flushModeImmediateCreate() {
		CollectionFuture<Map<Integer, CollectionOperationStatus>> insertFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(insertFuture);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(null), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		this.arcusRepository.setFlushMode(FlushMode.IMMEDIATE);
		ArcusSession session = this.arcusRepository.createSession();

		verify(this.arcusClientPool, times(1))
				.asyncMopPipedInsertBulk(anyString(), this.delta.capture(), this.collectionAttributes.capture());
		Map<String, Object> delta = this.delta.getValue();
		assertThat(delta).hasSize(3);
		assertEquals(session.getCreationTime().toEpochMilli(),
				delta.get(ArcusSessionMapper.CREATION_TIME_KEY));
		assertEquals((int) Duration.ofSeconds(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS).getSeconds(),
				delta.get(ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY));
		assertEquals(session.getCreationTime().toEpochMilli(),
				delta.get(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY));
	}

	@Test
	void flushModeImmediateCreateWithCustomMaxInactiveInterval() {
		CollectionFuture<Map<Integer, CollectionOperationStatus>> insertFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(insertFuture);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(null), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		this.arcusRepository.setDefaultMaxInactiveInterval(Duration.ofSeconds(60));
		this.arcusRepository.setFlushMode(FlushMode.IMMEDIATE);
		this.arcusRepository.createSession();

		verify(this.arcusClientPool).asyncMopPipedInsertBulk(anyString(), this.delta.capture(),
				this.collectionAttributes.capture());
		Map<String, Object> delta = this.delta.getValue();
		assertThat(delta).hasSize(3);
		assertEquals(60, delta.get(ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY));
	}

	@Test
	void flushModeImmediateSetAttribute() {
		CollectionFuture<Map<Integer, CollectionOperationStatus>> insertFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(insertFuture);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(null), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		this.arcusRepository.setFlushMode(FlushMode.IMMEDIATE);
		ArcusSession session = this.arcusRepository.createSession();
		String attrName = "someAttribute";
		session.setAttribute(attrName, "someValue");

		verify(this.arcusClientPool, times(2)).asyncMopPipedInsertBulk(anyString(), this.delta.capture(),
				this.collectionAttributes.capture());
		verify(this.arcusClientPool, never()).asyncMopPipedUpdateBulk(anyString(), this.delta.capture());
		Map<String, Object> delta = this.delta.getValue();
		assertThat(delta).hasSize(1)
				.isEqualTo(map(ArcusIndexedSessionRepository.getAttributeKey(attrName), session.getAttribute(attrName)));
	}

	@Test
	void flushModeImmediateRemoveAttribute() {
		String attrName = "someAttribute";
		CollectionFuture<Map<Integer, CollectionOperationStatus>> updateFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedUpdateBulk(any(), anyMap()))
				.willReturn(updateFuture);
		CollectionFuture<Boolean> deleteFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0);
		given(this.arcusClientPool.asyncMopDelete(anyString(), anyString(), eq(false)))
				.willReturn(deleteFuture);
		given(this.arcusClientPool.asyncSetAttr(anyString(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS,
						ArcusSessionMapper.CREATION_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + attrName, "value1")), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);
		given(this.arcusClientPool.asyncMopDelete(anyString(), anyString(), eq(false))).willReturn(
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		this.arcusRepository.setFlushMode(FlushMode.IMMEDIATE);
		ArcusSession session = this.arcusRepository.createSession();
		session.removeAttribute(attrName);

		verify(this.arcusClientPool, times(1)).asyncMopPipedUpdateBulk(anyString(), this.delta.capture());
		verify(this.arcusClientPool, times(1)).asyncMopDelete(anyString(), this.removeAttributeKey.capture(), eq(false));
		String attributeKey = removeAttributeKey.getValue();
		assertEquals("sessionAttr:" + attrName, attributeKey);
	}

	@Test
	void flushModeSetMaxInactiveIntervalInSeconds() {
		CollectionFuture<Map<Integer, CollectionOperationStatus>> updateFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedUpdateBulk(any(), anyMap())).willReturn(updateFuture);
		given(this.arcusClientPool.asyncSetAttr(anyString(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS,
						ArcusSessionMapper.CREATION_TIME_KEY, now.toEpochMilli())), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		this.arcusRepository.setFlushMode(FlushMode.IMMEDIATE);
		ArcusSession session = this.arcusRepository.createSession();
		session.setMaxInactiveInterval(Duration.ofSeconds(1));

		verify(this.arcusClientPool, times(2)).asyncSetAttr(anyString(), any(CollectionAttributes.class));
	}

	@Test
	void flushModeSetLastAccessedTime() {
		CollectionFuture<Map<Integer, CollectionOperationStatus>> updateFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedUpdateBulk(any(), anyMap()))
				.willReturn(updateFuture);
		given(this.arcusClientPool.asyncSetAttr(anyString(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS,
						ArcusSessionMapper.CREATION_TIME_KEY, now.toEpochMilli())), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		this.arcusRepository.setFlushMode(FlushMode.IMMEDIATE);
		ArcusSession session = this.arcusRepository.createSession();

		session.setLastAccessedTime(Instant.now());

		verify(this.arcusClientPool, times(2)).asyncMopPipedUpdateBulk(anyString(), this.delta.capture());
		Map<String, Object> delta = this.delta.getValue();
		assertThat(delta)
				.hasSize(1)
				.isEqualTo(map(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY,
						session.getLastAccessedTime().toEpochMilli()));
	}

	@Test
	void setFlushModeNull() {
		assertThatIllegalArgumentException().isThrownBy(() -> this.arcusRepository.setFlushMode(null))
				.withMessage("flushMode must not be null");
	}

	@Test
	void changeArcusPrefix() {
		CollectionFuture<Map<Integer, CollectionOperationStatus>> updateFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedUpdateBulk(any(), anyMap()))
				.willReturn(updateFuture);
		given(this.arcusClientPool.asyncSetAttr(anyString(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS,
						ArcusSessionMapper.CREATION_TIME_KEY, now.toEpochMilli())), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		String prefix = "kr_billing";
		this.arcusRepository.setArcusKeyPrefix(prefix);
		ArcusSession session = this.arcusRepository.new ArcusSession(new MapSession(), false);
		session.setMaxInactiveInterval(Duration.ZERO);

		this.arcusRepository.save(session);

		String id = session.getId();
		verify(this.arcusClientPool, atLeastOnce()).asyncSetAttr(eq(prefix + ":" + id),
				this.collectionAttributes.capture());
	}

	@Test
	void setArcusKeyPrefixNull() {
		assertThatIllegalArgumentException().isThrownBy(() -> this.arcusRepository.setArcusKeyPrefix(null))
				.withMessage("prefix cannot be null or empty");
	}

	@Test
	void setArcusKeyPrefixEmpty() {
		assertThatIllegalArgumentException().isThrownBy(() -> this.arcusRepository.setArcusKeyPrefix(" "))
				.withMessage("prefix cannot be null or empty");
	}

	@Test
	void getAttributeNamesAndRemove() {
		ArcusSession session = this.arcusRepository.new ArcusSession(this.cached, false);
		session.setAttribute("attribute1", "value1");
		session.setAttribute("attribute2", "value2");

		for (String attributeName : session.getAttributeNames()) {
			session.removeAttribute(attributeName);
		}

		assertThat(session.getAttributeNames()).isEmpty();
	}

	@Test
	void saveWithSaveModeOnSetAttribute() {
		CollectionFuture<Map<Integer, CollectionOperationStatus>> insertFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(insertFuture);
		given(this.arcusClientPool.asyncSetAttr(anyString(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS,
						ArcusSessionMapper.CREATION_TIME_KEY, now.toEpochMilli())), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		this.arcusRepository.setSaveMode(SaveMode.ON_SET_ATTRIBUTE);
		MapSession delegate = new MapSession();
		delegate.setAttribute("attribute1", "value1");
		delegate.setAttribute("attribute2", "value2");
		delegate.setAttribute("attribute3", "value3");
		ArcusSession session = this.arcusRepository.new ArcusSession(delegate, false);
		session.getAttribute("attribute2");
		session.setAttribute("attribute3", "value4");

		this.arcusRepository.save(session);

		verify(this.arcusClientPool, times(1)).asyncMopPipedInsertBulk(anyString(), this.delta.capture(), any());
		Map<String, Object> delta = this.delta.getValue();
		assertThat(delta).hasSize(1);
	}

	@Test
	void saveWithSaveModeOnGetAttribute() {
		CollectionFuture<Map<Integer, CollectionOperationStatus>> insertFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(insertFuture);
		given(this.arcusClientPool.asyncSetAttr(anyString(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS,
						ArcusSessionMapper.CREATION_TIME_KEY, now.toEpochMilli())), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		this.arcusRepository.setSaveMode(SaveMode.ON_GET_ATTRIBUTE);
		MapSession delegate = new MapSession();
		delegate.setAttribute("attribute1", "value1");
		delegate.setAttribute("attribute2", "value2");
		delegate.setAttribute("attribute3", "value3");
		ArcusSession session = this.arcusRepository.new ArcusSession(delegate, false);
		session.getAttribute("attribute2");
		session.setAttribute("attribute3", "value4");

		this.arcusRepository.save(session);

		verify(this.arcusClientPool, times(1)).asyncMopPipedInsertBulk(anyString(), this.delta.capture(), this.collectionAttributes.capture());
		Map<String, Object> delta = this.delta.getValue();
		assertThat(delta).hasSize(2);
	}

	@Test
	void saveWithSaveModeAlways() {
		CollectionFuture<Map<Integer, CollectionOperationStatus>> updateFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(updateFuture);
		given(this.arcusClientPool.asyncSetAttr(anyString(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		Instant now = Instant.now();
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS,
						ArcusSessionMapper.CREATION_TIME_KEY, now.toEpochMilli())), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		this.arcusRepository.setSaveMode(SaveMode.ALWAYS);
		MapSession delegate = new MapSession();
		delegate.setAttribute("attribute1", "value1");
		delegate.setAttribute("attribute2", "value2");
		delegate.setAttribute("attribute3", "value3");
		ArcusSession session = this.arcusRepository.new ArcusSession(delegate, false);
		session.getAttribute("attribute2");
		session.setAttribute("attribute3", "value4");

		this.arcusRepository.save(session);

		verify(this.arcusClientPool, times(1)).asyncMopPipedInsertBulk(anyString(), this.delta.capture(), this.collectionAttributes.capture());
		Map<String, Object> delta = this.delta.getValue();
		assertThat(delta).hasSize(3);
	}

	@Test
	void createSessionWhenSessionIdGeneratorThenUses() {
		this.arcusRepository.setSessionIdGenerator(() -> "test");
		ArcusSession session = this.arcusRepository.createSession();
		assertThat(session.getId()).isEqualTo("test");
		assertThat(session.changeSessionId()).isEqualTo("test");
	}

	@Test
	void setSessionIdGeneratorWhenNullThenThrowsException() {
		assertThatIllegalArgumentException().isThrownBy(() -> this.arcusRepository.setSessionIdGenerator(null))
				.withMessage("sessionIdGenerator cannot be null");
	}

	@Test
	void findByIdWhenChangeSessionIdThenUsesSessionIdGenerator() {
		this.arcusRepository.setSessionIdGenerator(() -> "test");
		String attribute1 = "attribute1";
		String attribute2 = "attribute2";
		MapSession expected = new MapSession("original");
		expected.setLastAccessedTime(Instant.now().minusSeconds(60));
		expected.setAttribute(attribute1, "test");
		expected.setAttribute(attribute2, null);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(
						map(ArcusIndexedSessionRepository.getAttributeKey(attribute1),
								expected.getAttribute(attribute1),
								ArcusIndexedSessionRepository.getAttributeKey(attribute2),
								expected.getAttribute(attribute2),
								ArcusSessionMapper.CREATION_TIME_KEY,
								expected.getCreationTime().toEpochMilli(),
								ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY,
								(int) expected.getMaxInactiveInterval().getSeconds(),
								ArcusSessionMapper.LAST_ACCESSED_TIME_KEY,
								expected.getLastAccessedTime().toEpochMilli())), 0);
		given(this.arcusClientPool.asyncMopGet(anyString(), eq(false), eq(false))).willReturn(getFuture);

		ArcusSession session = this.arcusRepository.findById(expected.getId());
		String oldSessionId = session.getId();
		String newSessionId = session.changeSessionId();
		assertThat(oldSessionId).isEqualTo("original");
		assertThat(newSessionId).isEqualTo("test");
	}

	@Test
	void findByIdWithNeverExpiringSessionMakesIndexNeverExpire() {
		String principalKey = this.arcusRepository.getPrincipalKey("john");
		Instant now = Instant.now();
		given(this.arcusClientPool.asyncMopGet(eq(getKey("session-id")), eq(false), eq(false)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, -1,
						ArcusSessionMapper.ATTRIBUTE_PREFIX + FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME,
						"john")), 0));
		CollectionAttributes existingIndexAttributes = new CollectionAttributes();
		existingIndexAttributes.setExpireTime(600);
		given(this.arcusClientPool.asyncGetAttr(principalKey))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(existingIndexAttributes), 0));
		given(this.arcusClientPool.asyncBopUpsert(eq(principalKey), any(byte[].class), any(byte[].class), any(),
				any(CollectionAttributes.class)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		given(this.arcusClientPool.asyncSetAttr(eq(principalKey), any(Attributes.class)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		given(this.arcusClientPool.asyncBopDelete(anyString(), any(byte[].class), any(byte[].class), any(), eq(0),
				eq(true)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		assertThat(this.arcusRepository.findById("session-id")).isNotNull();

		ArgumentCaptor<Attributes> attributes = ArgumentCaptor.forClass(Attributes.class);
		verify(this.arcusClientPool).asyncSetAttr(eq(principalKey), attributes.capture());
		assertThat(attributes.getValue().getExpireTime()).isZero();
	}

	@Test
	void deleteByIdWhenLastNeverExpiringSessionOfMixedIndexThenRenewsIndexExpireTime() {
		String principalKey = this.arcusRepository.getPrincipalKey("john");
		givenStoredSession("session-id", -1, "john");
		givenIndexElementDeleted(principalKey, CollectionResponse.DELETED);
		givenNeverExpiringIndexElements(principalKey);
		LocalDateTime base = LocalDateTime.now(ZoneOffset.UTC).withNano(0);
		givenIndexElements(principalKey,
				indexElement("session-1", this.arcusRepository.getEFlag(base.plusSeconds(100))),
				indexElement("session-2", this.arcusRepository.getEFlag(base.plusSeconds(1000))));
		given(this.arcusClientPool.asyncSetAttr(eq(principalKey), any(Attributes.class)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		given(this.arcusClientPool.delete(getKey("session-id")))
				.willReturn(new OperationFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		this.arcusRepository.deleteById("session-id");

		ArgumentCaptor<Attributes> attributes = ArgumentCaptor.forClass(Attributes.class);
		verify(this.arcusClientPool).asyncSetAttr(eq(principalKey), attributes.capture());
		assertThat(attributes.getValue().getExpireTime())
				.isEqualTo((int) base.plusSeconds(1000 + 300).toEpochSecond(ZoneOffset.UTC));
	}

	@Test
	void deleteByIdWhenAnotherNeverExpiringSessionRemainsThenDoesNotReadAllIndexElements() {
		String principalKey = this.arcusRepository.getPrincipalKey("john");
		givenStoredSession("session-id", -1, "john");
		givenIndexElementDeleted(principalKey, CollectionResponse.DELETED);
		givenNeverExpiringIndexElements(principalKey, indexElement("session-2", neverExpireEFlag()));
		given(this.arcusClientPool.delete(getKey("session-id")))
				.willReturn(new OperationFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		this.arcusRepository.deleteById("session-id");

		verifyAllIndexElementsNotRead();
		verify(this.arcusClientPool, never()).asyncSetAttr(anyString(), any());
	}

	@Test
	void deleteByIdWhenLastNeverExpiringSessionThenDoesNotReadIndex() {
		String principalKey = this.arcusRepository.getPrincipalKey("john");
		givenStoredSession("session-id", -1, "john");
		// the index btree is removed by dropIfEmpty because it became empty
		givenIndexElementDeleted(principalKey, CollectionResponse.DELETED_DROPPED);
		given(this.arcusClientPool.delete(getKey("session-id")))
				.willReturn(new OperationFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		this.arcusRepository.deleteById("session-id");

		verifyIndexNotRead();
		verify(this.arcusClientPool, never()).asyncSetAttr(anyString(), any());
	}

	@Test
	void deleteByIdWhenFiniteSessionThenDoesNotReadIndex() {
		String principalKey = this.arcusRepository.getPrincipalKey("john");
		givenStoredSession("session-id", 1800, "john");
		givenIndexElementDeleted(principalKey, CollectionResponse.DELETED);
		given(this.arcusClientPool.delete(getKey("session-id")))
				.willReturn(new OperationFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		this.arcusRepository.deleteById("session-id");

		verifyIndexNotRead();
		verify(this.arcusClientPool, never()).asyncSetAttr(anyString(), any());
	}

	@Test
	void saveWhenNeverExpiringSessionIdChangedThenDoesNotReadIndex() {
		String principalKey = this.arcusRepository.getPrincipalKey("john");
		givenStoredSession("session-id", -1, "john");
		given(this.arcusClientPool.asyncMopPipedInsertBulk(anyString(), anyMap(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0));
		given(this.arcusClientPool.delete(getKey("session-id")))
				.willReturn(new OperationFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		CollectionAttributes indexAttributes = new CollectionAttributes();
		indexAttributes.setExpireTime(0);
		given(this.arcusClientPool.asyncGetAttr(principalKey))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(indexAttributes), 0));
		given(this.arcusClientPool.asyncBopUpsert(eq(principalKey), any(byte[].class), any(byte[].class), any(),
				any(CollectionAttributes.class)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		givenIndexElementDeleted(principalKey, CollectionResponse.DELETED);
		MapSession cached = new MapSession("session-id");
		cached.setMaxInactiveInterval(Duration.ofSeconds(-1));
		cached.setAttribute(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, "john");
		ArcusSession session = this.arcusRepository.new ArcusSession(cached, false);

		session.changeSessionId();
		this.arcusRepository.save(session);

		verify(this.arcusClientPool).asyncBopDelete(eq(principalKey), any(byte[].class), any(), eq(true));
		verifyIndexNotRead();
		verify(this.arcusClientPool, never()).asyncSetAttr(anyString(), any());
	}

	@Test
	void saveWhenMaxInactiveIntervalChangedFromNegativeThenRenewsIndexExpireTime() {
		String principalKey = this.arcusRepository.getPrincipalKey("john");
		givenStoredSession("session-id", -1, "john");
		given(this.arcusClientPool.asyncMopPipedUpdateBulk(eq(getKey("session-id")), anyMap()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0));
		given(this.arcusClientPool.asyncSetAttr(anyString(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		CollectionAttributes indexAttributes = new CollectionAttributes();
		indexAttributes.setExpireTime(0);
		given(this.arcusClientPool.asyncGetAttr(principalKey))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(indexAttributes), 0));
		given(this.arcusClientPool.asyncBopUpsert(eq(principalKey), any(byte[].class), any(byte[].class), any(),
				any(CollectionAttributes.class)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		givenNeverExpiringIndexElements(principalKey);
		LocalDateTime base = LocalDateTime.now(ZoneOffset.UTC).withNano(0);
		givenIndexElements(principalKey,
				indexElement("session-id", this.arcusRepository.getEFlag(base.plusSeconds(1800))));
		MapSession cached = new MapSession("session-id");
		cached.setMaxInactiveInterval(Duration.ofSeconds(-1));
		cached.setAttribute(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, "john");
		ArcusSession session = this.arcusRepository.new ArcusSession(cached, false);

		session.setMaxInactiveInterval(Duration.ofSeconds(1800));
		this.arcusRepository.save(session);

		ArgumentCaptor<Attributes> attributes = ArgumentCaptor.forClass(Attributes.class);
		verify(this.arcusClientPool, atLeastOnce()).asyncSetAttr(eq(principalKey), attributes.capture());
		assertThat(attributes.getValue().getExpireTime())
				.isEqualTo((int) base.plusSeconds(1800 + 300).toEpochSecond(ZoneOffset.UTC));
	}

	@Test
	void findByPrincipalNameWhenLastNeverExpiringSessionOfMixedIndexIsMissingThenRenewsIndexExpireTime() {
		String principalKey = this.arcusRepository.getPrincipalKey("john");
		givenInvalidIndexElementsDeleted();
		given(this.arcusClientPool.asyncMopGet(eq(getKey("missing-id")), eq(false), eq(false)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(null), 0));
		givenStoredSession("finite-id", 1800, "john");
		given(this.arcusClientPool.asyncBopDelete(eq(principalKey), any(byte[].class), any(), eq(true)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		LocalDateTime base = LocalDateTime.now(ZoneOffset.UTC).withNano(0);
		Element<Object> finite = indexElement("finite-id", this.arcusRepository.getEFlag(base.plusSeconds(1800)));
		Map<ByteArrayBKey, Element<Object>> before = elements(indexElement("missing-id", neverExpireEFlag()), finite);
		given(this.arcusClientPool.asyncBopGet(eq(principalKey), any(byte[].class), any(byte[].class), eq(null),
				eq(0), eq(0), eq(false), eq(false)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(before), 0))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(elements(finite)), 0));
		given(this.arcusClientPool.asyncSetAttr(eq(principalKey), any(Attributes.class)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		assertThat(this.arcusRepository
				.findByIndexNameAndIndexValue(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, "john"))
				.containsOnlyKeys("finite-id");

		// read once to find sessions and once more to renew the expire time of the index btree
		verify(this.arcusClientPool, times(2)).asyncBopGet(eq(principalKey), any(byte[].class), any(byte[].class),
				eq(null), eq(0), eq(0), eq(false), eq(false));
		ArgumentCaptor<Attributes> attributes = ArgumentCaptor.forClass(Attributes.class);
		verify(this.arcusClientPool).asyncSetAttr(eq(principalKey), attributes.capture());
		assertThat(attributes.getValue().getExpireTime())
				.isEqualTo((int) base.plusSeconds(1800 + 300).toEpochSecond(ZoneOffset.UTC));
	}

	@Test
	void findByPrincipalNameWhenAllSessionsNeverExpireAndOneIsMissingThenDoesNotRenewIndexExpireTime() {
		String principalKey = this.arcusRepository.getPrincipalKey("john");
		givenInvalidIndexElementsDeleted();
		given(this.arcusClientPool.asyncMopGet(eq(getKey("missing-id")), eq(false), eq(false)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(null), 0));
		givenStoredSession("alive-id", -1, "john");
		given(this.arcusClientPool.asyncBopDelete(eq(principalKey), any(byte[].class), any(), eq(true)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		givenIndexElements(principalKey,
				indexElement("missing-id", neverExpireEFlag()),
				indexElement("alive-id", neverExpireEFlag()));

		assertThat(this.arcusRepository
				.findByIndexNameAndIndexValue(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, "john"))
				.containsOnlyKeys("alive-id");

		verify(this.arcusClientPool, times(1)).asyncBopGet(eq(principalKey), any(byte[].class), any(byte[].class),
				any(), anyInt(), anyInt(), any(Boolean.class), any(Boolean.class));
		verify(this.arcusClientPool, never()).asyncSetAttr(anyString(), any());
	}

	@Test
	void findByPrincipalNameWhenOnlyNeverExpiringSessionIsMissingThenDoesNotRenewIndexExpireTime() {
		String principalKey = this.arcusRepository.getPrincipalKey("john");
		givenInvalidIndexElementsDeleted();
		given(this.arcusClientPool.asyncMopGet(eq(getKey("missing-id")), eq(false), eq(false)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(null), 0));
		given(this.arcusClientPool.asyncBopDelete(eq(principalKey), any(byte[].class), any(), eq(true)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		givenIndexElements(principalKey, indexElement("missing-id", neverExpireEFlag()));

		assertThat(this.arcusRepository
				.findByIndexNameAndIndexValue(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, "john"))
				.isEmpty();

		// the index btree is removed by dropIfEmpty, so it is not read again
		verify(this.arcusClientPool, times(1)).asyncBopGet(eq(principalKey), any(byte[].class), any(byte[].class),
				any(), anyInt(), anyInt(), any(Boolean.class), any(Boolean.class));
		verify(this.arcusClientPool, never()).asyncSetAttr(anyString(), any());
	}

	private void givenIndexElementDeleted(String principalKey, CollectionResponse response) {
		CollectionFuture<Boolean> future = new CollectionFuture<>(new CountDownLatch(0), 0);
		future.setOperation(mock(Operation.class));
		future.set(true, new CollectionOperationStatus(true, response.name(), response));
		given(this.arcusClientPool.asyncBopDelete(eq(principalKey), any(byte[].class), any(), eq(true)))
				.willReturn(future);
	}

	private void givenInvalidIndexElementsDeleted() {
		given(this.arcusClientPool.asyncBopDelete(anyString(), any(byte[].class), any(byte[].class), any(),
				eq(0), eq(true)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
	}

	@SafeVarargs
	private void givenNeverExpiringIndexElements(String principalKey, Element<Object>... elements) {
		given(this.arcusClientPool.asyncBopGet(eq(principalKey), any(byte[].class), any(byte[].class),
				any(ElementFlagFilter.class), eq(0), eq(1), eq(false), eq(false)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(elements(elements)), 0));
	}

	private void verifyIndexNotRead() {
		verify(this.arcusClientPool, never()).asyncBopGet(anyString(), any(byte[].class), any(byte[].class), any(),
				anyInt(), anyInt(), any(Boolean.class), any(Boolean.class));
	}

	private void verifyAllIndexElementsNotRead() {
		verify(this.arcusClientPool, never()).asyncBopGet(anyString(), any(byte[].class), any(byte[].class), eq(null),
				anyInt(), anyInt(), any(Boolean.class), any(Boolean.class));
	}

	private void givenStoredSession(String sessionId, int maxInactiveIntervalSeconds, String principalName) {
		Instant now = Instant.now();
		given(this.arcusClientPool.asyncMopGet(eq(getKey(sessionId)), eq(false), eq(false)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, now.toEpochMilli(),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, maxInactiveIntervalSeconds,
						ArcusSessionMapper.ATTRIBUTE_PREFIX + FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME,
						principalName)), 0));
	}

	@SafeVarargs
	private void givenIndexElements(String principalKey, Element<Object>... elements) {
		given(this.arcusClientPool.asyncBopGet(eq(principalKey), any(byte[].class), any(byte[].class), eq(null),
				eq(0), eq(0), eq(false), eq(false)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(elements(elements)), 0));
	}

	@SafeVarargs
	private Map<ByteArrayBKey, Element<Object>> elements(Element<Object>... elements) {
		Map<ByteArrayBKey, Element<Object>> map = new HashMap<>();
		for (Element<Object> element : elements) {
			map.put(new ByteArrayBKey(element.getByteArrayBkey()), element);
		}
		return map;
	}

	private Element<Object> indexElement(String sessionId, byte[] eFlag) {
		return new Element<>(this.arcusRepository.getBkey(sessionId), sessionId, eFlag);
	}

	private static byte[] neverExpireEFlag() {
		byte[] eFlag = new byte[31];
		Arrays.fill(eFlag, (byte) 0xFF);
		return eFlag;
	}

	private String getKey(String id) {
		return "spring_session:" + id;
	}

	private Map<String, Object> map(Object... objects) {
		Map<String, Object> result = new HashMap<>();
		if (objects == null) {
			return result;
		}
		for (int i = 0; i < objects.length; i += 2) {
			result.put((String) objects[i], objects[i + 1]);
		}
		return result;
	}
}
