package com.jam2in.session.data.arcus;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.transcoders.GenericJsonSerializingTranscoder;
import net.spy.memcached.transcoders.SerializingTranscoder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.BDDMockito.given;

/**
 * Tests for transcoder settings of {@link ArcusClientPool} when creating session repositories.
 */
@ExtendWith(MockitoExtension.class)
class ArcusClientPoolTranscoderTests {

	@Mock
	private ArcusClientPool arcusClientPool;

	@Test
	void constructor_SerializingTranscoderWithoutForceJdkSerialization_ShouldThrowException() {
		given(this.arcusClientPool.getCollectionTranscoder())
				.willReturn(SerializingTranscoder.forCollection().build());
		assertThatIllegalArgumentException()
				.isThrownBy(() -> new ArcusSessionRepository(this.arcusClientPool))
				.withMessageContaining("forceSerializeForCollection should be enabled");
	}

	@Test
	void constructor_GenericJsonTranscoderWithoutForceJsonSerialization_ShouldThrowException() {
		given(this.arcusClientPool.getCollectionTranscoder())
				.willReturn(GenericJsonSerializingTranscoder.forCollection(new ObjectMapper()).build());
		assertThatIllegalArgumentException()
				.isThrownBy(() -> new ArcusSessionRepository(this.arcusClientPool))
				.withMessageContaining("forceSerializeForCollection should be enabled");
	}

	@Test
	void constructor_GenericJsonTranscoderWithForceJsonSerialization_ShouldCreateRepository() {
		given(this.arcusClientPool.getCollectionTranscoder())
				.willReturn(GenericJsonSerializingTranscoder.forCollection(new ObjectMapper())
						.forceJsonSerializeForCollection().build());
		ArcusSessionRepository repository = new ArcusSessionRepository(this.arcusClientPool);
		assertThat(repository.getArcusClientPool()).isEqualTo(this.arcusClientPool);
	}
}