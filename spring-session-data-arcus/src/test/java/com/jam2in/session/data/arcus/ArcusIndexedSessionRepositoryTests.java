package com.jam2in.session.data.arcus;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jam2in.session.data.arcus.ArcusIndexedSessionRepository.ArcusSession;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.collection.CollectionAttributes;
import net.spy.memcached.internal.CollectionFuture;
import net.spy.memcached.internal.OperationFuture;
import net.spy.memcached.ops.CollectionOperationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.FlushMode;
import org.springframework.session.MapSession;
import org.springframework.session.SaveMode;
import org.springframework.session.Session;
import org.springframework.session.events.AbstractSessionEvent;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.atLeastOnce;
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

	private ObjectMapper objectMapper;

	@Mock
	private ApplicationEventPublisher publisher;

	@Captor
	private ArgumentCaptor<AbstractSessionEvent> event;

	@Captor
	private ArgumentCaptor<Map<String, Object>> delta;

	@Captor
	private ArgumentCaptor<CollectionAttributes> collectionAttributes;

	private MapSession cached;

	private ArcusIndexedSessionRepository arcusRepository;

	private ArcusSessionSerializer arcusSessionSerializer;

	@BeforeEach
	void setup() {
		this.objectMapper = new ObjectMapper();
		this.arcusRepository = new ArcusIndexedSessionRepository(this.arcusClientPool, objectMapper);
		this.arcusSessionSerializer = new ArcusSessionSerializer(objectMapper);

		this.cached = new MapSession();
		this.cached.setId("session-id");
		this.cached.setCreationTime(Instant.ofEpochMilli(1404360000000L));
		this.cached.setLastAccessedTime(Instant.ofEpochMilli(1404360000000L));
	}

	@Test
	void setApplicationEventPublisherNull() {
		assertThatIllegalArgumentException().isThrownBy(() -> this.arcusRepository.setApplicationEventPublisher(null))
				.withMessage("applicationEventPublisher cannot be null");
	}

	@Test
	void changeSessionIdWhenNotSaved() {
		CollectionFuture<Map<Integer, CollectionOperationStatus>> collectionFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(collectionFuture);
		given(this.arcusClientPool.asyncSopInsert(anyString(), any(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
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
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, arcusSessionSerializer.toJson(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS),
						ArcusSessionMapper.CREATION_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + "attribute1", arcusSessionSerializer.toJson("value1"))), 0);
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
		given(this.arcusClientPool.asyncSopInsert(anyString(), any(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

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
	void publishEventWhenCreateSession() {
		this.arcusRepository.setApplicationEventPublisher(this.publisher);

		Session session = this.arcusRepository.createSession();

		verify(this.publisher).publishEvent(this.event.capture());
		assertThat(this.event.getValue().getSessionId()).isEqualTo(session.getId());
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
		given(this.arcusClientPool.asyncSopInsert(anyString(), any(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		ArcusSession session = this.arcusRepository.createSession();

		this.arcusRepository.save(session);

		verify(this.arcusClientPool, times(1))
				.asyncMopPipedInsertBulk(anyString(), this.delta.capture(), this.collectionAttributes.capture());
		Map<String, Object> delta = this.delta.getValue();
		assertThat(delta).hasSize(3);
		Object creationTime = delta.get(ArcusSessionMapper.CREATION_TIME_KEY);
		assertThat(arcusSessionSerializer.fromJson((String) creationTime))
				.isEqualTo(session.getCreationTime().toEpochMilli());
		assertThat(arcusSessionSerializer.fromJson((String) delta.get(ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY)))
				.isEqualTo((int) Duration.ofSeconds(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS).getSeconds());
		assertThat(arcusSessionSerializer.fromJson((String) delta.get(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY)))
				.isEqualTo(session.getCreationTime().toEpochMilli());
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
		given(this.arcusClientPool.asyncSopInsert(anyString(), any(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, arcusSessionSerializer.toJson(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS),
						ArcusSessionMapper.CREATION_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + "attribute1", arcusSessionSerializer.toJson("value1"))), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		ArcusSession session = this.arcusRepository.new ArcusSession(this.cached, false);
		session.setLastAccessedTime(Instant.ofEpochMilli(12345678L));

		this.arcusRepository.save(session);

		verify(this.arcusClientPool, times(1)).asyncMopPipedUpdateBulk(anyString(), this.delta.capture());
		assertThat(this.delta.getValue()).isEqualTo(map(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY,
				arcusSessionSerializer.toJson(session.getLastAccessedTime().toEpochMilli())));
	}

	@Test
	void saveSetAttribute() {
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, arcusSessionSerializer.toJson(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS),
						ArcusSessionMapper.CREATION_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + "attribute1", arcusSessionSerializer.toJson("value1"))), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);
		CollectionFuture<Map<Integer, CollectionOperationStatus>> insertFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(insertFuture);
		given(this.arcusClientPool.asyncSetAttr(anyString(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		given(this.arcusClientPool.asyncSopInsert(anyString(), any(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		String attrName = "attrName";
		ArcusSession session = this.arcusRepository.new ArcusSession(new MapSession(), false);
		session.setAttribute(attrName, "attrValue");

		this.arcusRepository.save(session);

		verify(this.arcusClientPool, times(1)).asyncMopPipedInsertBulk(anyString(), this.delta.capture(), this.collectionAttributes.capture());
		assertThat(this.delta.getValue()).isEqualTo(map(ArcusIndexedSessionRepository.getSessionAttrNameKey(attrName),
				arcusSessionSerializer.toJson(session.getAttribute(attrName))));
	}

	@Test
	void saveRemoveAttribute() throws JsonProcessingException {
		String attrName = "attrName";
		CollectionFuture<Map<Integer, CollectionOperationStatus>> updateFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedUpdateBulk(any(), anyMap()))
				.willReturn(updateFuture);
		given(this.arcusClientPool.asyncSetAttr(anyString(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		given(this.arcusClientPool.asyncSopInsert(anyString(), any(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, arcusSessionSerializer.toJson(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS),
						ArcusSessionMapper.CREATION_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + attrName, arcusSessionSerializer.toJson("value1"))), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		ArcusSession session = this.arcusRepository.new ArcusSession(new MapSession(), false);
		session.removeAttribute(attrName);

		this.arcusRepository.save(session);

		verify(this.arcusClientPool, times(1)).asyncMopPipedUpdateBulk(anyString(), this.delta.capture());
		assertThat(this.delta.getValue())
				.isEqualTo(map(ArcusIndexedSessionRepository.getSessionAttrNameKey(attrName),
						byte[].class.getName() + "|" + objectMapper.writeValueAsString(new byte[0])));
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
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, arcusSessionSerializer.toJson(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS),
						ArcusSessionMapper.CREATION_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + "attribute1", arcusSessionSerializer.toJson("value1"))), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		ArcusSession session = this.arcusRepository.new ArcusSession(new MapSession(), false);
		session.setMaxInactiveInterval(Duration.ZERO);

		this.arcusRepository.save(session);

		verify(this.arcusClientPool, atLeastOnce()).asyncMopPipedUpdateBulk(anyString(), anyMap());
		verify(this.arcusClientPool, times(1)).asyncSetAttr(anyString(), this.collectionAttributes.capture());

		// Cache Item will be expired right after asyncSetAttr() called
		assertThat(Instant.ofEpochMilli((long) this.collectionAttributes.getValue().getExpireTime() * 1000))
				.isBefore(Instant.now());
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
						map(ArcusIndexedSessionRepository.getSessionAttrNameKey(attribute1),
								arcusSessionSerializer.toJson(expected.getAttribute(attribute1)),
								ArcusIndexedSessionRepository.getSessionAttrNameKey(attribute2),
								arcusSessionSerializer.toJson(expected.getAttribute(attribute2)),
								ArcusSessionMapper.CREATION_TIME_KEY,
								arcusSessionSerializer.toJson(expected.getCreationTime().toEpochMilli()),
								ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY,
								arcusSessionSerializer.toJson((int) expected.getMaxInactiveInterval().getSeconds()),
								ArcusSessionMapper.LAST_ACCESSED_TIME_KEY,
								arcusSessionSerializer.toJson(expected.getLastAccessedTime().toEpochMilli()))), 0);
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
				arcusSessionSerializer.toJson(Instant.EPOCH.toEpochMilli()),
				ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY,
				arcusSessionSerializer.toJson(1), ArcusSessionMapper.LAST_ACCESSED_TIME_KEY,
				arcusSessionSerializer.toJson(Instant.now().minus(5, ChronoUnit.MINUTES).toEpochMilli()));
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
		given(this.arcusClientPool.asyncSopGet(anyString(), eq(0), eq(false), eq(false)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(Set.of(sessionId)), 0));
		given(this.arcusClientPool.asyncSopDelete(anyString(), anyString(), eq(false)))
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
								arcusSessionSerializer.toJson(createdTime.toEpochMilli()),
								ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY,
								arcusSessionSerializer.toJson((int) maxInactive.getSeconds()),
								ArcusSessionMapper.LAST_ACCESSED_TIME_KEY,
								arcusSessionSerializer.toJson(lastAccessed.toEpochMilli()))), 0);
		given(this.arcusClientPool.asyncMopGet(anyString(), eq(false), eq(false))).willReturn(getFuture);
		given(this.arcusClientPool.asyncSopGet(anyString(), eq(0), eq(false), eq(false)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(Set.of(sessionId)), 0));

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
								arcusSessionSerializer.toJson(createdTime.toEpochMilli()),
								ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY,
								arcusSessionSerializer.toJson((int) maxInactive.getSeconds()),
								ArcusSessionMapper.LAST_ACCESSED_TIME_KEY,
								arcusSessionSerializer.toJson(lastAccessed.toEpochMilli()))), 0);
		given(this.arcusClientPool.asyncMopGet(anyString(), eq(false), eq(false))).willReturn(getFuture);
		given(this.arcusClientPool.asyncSopGet(anyString(), eq(0), eq(false), eq(false)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(sessionIds), 0));

		Map<String, ArcusSession> sessionIdToSessions = this.arcusRepository
				.findByIndexNameAndIndexValue(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, "principal");

		verify(this.arcusClientPool, times(sessionIds.size())).asyncMopGet(anyString(), eq(false), eq(false));
		assertThat(sessionIdToSessions).hasSize(3);
	}

	@Test
	void delete() {
		String attrName = "attrName";
		MapSession expected = new MapSession();
		expected.setLastAccessedTime(Instant.now().minusSeconds(60));
		expected.setAttribute(attrName, "attrValue");
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(
						map(ArcusIndexedSessionRepository.getSessionAttrNameKey(attrName),
								arcusSessionSerializer.toJson(expected.getAttribute(attrName)),
								ArcusSessionMapper.CREATION_TIME_KEY,
								arcusSessionSerializer.toJson(expected.getCreationTime().toEpochMilli()),
								ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY,
								arcusSessionSerializer.toJson((int) expected.getMaxInactiveInterval().getSeconds()),
								ArcusSessionMapper.LAST_ACCESSED_TIME_KEY,
								arcusSessionSerializer.toJson(expected.getLastAccessedTime().toEpochMilli()))), 0);
		given(this.arcusClientPool.asyncMopGet(anyString(), eq(false), eq(false))).willReturn(getFuture);
		given(this.arcusClientPool.delete(anyString()))
				.willReturn(new OperationFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		String id = expected.getId();
		this.arcusRepository.deleteById(id);

		verify(this.arcusClientPool, atLeastOnce()).delete(getKey(id));
		verify(this.arcusClientPool, never()).asyncSopDelete(anyString(), eq(getKey(id)), eq(false));
	}

	@Test
	void deleteWithIndex() {
		given(this.arcusClientPool.asyncSopDelete(anyString(), anyString(), eq(false)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		String attrName = "attrName";
		MapSession expected = new MapSession();
		expected.setLastAccessedTime(Instant.now().minusSeconds(60));
		expected.setAttribute(attrName, "attrValue");
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(
						map(ArcusIndexedSessionRepository.getSessionAttrNameKey(attrName),
								arcusSessionSerializer.toJson(expected.getAttribute(attrName)),
								ArcusSessionMapper.CREATION_TIME_KEY,
								arcusSessionSerializer.toJson(expected.getCreationTime().toEpochMilli()),
								ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY,
								arcusSessionSerializer.toJson((int) expected.getMaxInactiveInterval().getSeconds()),
								ArcusSessionMapper.LAST_ACCESSED_TIME_KEY,
								arcusSessionSerializer.toJson(expected.getLastAccessedTime().toEpochMilli()),
								"sessionAttr:" + FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME,
								arcusSessionSerializer.toJson("john"))), 0);
		given(this.arcusClientPool.asyncMopGet(anyString(), eq(false), eq(false))).willReturn(getFuture);
		given(this.arcusClientPool.delete(anyString()))
				.willReturn(new OperationFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		String id = expected.getId();
		this.arcusRepository.deleteById(id);

		verify(this.arcusClientPool, atLeastOnce()).delete(getKey(id));
		verify(this.arcusClientPool, times(1)).asyncSopDelete(anyString(), eq(id), eq(false));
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
	void publishEventWhenDeleteSession() {
		String id = "abc";
		given(this.arcusClientPool.asyncMopGet(anyString(), eq(false), eq(false)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(
						map(ArcusSessionMapper.CREATION_TIME_KEY,
								arcusSessionSerializer.toJson(Instant.EPOCH.toEpochMilli()),
								ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY,
								arcusSessionSerializer.toJson(1), ArcusSessionMapper.LAST_ACCESSED_TIME_KEY,
								arcusSessionSerializer.toJson(Instant.now().minus(5, ChronoUnit.MINUTES).toEpochMilli()))), 0));
		given(this.arcusClientPool.delete(anyString()))
				.willReturn(new OperationFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		this.arcusRepository.setApplicationEventPublisher(this.publisher);

		this.arcusRepository.deleteById(id);

		verify(this.publisher).publishEvent(this.event.capture());
		assertThat(this.event.getValue().getSessionId()).isEqualTo(id);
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
		given(this.arcusClientPool.asyncSopInsert(anyString(), any(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(null), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		this.arcusRepository.setFlushMode(FlushMode.IMMEDIATE);
		ArcusSession session = this.arcusRepository.createSession();

		verify(this.arcusClientPool, times(1))
				.asyncMopPipedInsertBulk(anyString(), this.delta.capture(), this.collectionAttributes.capture());
		Map<String, Object> delta = this.delta.getValue();
		assertThat(delta).hasSize(3);
		assertThat(arcusSessionSerializer.fromJson((String) delta.get(ArcusSessionMapper.CREATION_TIME_KEY)))
				.isEqualTo(session.getCreationTime().toEpochMilli());
		assertThat(arcusSessionSerializer.fromJson((String) delta.get(ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY)))
				.isEqualTo((int) Duration.ofSeconds(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS).getSeconds());
		assertThat(arcusSessionSerializer.fromJson((String) delta.get(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY)))
				.isEqualTo(session.getCreationTime().toEpochMilli());
	}

	@Test
	void flushModeImmediateCreateWithCustomMaxInactiveInterval() {
		CollectionFuture<Map<Integer, CollectionOperationStatus>> insertFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(insertFuture);
		given(this.arcusClientPool.asyncSopInsert(anyString(), any(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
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
		assertThat(arcusSessionSerializer.fromJson((String) delta.get(ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY)))
				.isEqualTo(60);
	}

	@Test
	void flushModeImmediateSetAttribute() {
		CollectionFuture<Map<Integer, CollectionOperationStatus>> insertFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(insertFuture);
		CollectionFuture<Map<Integer, CollectionOperationStatus>> updateFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncSopInsert(anyString(), any(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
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
				.isEqualTo(map(ArcusIndexedSessionRepository.getSessionAttrNameKey(attrName),
						arcusSessionSerializer.toJson(session.getAttribute(attrName))));
	}

	@Test
	void flushModeImmediateRemoveAttribute() {
		String attrName = "someAttribute";
		CollectionFuture<Map<Integer, CollectionOperationStatus>> updateFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedUpdateBulk(any(), anyMap()))
				.willReturn(updateFuture);
		given(this.arcusClientPool.asyncSetAttr(anyString(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		given(this.arcusClientPool.asyncSopInsert(anyString(), any(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, arcusSessionSerializer.toJson(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS),
						ArcusSessionMapper.CREATION_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + attrName, arcusSessionSerializer.toJson("value1"))), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		this.arcusRepository.setFlushMode(FlushMode.IMMEDIATE);
		ArcusSession session = this.arcusRepository.createSession();
		session.removeAttribute(attrName);

		verify(this.arcusClientPool, times(2)).asyncMopPipedUpdateBulk(anyString(), this.delta.capture());
		Map<String, Object> delta = this.delta.getValue();
		assertThat(delta)
				.hasSize(1)
				.isEqualTo(map(ArcusIndexedSessionRepository.getSessionAttrNameKey(attrName),
						arcusSessionSerializer.toJson(session.getAttribute(attrName))));
	}

	@Test
	void flushModeSetMaxInactiveIntervalInSeconds() {
		CollectionFuture<Map<Integer, CollectionOperationStatus>> updateFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedUpdateBulk(any(), anyMap())).willReturn(updateFuture);
		given(this.arcusClientPool.asyncSopInsert(anyString(), any(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		given(this.arcusClientPool.asyncSetAttr(anyString(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, arcusSessionSerializer.toJson(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS),
						ArcusSessionMapper.CREATION_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()))), 0);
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
		given(this.arcusClientPool.asyncSopInsert(anyString(), any(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, arcusSessionSerializer.toJson(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS),
						ArcusSessionMapper.CREATION_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()))), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		this.arcusRepository.setFlushMode(FlushMode.IMMEDIATE);
		ArcusSession session = this.arcusRepository.createSession();

		session.setLastAccessedTime(Instant.now());

		verify(this.arcusClientPool, times(2)).asyncMopPipedUpdateBulk(anyString(), this.delta.capture());
		Map<String, Object> delta = this.delta.getValue();
		assertThat(delta)
				.hasSize(1)
				.isEqualTo(map(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY,
						arcusSessionSerializer.toJson(session.getLastAccessedTime().toEpochMilli())));
	}

	@Test
	void setFlushModeNull() {
		assertThatIllegalArgumentException().isThrownBy(() -> this.arcusRepository.setFlushMode(null))
				.withMessage("flushMode cannot be null");
	}

	@Test
	void setCleanupCronNull() {
		assertThatIllegalArgumentException().isThrownBy(() -> this.arcusRepository.setCleanupCron(null))
				.withMessage("cleanupCron must not be null");
	}

	@Test
	void setCleanupCronInvalid() {
		assertThatIllegalArgumentException().isThrownBy(() -> this.arcusRepository.setCleanupCron("test"))
				.withMessage("cleanupCron must be valid");
	}

	@Test
	void setCleanupCronDisabled() {
		this.arcusRepository.setCleanupCron(Scheduled.CRON_DISABLED);
		this.arcusRepository.afterPropertiesSet();
		assertThat(this.arcusRepository).extracting("taskScheduler").isNull();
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
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, arcusSessionSerializer.toJson(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS),
						ArcusSessionMapper.CREATION_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()))), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		String prefix = "kr_billing";
		this.arcusRepository.setArcusKeyPrefix(prefix);
		ArcusSession session = this.arcusRepository.new ArcusSession(new MapSession(), false);
		session.setMaxInactiveInterval(Duration.ZERO);

		this.arcusRepository.save(session);

		String id = session.getId();
		verify(this.arcusClientPool, atLeastOnce()).asyncSetAttr(eq(prefix + "_sessions:" + id),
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
		given(this.arcusClientPool.asyncSopInsert(anyString(), any(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, arcusSessionSerializer.toJson(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS),
						ArcusSessionMapper.CREATION_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()))), 0);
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
		given(this.arcusClientPool.asyncSopInsert(anyString(), any(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, arcusSessionSerializer.toJson(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS),
						ArcusSessionMapper.CREATION_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()))), 0);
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

		verify(this.arcusClientPool, times(1)).asyncMopPipedInsertBulk(anyString(), this.delta.capture(), any());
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
		given(this.arcusClientPool.asyncSopInsert(anyString(), any(), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(map(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, arcusSessionSerializer.toJson(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS),
						ArcusSessionMapper.CREATION_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()))), 0);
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

		verify(this.arcusClientPool, times(1)).asyncMopPipedInsertBulk(anyString(), this.delta.capture(), any());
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
						map(ArcusIndexedSessionRepository.getSessionAttrNameKey(attribute1),
								arcusSessionSerializer.toJson(expected.getAttribute(attribute1)),
								ArcusIndexedSessionRepository.getSessionAttrNameKey(attribute2),
								arcusSessionSerializer.toJson(expected.getAttribute(attribute2)),
								ArcusSessionMapper.CREATION_TIME_KEY,
								arcusSessionSerializer.toJson(expected.getCreationTime().toEpochMilli()),
								ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY,
								arcusSessionSerializer.toJson((int) expected.getMaxInactiveInterval().getSeconds()),
								ArcusSessionMapper.LAST_ACCESSED_TIME_KEY,
								arcusSessionSerializer.toJson(expected.getLastAccessedTime().toEpochMilli()))), 0);
		given(this.arcusClientPool.asyncMopGet(anyString(), eq(false), eq(false))).willReturn(getFuture);

		ArcusSession session = this.arcusRepository.findById(expected.getId());
		String oldSessionId = session.getId();
		String newSessionId = session.changeSessionId();
		assertThat(oldSessionId).isEqualTo("original");
		assertThat(newSessionId).isEqualTo("test");
	}

	private String getKey(String id) {
		return "spring_session_sessions:" + id;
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
