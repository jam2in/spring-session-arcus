package com.jam2in.session.data.arcus;

import org.junit.jupiter.api.Test;
import org.springframework.session.MapSession;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;

/**
 * Tests for {@link ArcusSessionMapper}.
 */
class ArcusSessionMapperTests {
	private ArcusSessionMapper mapper = new ArcusSessionMapper();

	@Test
	void apply_NullId_ShouldThrowException() {
		assertThatIllegalArgumentException().isThrownBy(() -> this.mapper.apply(null, Collections.emptyMap()))
				.withMessage("sessionId must not be empty");
	}

	@Test
	void apply_EmptyId_ShouldThrowException() {
		assertThatIllegalArgumentException().isThrownBy(() -> this.mapper.apply(" ", Collections.emptyMap()))
				.withMessage("sessionId must not be empty");
	}

	@Test
	void apply_NullMap_ShouldThrowException() {
		assertThatIllegalArgumentException().isThrownBy(() -> this.mapper.apply("1234", null))
				.withMessage("map must not be empty");
	}

	@Test
	void apply_EmptyMap_ShouldThrowException() {
		assertThatIllegalArgumentException().isThrownBy(() -> this.mapper.apply("1234", Collections.emptyMap()))
				.withMessage("map must not be empty");
	}

	@Test
	void apply_MapWithoutCreationTime_ShouldThrowException() {
		Map<String, Object> sessionMap = new HashMap<>();
		sessionMap.put(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, 0L);
		sessionMap.put(ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, 1800);
		assertThatIllegalStateException().isThrownBy(() -> this.mapper.apply("id", sessionMap))
				.withMessage(ArcusSessionMapper.CREATION_TIME_KEY + " key must not be null");
	}

	@Test
	void apply_MapWithoutLastAccessedTime_ShouldThrowException() {
		Map<String, Object> sessionMap = new HashMap<>();
		sessionMap.put(ArcusSessionMapper.CREATION_TIME_KEY, 0L);
		sessionMap.put(ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, 1800);
		assertThatIllegalStateException().isThrownBy(() -> this.mapper.apply("id", sessionMap))
				.withMessage(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY + " key must not be null");
	}

	@Test
	void apply_MapWithoutMaxInactiveInterval_ShouldThrowException() {
		Map<String, Object> sessionMap = new HashMap<>();
		sessionMap.put(ArcusSessionMapper.CREATION_TIME_KEY, 0L);
		sessionMap.put(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, 0L);
		assertThatIllegalStateException().isThrownBy(() -> this.mapper.apply("id", sessionMap))
				.withMessage(ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY + " key must not be null");
	}

	@Test
	void apply_ValidMap_ShouldReturnSession() {
		Map<String, Object> sessionMap = new HashMap<>();
		sessionMap.put(ArcusSessionMapper.CREATION_TIME_KEY, 0L);
		sessionMap.put(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, 0L);
		sessionMap.put(ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, 1800);
		sessionMap.put(ArcusSessionMapper.ATTRIBUTE_PREFIX + "existing", "value");
		sessionMap.put(ArcusSessionMapper.ATTRIBUTE_PREFIX + "missing", null);
		MapSession session = this.mapper.apply("id", sessionMap);
		assertThat(session.getId()).isEqualTo("id");
		assertThat(session.getCreationTime()).isEqualTo(Instant.ofEpochMilli(0));
		assertThat(session.getLastAccessedTime()).isEqualTo(Instant.ofEpochMilli(0));
		assertThat(session.getMaxInactiveInterval()).isEqualTo(Duration.ofMinutes(30));
		assertThat(session.getAttributeNames()).hasSize(1);
		assertThat((String) session.getAttribute("existing")).isEqualTo("value");
	}

}
