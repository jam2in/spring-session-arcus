package com.jam2in.session.data.arcus;

import org.springframework.session.MapSession;
import org.springframework.util.Assert;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * A {@link BiFunction} that converts a {@link Map} representing Arcus map to a {@link MapSession}.
 */
public class ArcusSessionMapper implements BiFunction<String, Map<String, Object>, MapSession> {

	/**
	 * The key in the map representing {@link org.springframework.session.Session#getCreationTime()}.
	 */
	static final String CREATION_TIME_KEY = "creationTime";

	/**
	 * The key in the map representing {@link org.springframework.session.Session#getLastAccessedTime()}.
	 */
	static final String LAST_ACCESSED_TIME_KEY = "lastAccessedTime";

	/**
	 * The key in the map representing {@link org.springframework.session.Session#getMaxInactiveInterval()}.
	 */
	static final String MAX_INACTIVE_INTERVAL_KEY = "maxInactiveInterval";

	/**
	 * The prefix of the key in the map used for session attributes. For example, if the
	 * session contained an attribute named {@code attributeName}, then there would be an
	 * element in the map named {@code sessionAttr:attributeName} that mapped to its value.
	 */
	static final String ATTRIBUTE_PREFIX = "sessionAttr:";

	/**
	 * Read a numeric value. {@link Number} is used instead of a specific type because
	 * some transcoders (e.g. JSON) may decode a long value as {@link Integer} or vice versa.
	 */
	private static Number getRequiredNumber(Map<String, Object> map, String key) {
		Object value = map.get(key);
		if (value == null) {
			throw new IllegalStateException(key + " key must not be null");
		}
		return (Number) value;
	}

	@Override
	public MapSession apply(String sessionId, Map<String, Object> map) {
		Assert.hasText(sessionId, "sessionId must not be empty");
		Assert.notEmpty(map, "map must not be empty");

		MapSession session = new MapSession(sessionId);
		session.setCreationTime(Instant.ofEpochMilli(getRequiredNumber(map, CREATION_TIME_KEY).longValue()));
		session.setLastAccessedTime(Instant.ofEpochMilli(getRequiredNumber(map, LAST_ACCESSED_TIME_KEY).longValue()));
		session.setMaxInactiveInterval(Duration.ofSeconds(getRequiredNumber(map, MAX_INACTIVE_INTERVAL_KEY).longValue()));
		map.forEach((name, value) -> {
			if (name.startsWith(ATTRIBUTE_PREFIX)) {
				session.setAttribute(name.substring(ATTRIBUTE_PREFIX.length()), value);
			}
		});
		return session;
	}
}
