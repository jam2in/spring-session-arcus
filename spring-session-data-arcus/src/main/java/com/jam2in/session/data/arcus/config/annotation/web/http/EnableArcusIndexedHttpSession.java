package com.jam2in.session.data.arcus.config.annotation.web.http;

import com.jam2in.session.data.arcus.ArcusIndexedSessionRepository;
import org.springframework.context.annotation.Import;
import org.springframework.session.FlushMode;
import org.springframework.session.MapSession;
import org.springframework.session.SaveMode;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Add this annotation to an {@code @Configuration} class to expose the
 * {@link org.springframework.session.web.http.SessionRepositoryFilter} as a bean named {@code springSessionRepositoryFilter}
 * and backed by {@link ArcusIndexedSessionRepository}. In order to leverage the annotation, a
 * single {@link net.spy.memcached.ArcusClientPool} must be provided.
 * <p>
 * More advanced configurations can extend {@link ArcusIndexedHttpSessionConfiguration}
 * instead.
 *
 * @see org.springframework.session.config.annotation.web.http.EnableSpringHttpSession
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Documented
@Import(ArcusIndexedHttpSessionConfiguration.class)
public @interface EnableArcusIndexedHttpSession {

	/**
	 * The session timeout in seconds. By default, it is set to 1800 seconds (30 minutes).
	 * 0 indicates that the session will be expired immediately.
	 * negative integer indicates that the session will never be expired.
	 * @return the seconds a session can be inactive before expiring
	 */
	int maxInactiveIntervalInSeconds() default MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS;

	/**
	 * Defines a unique prefix for keys. The value is used to isolate sessions by
	 * changing the key prefix from default {@code spring_session} to the given value.
	 * It cannot contain {@code ':'}.
	 * <p>
	 * For example, if you had an application named "Application A" that needed to keep
	 * the sessions isolated from "Application B" you could set two different values for
	 * the applications and they could function within the same Arcus instance.
	 * @return the unique namespace for keys
	 */
	String prefix() default ArcusIndexedSessionRepository.DEFAULT_PREFIX;

	/**
	 * Flush mode for the Arcus sessions. The default is {@code ON_SAVE} which only
	 * updates the backing Arcus when {@link org.springframework.session.SessionRepository#save(org.springframework.session.Session)} is invoked.
	 * In a web environment this happens just before the HTTP response is committed.
	 * <p>
	 * Setting the value to {@code IMMEDIATE} will ensure that the any updates to the
	 * Session are immediately written to the Arcus instance.
	 * @return the {@link FlushMode} to use
	 */
	FlushMode flushMode() default FlushMode.ON_SAVE;

	/**
	 * Save mode for the session. The default is {@link SaveMode#ON_SET_ATTRIBUTE}, which
	 * only saves changes made to session.
	 * @return the save mode
	 */
	SaveMode saveMode() default SaveMode.ON_SET_ATTRIBUTE;
}
