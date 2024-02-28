package com.jam2in.session.data.arcus;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.collection.CollectionAttributes;
import net.spy.memcached.internal.CollectionFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.session.MapSession;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ArcusSessionExpirationPolicyTests {

	private static final Long OLD_EXPIRE_TIME_MS = 1709177094L;

	@Mock
	private ArcusClientPool arcusClientPool;

	private ArcusSessionExpirationPolicy policy;

	private MapSession session;

	@Captor
	private ArgumentCaptor<CollectionAttributes> collectionAttributes;

	@BeforeEach
	void setup() {
		ArcusIndexedSessionRepository repository = new ArcusIndexedSessionRepository(this.arcusClientPool, new ObjectMapper());
		this.policy = new ArcusSessionExpirationPolicy(this.arcusClientPool, repository::getExpirationsKey,
				repository::getSessionKey, repository::handleExpired);
		this.session = new MapSession();
		this.session.setLastAccessedTime(Instant.ofEpochMilli(1429116694675L));
		this.session.setId("12345");
	}

	@Test
	void onExpirationUpdatedRemovesOriginalExpirationTimeRoundedUp() {
		given(this.arcusClientPool.asyncSopInsert(anyString(), anyString(), any(CollectionAttributes.class)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));
		given(this.arcusClientPool.asyncSopDelete(anyString(), anyString(), anyBoolean()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		long originalExpirationTimeInMs = OLD_EXPIRE_TIME_MS;
		long originalRoundedToNextMinInMs = ArcusSessionExpirationPolicy
				.roundUpToNextMinute(originalExpirationTimeInMs);
		String originalExpireKey = this.policy.getExpirationKey(originalRoundedToNextMinInMs);

		this.policy.onExpirationUpdated(originalExpirationTimeInMs, this.session);

		verify(this.arcusClientPool).asyncSopDelete(originalExpireKey, this.session.getId(), true);
	}

	@Test
	void onExpirationUpdatedDoNotSendDeleteWhenExpirationTimeDoesNotChange() {
		given(this.arcusClientPool.asyncSopInsert(anyString(), anyString(), any(CollectionAttributes.class)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		long originalExpirationTimeInMs = ArcusSessionExpirationPolicy.expiresInMillis(this.session) - 10;
		long originalRoundedToNextMinInMs = ArcusSessionExpirationPolicy
				.roundUpToNextMinute(originalExpirationTimeInMs);
		String originalExpireKey = this.policy.getExpirationKey(originalRoundedToNextMinInMs);

		this.policy.onExpirationUpdated(originalExpirationTimeInMs, this.session);

		// verify the original is not removed
		verify(this.arcusClientPool, never()).asyncSopDelete(originalExpireKey, this.session.getId(), true);
	}

	@Test
	void onExpirationUpdatedAddsExpirationTimeRoundedUp() {
		given(this.arcusClientPool.asyncSopInsert(anyString(), anyString(), any(CollectionAttributes.class)))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		long expirationTimeInMs = ArcusSessionExpirationPolicy.expiresInMillis(this.session);
		long expirationRoundedUpInMs = ArcusSessionExpirationPolicy.roundUpToNextMinute(expirationTimeInMs);
		String expectedExpireKey = this.policy.getExpirationKey(expirationRoundedUpInMs);

		this.policy.onExpirationUpdated(null, this.session);

		verify(this.arcusClientPool).asyncSopInsert(eq(expectedExpireKey), eq(this.session.getId()),
				this.collectionAttributes.capture());
		assertThat(this.collectionAttributes.getValue().getExpireTime())
				.isEqualTo((int) this.session.getMaxInactiveInterval().plusMinutes(5).getSeconds());
	}

	@Test
	void onExpirationUpdatedDeleteOnZero() {
		given(this.arcusClientPool.asyncSopDelete(anyString(), anyString(), anyBoolean()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		long originalExpirationTimeInMs = OLD_EXPIRE_TIME_MS;

		this.session.setMaxInactiveInterval(Duration.ZERO);

		this.policy.onExpirationUpdated(originalExpirationTimeInMs, this.session);

		// verify the original is removed
		verify(this.arcusClientPool).asyncSopDelete(anyString(), eq(this.session.getId()), eq(true));
		verify(this.arcusClientPool, never()).asyncSopInsert(anyString(), eq(this.session.getId()),
				any(CollectionAttributes.class));
	}

	@Test
	void onExpirationUpdatedPersistOnNegativeExpiration() {
		given(this.arcusClientPool.asyncSopDelete(anyString(), anyString(), anyBoolean()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		long originalExpirationTimeInMs = OLD_EXPIRE_TIME_MS;

		this.session.setMaxInactiveInterval(Duration.ofSeconds(-1));

		this.policy.onExpirationUpdated(originalExpirationTimeInMs, this.session);

		verify(this.arcusClientPool).asyncSopDelete(anyString(), eq(this.session.getId()), eq(true));
		verify(this.arcusClientPool, never()).asyncSopInsert(anyString(), eq(this.session.getId()),
				any(CollectionAttributes.class));
	}

	@Test
	void onDeleteRemoveExpirationEntry() {
		given(this.arcusClientPool.asyncSopDelete(anyString(), anyString(), anyBoolean()))
				.willReturn(new CollectionFuture<>(new CountDownLatch(0), new AtomicReference<>(true), 0));

		this.policy.onDelete(this.session);

		verify(this.arcusClientPool).asyncSopDelete(anyString(), eq(this.session.getId()), eq(true));
	}

}
