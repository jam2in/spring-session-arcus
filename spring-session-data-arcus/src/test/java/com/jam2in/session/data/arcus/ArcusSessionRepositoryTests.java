package com.jam2in.session.data.arcus;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jam2in.session.data.arcus.ArcusSessionRepository.ArcusSession;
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
import org.springframework.session.FlushMode;
import org.springframework.session.MapSession;
import org.springframework.session.SaveMode;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.BDDMockito.any;
import static org.mockito.BDDMockito.anyMap;
import static org.mockito.BDDMockito.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.verify;
import static org.mockito.BDDMockito.verifyNoMoreInteractions;

/**
 * Tests for {@link ArcusSessionRepository}.
 */
@ExtendWith(MockitoExtension.class)
class ArcusSessionRepositoryTests {

	private static final String TEST_SESSION_ID = "session-id";

	private static final String TEST_SESSION_KEY = getSessionKey(TEST_SESSION_ID);

	@Mock
	private ArcusClientPool arcusClientPool;

	@Captor
	private ArgumentCaptor<Map<String, Object>> delta;

	@Captor
	private ArgumentCaptor<CollectionAttributes> collectionAttributes;

	private ArcusSessionRepository sessionRepository;

	private ArcusSessionSerializer arcusSessionSerializer;

	@BeforeEach
	void setUp() {
		this.sessionRepository = new ArcusSessionRepository(this.arcusClientPool, new ObjectMapper());
		this.arcusSessionSerializer = new ArcusSessionSerializer(new ObjectMapper());
	}

	@Test
	void constructor_NullArcusClientPool_ShouldThrowException() {
		assertThatIllegalArgumentException().isThrownBy(() -> new ArcusSessionRepository(null, null))
				.withMessageContaining("arcusClientPool cannot be null");
	}

	@Test
	void setDefaultMaxInactiveInterval_ValidInterval_ShouldSetInterval() {
		this.sessionRepository.setDefaultMaxInactiveInterval(Duration.ofMinutes(10));
		assertThat(ReflectionTestUtils.getField(this.sessionRepository, "defaultMaxInactiveInterval"))
				.isEqualTo(Duration.ofMinutes(10));
	}

	@Test
	void setDefaultMaxInactiveInterval_NullInterval_ShouldThrowException() {
		assertThatIllegalArgumentException()
				.isThrownBy(() -> this.sessionRepository.setDefaultMaxInactiveInterval(null))
				.withMessage("defaultMaxInactiveInterval must not be null");
	}

	@Test
	void setArcusKeyPrefix_ValidPrefix_ShouldSetPrefix() {
		this.sessionRepository.setArcusKeyPrefix("test");
		assertThat(ReflectionTestUtils.getField(this.sessionRepository, "prefix")).isEqualTo("test");
	}

	@Test
	void setArcusKeyPrefix_NullPrefix_ShouldThrowException() {
		assertThatIllegalArgumentException().isThrownBy(() -> this.sessionRepository.setArcusKeyPrefix(null))
				.withMessage("prefix cannot be null or empty");
	}

	@Test
	void setArcusKeyPrefix_EmptyPrefix_ShouldThrowException() {
		assertThatIllegalArgumentException().isThrownBy(() -> this.sessionRepository.setArcusKeyPrefix(" "))
				.withMessage("prefix cannot be null or empty");
	}

	@Test
	void setFlushMode_ValidFlushMode_ShouldSetFlushMode() {
		this.sessionRepository.setFlushMode(FlushMode.IMMEDIATE);
		assertThat(ReflectionTestUtils.getField(this.sessionRepository, "flushMode")).isEqualTo(FlushMode.IMMEDIATE);
	}

	@Test
	void setFlushMode_NullFlushMode_ShouldThrowException() {
		assertThatIllegalArgumentException().isThrownBy(() -> this.sessionRepository.setFlushMode(null))
				.withMessage("flushMode must not be null");
	}

	@Test
	void setSaveMode_ValidSaveMode_ShouldSetSaveMode() {
		this.sessionRepository.setSaveMode(SaveMode.ON_GET_ATTRIBUTE);
		assertThat(ReflectionTestUtils.getField(this.sessionRepository, "saveMode"))
				.isEqualTo(SaveMode.ON_GET_ATTRIBUTE);
	}

	@Test
	void setSaveMode_NullSaveMode_ShouldThrowException() {
		assertThatIllegalArgumentException().isThrownBy(() -> this.sessionRepository.setSaveMode(null))
				.withMessage("saveMode must not be null");
	}

	@Test
	void createSession_DefaultMaxInactiveInterval_ShouldCreateSession() {
		ArcusSession arcusSession = this.sessionRepository.createSession();
		assertThat(arcusSession.getMaxInactiveInterval())
				.isEqualTo(Duration.ofSeconds(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS));
		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void createSession_CustomMaxInactiveInterval_ShouldCreateSession() {
		this.sessionRepository.setDefaultMaxInactiveInterval(Duration.ofMinutes(10));
		ArcusSession arcusSession = this.sessionRepository.createSession();
		assertThat(arcusSession.getMaxInactiveInterval()).isEqualTo(Duration.ofMinutes(10));
		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void createSession_ImmediateFlushMode_ShouldCreateSession() {
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(null), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);
		CollectionFuture<Map<Integer, CollectionOperationStatus>> collectionFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(collectionFuture);

		this.sessionRepository.setFlushMode(FlushMode.IMMEDIATE);
		ArcusSession session = this.sessionRepository.createSession();
		String key = getSessionKey(session.getId());

		verify(this.arcusClientPool).asyncMopPipedInsertBulk(eq(key), this.delta.capture(), this.collectionAttributes.capture());
		verify(this.arcusClientPool).asyncMopGet(eq(key), eq(false), eq(false));
		assertThat(this.delta.getValue()).hasSize(3);
		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void save_NewSession_ShouldSaveSession() {
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(null), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);
		CollectionFuture<Map<Integer, CollectionOperationStatus>> collectionFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(collectionFuture);

		ArcusSession session = this.sessionRepository.createSession();
		this.sessionRepository.save(session);
		String key = getSessionKey(session.getId());
		verify(this.arcusClientPool).asyncMopGet(eq(key), eq(false), eq(false));
		verify(this.arcusClientPool).asyncMopPipedInsertBulk(eq(key), this.delta.capture(), this.collectionAttributes.capture());
		assertThat(this.delta.getValue()).hasSize(3);
		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void save_NewSessionAndCustomKeyPrefix_ShouldSaveSession() {
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(null), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);
		CollectionFuture<Map<Integer, CollectionOperationStatus>> collectionFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(collectionFuture);

		this.sessionRepository.setArcusKeyPrefix("custom");
		ArcusSession session = this.sessionRepository.createSession();
		this.sessionRepository.save(session);
		String key = "custom_sessions:" + session.getId();
		verify(this.arcusClientPool).asyncMopGet(eq(key), eq(false), eq(false));
		verify(this.arcusClientPool).asyncMopPipedInsertBulk(eq(key), this.delta.capture(), this.collectionAttributes.capture());
		assertThat(this.delta.getValue()).hasSize(3);
		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void save_NewSessionAndChangedSessionId_ShouldSaveSession() {
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(null), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);
		CollectionFuture<Map<Integer, CollectionOperationStatus>> collectionFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(collectionFuture);

		ArcusSession session = this.sessionRepository.createSession();
		session.changeSessionId();
		this.sessionRepository.save(session);
		String key = getSessionKey(session.getId());
		verify(this.arcusClientPool).asyncMopGet(eq(key), eq(false), eq(false));
		verify(this.arcusClientPool).asyncMopPipedInsertBulk(eq(key), this.delta.capture(), this.collectionAttributes.capture());
		assertThat(this.delta.getValue()).hasSize(3);
		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void save_SessionExistsAndHasChanges_ShouldSaveSession() {
		given(this.arcusClientPool.asyncGetAttr(eq(TEST_SESSION_KEY)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new CollectionAttributes()), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(mapOf(
						ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, arcusSessionSerializer.toJson(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS),
						ArcusSessionMapper.CREATION_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + "attribute1", arcusSessionSerializer.toJson("value1"))), 0);
		given(this.arcusClientPool.asyncMopGet(eq(TEST_SESSION_KEY), eq(false), eq(false))).willReturn(getFuture);
		CollectionFuture<Map<Integer, CollectionOperationStatus>> collectionFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(collectionFuture);
		given(this.arcusClientPool.asyncMopPipedUpdateBulk(any(), anyMap()))
				.willReturn(collectionFuture);
		given(this.arcusClientPool.asyncSetAttr(eq(TEST_SESSION_KEY), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		ArcusSession session = createTestSession();
		session.setLastAccessedTime(Instant.now());
		session.setAttribute("attribute2", "value2");
		this.sessionRepository.save(session);
		verify(this.arcusClientPool).asyncGetAttr(eq(TEST_SESSION_KEY));
		verify(this.arcusClientPool).asyncMopGet(eq(TEST_SESSION_KEY), eq(false), eq(false));
		verify(this.arcusClientPool).asyncMopPipedInsertBulk(eq(TEST_SESSION_KEY), this.delta.capture(), this.collectionAttributes.capture());
		assertThat(this.delta.getValue()).hasSize(1); // only insert attribute2
		verify(this.arcusClientPool).asyncMopPipedUpdateBulk(eq(TEST_SESSION_KEY), this.delta.capture());
		assertThat(this.delta.getValue()).hasSize(1); // only update lastAccessedTime
		verify(this.arcusClientPool).asyncSetAttr(eq(TEST_SESSION_KEY), this.collectionAttributes.capture());
		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void save_SessionExistsAndNoChanges_ShouldSaveSession() {
		given(this.arcusClientPool.asyncGetAttr(eq(TEST_SESSION_KEY)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new CollectionAttributes()), 0));
		ArcusSession session = createTestSession();
		this.sessionRepository.save(session);
		verify(this.arcusClientPool).asyncGetAttr(eq(TEST_SESSION_KEY));
		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void save_WithSaveModeOnSetAttribute_ShouldSaveSession() {
		given(this.arcusClientPool.asyncGetAttr(eq(TEST_SESSION_KEY)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new CollectionAttributes()), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture = new CollectionFuture<>(new CountDownLatch(0),
				new AtomicReference<>(mapOf(ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, arcusSessionSerializer.toJson(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS),
						ArcusSessionMapper.CREATION_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + "attribute1", arcusSessionSerializer.toJson("value1"))), 0);
		given(this.arcusClientPool.asyncMopGet(eq(TEST_SESSION_KEY), eq(false), eq(false))).willReturn(getFuture);
		CollectionFuture<Map<Integer, CollectionOperationStatus>> collectionFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(collectionFuture);
		given(this.arcusClientPool.asyncSetAttr(eq(TEST_SESSION_KEY), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));


		this.sessionRepository.setSaveMode(SaveMode.ON_SET_ATTRIBUTE);
		Map<String, Object> attributes = new HashMap<>();
		attributes.put("attribute1", "value1");
		attributes.put("attribute2", "value2");
		attributes.put("attribute3", "value3");
		ArcusSession session = createTestSession(attributes);
		session.getAttribute("attribute2");
		session.setAttribute("attribute3", "value4");
		this.sessionRepository.save(session);
		verify(this.arcusClientPool).asyncGetAttr(eq(TEST_SESSION_KEY));
		verify(this.arcusClientPool)
				.asyncMopPipedInsertBulk(eq(TEST_SESSION_KEY), this.delta.capture(), this.collectionAttributes.capture());
		assertThat(this.delta.getValue()).hasSize(1);
		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void saveWithSaveModeOnGetAttribute() {
		given(this.arcusClientPool.asyncGetAttr(eq(TEST_SESSION_KEY)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new CollectionAttributes()), 0));
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture = new CollectionFuture<>(new CountDownLatch(0),
				new AtomicReference<>(mapOf(ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, arcusSessionSerializer.toJson(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS),
						ArcusSessionMapper.CREATION_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + "attribute1", arcusSessionSerializer.toJson("value1"))), 0);
		given(this.arcusClientPool.asyncMopGet(eq(TEST_SESSION_KEY), eq(false), eq(false))).willReturn(getFuture);
		CollectionFuture<Map<Integer, CollectionOperationStatus>> collectionFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(collectionFuture);

		given(this.arcusClientPool.asyncSetAttr(eq(TEST_SESSION_KEY), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		this.sessionRepository.setSaveMode(SaveMode.ON_GET_ATTRIBUTE);
		Map<String, Object> attributes = new HashMap<>();
		attributes.put("attribute1", "value1");
		attributes.put("attribute2", "value2");
		attributes.put("attribute3", "value3");
		ArcusSession session = createTestSession(attributes);
		session.getAttribute("attribute2");
		session.setAttribute("attribute3", "value4");
		this.sessionRepository.save(session);
		verify(this.arcusClientPool).asyncGetAttr(eq(TEST_SESSION_KEY));
		verify(this.arcusClientPool).asyncMopPipedInsertBulk(eq(TEST_SESSION_KEY), this.delta.capture(), this.collectionAttributes.capture());
		assertThat(this.delta.getValue()).hasSize(2);
		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void saveWithSaveModeAlways() {
		given(this.arcusClientPool.asyncGetAttr(eq(TEST_SESSION_KEY)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new CollectionAttributes()), 0));

		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> getFuture = new CollectionFuture<>(new CountDownLatch(0),
				new AtomicReference<>(mapOf(ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, arcusSessionSerializer.toJson(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS),
						ArcusSessionMapper.CREATION_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + "attribute1", arcusSessionSerializer.toJson("value1"))), 0);
		given(this.arcusClientPool.asyncMopGet(eq(TEST_SESSION_KEY), eq(false), eq(false))).willReturn(getFuture);

		CollectionFuture<Map<Integer, CollectionOperationStatus>> collectionFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(collectionFuture);
		given(this.arcusClientPool.asyncMopPipedUpdateBulk(eq(TEST_SESSION_KEY), anyMap())).willReturn(collectionFuture);

		given(this.arcusClientPool.asyncSetAttr(eq(TEST_SESSION_KEY), any()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		this.sessionRepository.setSaveMode(SaveMode.ALWAYS);
		Map<String, Object> attributes = new HashMap<>();
		attributes.put("attribute1", "value1");
		attributes.put("attribute2", "value2");
		attributes.put("attribute3", "value3");
		ArcusSession session = createTestSession(attributes);
		session.getAttribute("attribute2");
		session.setAttribute("attribute3", "value4");
		this.sessionRepository.save(session);
		verify(this.arcusClientPool).asyncGetAttr(eq(TEST_SESSION_KEY));
		verify(this.arcusClientPool).asyncMopPipedInsertBulk(eq(TEST_SESSION_KEY), this.delta.capture(), this.collectionAttributes.capture());
		assertThat(this.delta.getValue()).hasSize(2);
		verify(this.arcusClientPool).asyncMopPipedUpdateBulk(eq(TEST_SESSION_KEY), this.delta.capture());
		assertThat(this.delta.getValue()).hasSize(1);
		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void save_SessionNotExists_ShouldThrowException() {
		given(this.arcusClientPool.asyncGetAttr(eq(TEST_SESSION_KEY)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(null), 0));

		ArcusSession session = createTestSession();
		assertThatIllegalStateException().isThrownBy(() -> this.sessionRepository.save(session))
				.withMessage("Session was invalidated");
		verify(this.arcusClientPool).asyncGetAttr(eq(TEST_SESSION_KEY));
		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void saveExpired() {
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(null), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);
		CollectionFuture<Map<Integer, CollectionOperationStatus>> collectionFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(collectionFuture);

		ArcusSession session = this.sessionRepository.createSession();
		session.setMaxInactiveInterval(Duration.ZERO);
		this.sessionRepository.save(session);
		String key = getSessionKey(session.getId());
		verify(this.arcusClientPool).asyncMopGet(eq(key), eq(false), eq(false));
		verify(this.arcusClientPool).asyncMopPipedInsertBulk(eq(key), this.delta.capture(), this.collectionAttributes.capture());
		assertThat(this.delta.getValue()).hasSize(3);
		assertTrue(this.collectionAttributes.getValue().getExpireTime() <= Instant.now().getEpochSecond());
		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void saveNegativeMaxInactiveInterval() {
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(null), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);
		CollectionFuture<Map<Integer, CollectionOperationStatus>> collectionFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(new HashMap<>()), 0);
		given(this.arcusClientPool.asyncMopPipedInsertBulk(any(), anyMap(), any()))
				.willReturn(collectionFuture);

		ArcusSession session = this.sessionRepository.createSession();
		session.setMaxInactiveInterval(Duration.ofSeconds(-10));
		this.sessionRepository.save(session);
		String key = getSessionKey(session.getId());
		verify(this.arcusClientPool).asyncMopGet(eq(key), eq(false), eq(false));
		verify(this.arcusClientPool).asyncMopPipedInsertBulk(eq(key), this.delta.capture(), this.collectionAttributes.capture());
		assertThat(this.delta.getValue()).hasSize(3);
		assertEquals(0, this.collectionAttributes.getValue().getExpireTime());
		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void findById_SessionExists_ShouldReturnSession() {
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> collectionFuture = new CollectionFuture<>(new CountDownLatch(0),
				new AtomicReference<>(mapOf(ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, arcusSessionSerializer.toJson(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS),
						ArcusSessionMapper.CREATION_TIME_KEY, arcusSessionSerializer.toJson(Instant.EPOCH.toEpochMilli()),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + "attribute1", arcusSessionSerializer.toJson("value1"))), 0);
		given(this.arcusClientPool.asyncMopGet(eq(TEST_SESSION_KEY), eq(false), eq(false)))
				.willReturn(collectionFuture);

		ArcusSession session = this.sessionRepository.findById(TEST_SESSION_ID);
		assertThat(session.getId()).isEqualTo(TEST_SESSION_ID);
		assertThat(session.getCreationTime()).isEqualTo(Instant.EPOCH);
		assertThat(session.getLastAccessedTime()).isEqualTo(now);
		assertThat(session.getMaxInactiveInterval())
				.isEqualTo(Duration.ofSeconds(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS));
		assertThat(session.getAttributeNames()).isEqualTo(Collections.singleton("attribute1"));
		assertThat(session.<String>getAttribute("attribute1")).isEqualTo("value1");
		verify(this.arcusClientPool).asyncMopGet(eq(TEST_SESSION_KEY), eq(false), eq(false));
		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void findById_SessionExistsAndIsExpired_ShouldReturnNull() {
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> collectionFuture = new CollectionFuture<>(new CountDownLatch(0),
				new AtomicReference<>(mapOf(ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, arcusSessionSerializer.toJson(Instant.EPOCH.toEpochMilli()),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, arcusSessionSerializer.toJson(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS),
						ArcusSessionMapper.CREATION_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + "attribute1", arcusSessionSerializer.toJson("value1"))), 0);
		given(this.arcusClientPool.asyncMopGet(eq(TEST_SESSION_KEY), eq(false), eq(false))).willReturn(collectionFuture);
		given(this.arcusClientPool.delete(eq(TEST_SESSION_KEY)))
				.willReturn(new OperationFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		assertThat(this.sessionRepository.findById(TEST_SESSION_ID)).isNull();
		verify(this.arcusClientPool).asyncMopGet(eq(TEST_SESSION_KEY), eq(false), eq(false));
		verify(this.arcusClientPool).delete(eq(TEST_SESSION_KEY));
		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void findById_SessionNotExists_ShouldReturnNull() {
		CollectionFuture<Map<String, Object>> getFuture =
				new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(null), 0);
		given(this.arcusClientPool.asyncMopGet(any(), eq(false), eq(false))).willReturn(getFuture);

		assertThat(this.sessionRepository.findById(TEST_SESSION_ID)).isNull();
		verify(this.arcusClientPool).asyncMopGet(eq(TEST_SESSION_KEY), eq(false), eq(false));
		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void deleteById__ShouldDeleteSession() {
		OperationFuture<Boolean> operationFuture = new OperationFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0);

		given(this.arcusClientPool.delete(eq(TEST_SESSION_KEY))).willReturn(operationFuture);
		this.sessionRepository.deleteById(TEST_SESSION_ID);
		verify(this.arcusClientPool).delete(TEST_SESSION_KEY);
		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void getArcusClientPool__ShouldReturnArcusClientPool() {
		assertThat(this.sessionRepository.getArcusClientPool()).isEqualTo(this.arcusClientPool);
		verifyNoMoreInteractions(this.arcusClientPool);
	}

	@Test
	void createSessionWhenSessionIdGeneratorThenUses() {
		this.sessionRepository.setSessionIdGenerator(() -> "test");
		ArcusSessionRepository.ArcusSession session = this.sessionRepository.createSession();
		assertThat(session.getId()).isEqualTo("test");
		assertThat(session.changeSessionId()).isEqualTo("test");
	}

	@Test
	void setSessionIdGeneratorWhenNullThenThrowsException() {
		assertThatIllegalArgumentException().isThrownBy(() -> this.sessionRepository.setSessionIdGenerator(null))
				.withMessage("sessionIdGenerator cannot be null");
	}

	@Test
	void findByIdWhenChangeSessionIdThenUsesSessionIdGenerator() {
		Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		CollectionFuture<Map<String, Object>> collectionFuture = new CollectionFuture<>(new CountDownLatch(0),
				new AtomicReference<>(mapOf(ArcusSessionMapper.CREATION_TIME_KEY, Instant.EPOCH.toEpochMilli(),
						ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, arcusSessionSerializer.toJson(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS),
						ArcusSessionMapper.CREATION_TIME_KEY, arcusSessionSerializer.toJson(now.toEpochMilli()),
						ArcusSessionMapper.ATTRIBUTE_PREFIX + "attribute1", arcusSessionSerializer.toJson("value1"))), 0);
		given(this.arcusClientPool.asyncMopGet(eq(TEST_SESSION_KEY), eq(false), eq(false)))
				.willReturn(collectionFuture);

		this.sessionRepository.setSessionIdGenerator(() -> "test");
		ArcusSession session = this.sessionRepository.findById(TEST_SESSION_ID);
		assertThat(session.getId()).isEqualTo(TEST_SESSION_ID);
		assertThat(session.changeSessionId()).isEqualTo("test");
	}

	private static String getSessionKey(String sessionId) {
		return "spring_session_sessions:" + sessionId;
	}

	private static Map<String, Object> mapOf(Object... objects) {
		Map<String, Object> result = new HashMap<>();
		if (objects != null) {
			for (int i = 0; i < objects.length; i += 2) {
				result.put((String) objects[i], objects[i + 1]);
			}
		}
		return result;
	}

	private ArcusSession createTestSession(Map<String, Object> attributes) {
		MapSession cached = new MapSession(TEST_SESSION_ID);
		cached.setCreationTime(Instant.EPOCH);
		cached.setLastAccessedTime(Instant.EPOCH);
		attributes.forEach(cached::setAttribute);
		return this.sessionRepository.new ArcusSession(cached, false);
	}

	private ArcusSession createTestSession() {
		return createTestSession(Collections.singletonMap("attribute1", "value1"));
	}
}
