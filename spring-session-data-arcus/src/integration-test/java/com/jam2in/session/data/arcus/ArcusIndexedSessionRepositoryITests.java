package com.jam2in.session.data.arcus;

import com.jam2in.session.data.arcus.ArcusIndexedSessionRepository.ArcusSession;
import com.jam2in.session.data.arcus.config.annotation.web.http.EnableArcusIndexedHttpSession;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.collection.CollectionAttributes;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.jackson2.SecurityJackson2Modules;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration
@WebAppConfiguration
@DirtiesContext
public class ArcusIndexedSessionRepositoryITests extends AbstractArcusITests {
	private static final String SPRING_SECURITY_CONTEXT = "SPRING_SECURITY_CONTEXT";

	private static final String INDEX_NAME = FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME;

	private final ArcusIndexedSessionRepository repository;

	private final ArcusClientPool arcusClientPool;

	private SecurityContext context;

	private SecurityContext changedContext;

	@Autowired
	public ArcusIndexedSessionRepositoryITests(ArcusIndexedSessionRepository repository,
											   ArcusClientPool arcusClientPool) {
		this.repository = repository;
		this.arcusClientPool = arcusClientPool;
	}

	@BeforeEach
	void setup() {
		this.context = SecurityContextHolder.createEmptyContext();
		this.context.setAuthentication(new UsernamePasswordAuthenticationToken("username-" + UUID.randomUUID(), "na",
				AuthorityUtils.createAuthorityList("ROLE_USER")));

		this.changedContext = SecurityContextHolder.createEmptyContext();
		this.changedContext.setAuthentication(new UsernamePasswordAuthenticationToken(
				"changedContext-" + UUID.randomUUID(), "na", AuthorityUtils.createAuthorityList("ROLE_USER")));
	}

	@Test
	void saveAndDelete() {
		String username = "saves-" + System.currentTimeMillis();

		ArcusSession toSave = this.repository.createSession();

		String expectedAttributeName = "a";
		String expectedAttributeValue = "b";
		toSave.setAttribute(expectedAttributeName, expectedAttributeValue);
		Authentication toSaveToken = new UsernamePasswordAuthenticationToken(username, "password",
				AuthorityUtils.createAuthorityList("ROLE_USER"));
		SecurityContext toSaveContext = SecurityContextHolder.createEmptyContext();
		toSaveContext.setAuthentication(toSaveToken);
		toSave.setAttribute(SPRING_SECURITY_CONTEXT, toSaveContext);
		toSave.setAttribute(INDEX_NAME, username);
		this.repository.save(toSave);

		assertThat(this.repository.findByIndexNameAndIndexValue(
				FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, username).keySet())
				.containsExactly(toSave.getId());

		this.repository.deleteById(toSave.getId());

		assertThat(this.repository.findById(toSave.getId())).isNull();
		assertThat(this.repository.findByIndexNameAndIndexValue(
				FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, username).keySet())
				.doesNotContain(toSave.getId());
	}

	@Test
	void putAllOnSingleAttrDoesNotRemoveOld() {
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute("a", "b");

		this.repository.save(toSave);
		toSave = this.repository.findById(toSave.getId());

		toSave.setAttribute("1", "2");

		this.repository.save(toSave);
		toSave = this.repository.findById(toSave.getId());

		Session session = this.repository.findById(toSave.getId());
		assertThat(session.getAttributeNames().size()).isEqualTo(2);
		assertThat(session.<String>getAttribute("a")).isEqualTo("b");
		assertThat(session.<String>getAttribute("1")).isEqualTo("2");

		this.repository.deleteById(toSave.getId());
	}

	@Test
	void setMaxInactiveIntervalNegative() {
		ArcusSession toSave = this.repository.createSession();
		toSave.setMaxInactiveInterval(Duration.ofSeconds(-1));

		this.repository.save(toSave);

		ArcusSession session = this.repository.findById(toSave.getId());
		assertNotNull(session);
		assertTrue(session.getMaxInactiveInterval().isNegative());
	}

	@Test
	void setMaxInactiveIntervalNegativeNeverExpiresPrincipalIndex() throws ExecutionException, InterruptedException {
		String principalName = "setMaxInactiveIntervalNegativeNeverExpiresPrincipalIndex" + UUID.randomUUID();
		ArcusSession session1 = this.repository.createSession();
		session1.setMaxInactiveInterval(Duration.ofSeconds(-1));
		session1.setAttribute(INDEX_NAME, principalName);

		this.repository.save(session1);

		ArcusSession session2 = this.repository.createSession();
		session2.setMaxInactiveInterval(Duration.ofSeconds(60));
		session2.setAttribute(INDEX_NAME, principalName);
		this.repository.save(session2);

		Map<String, ArcusSession> sessions = this.repository.findByPrincipalName(principalName);
		CollectionAttributes attrForSession =
				this.arcusClientPool.asyncGetAttr(this.repository.getSessionKey(session1.getId())).get();
		CollectionAttributes attrForIndex =
				this.arcusClientPool.asyncGetAttr(this.repository.getPrincipalKey(principalName)).get();

		assertEquals(2, sessions.size());
		assertTrue(sessions.containsKey(session1.getId()));
		assertTrue(sessions.containsKey(session2.getId()));
		assertEquals(0, attrForSession.getExpireTime());
		assertEquals(0, attrForIndex.getExpireTime());
	}

	@Test
	void deleteNeverExpiringSessionRenewsIndexExpireTime() throws ExecutionException, InterruptedException {
		String principalName = "deleteNeverExpiringSessionRenewsIndexExpireTime" + UUID.randomUUID();
		ArcusSession neverExpiring = saveSessionWithPrincipal(principalName, Duration.ofSeconds(-1));
		ArcusSession finite = saveSessionWithPrincipal(principalName, Duration.ofSeconds(60));
		assertEquals(0, getIndexAttributes(principalName).getExpireTime());

		this.repository.deleteById(neverExpiring.getId());

		CollectionAttributes attrForIndex = getIndexAttributes(principalName);
		assertThat(attrForIndex.getExpireTime()).isBetween(1, 60 + 300 + 1);
		assertThat(this.repository.findByPrincipalName(principalName).keySet()).containsExactly(finite.getId());
	}

	@Test
	void deleteNeverExpiringSessionKeepsIndexNeverExpiringWhenAnotherRemains()
			throws ExecutionException, InterruptedException {
		String principalName = "deleteNeverExpiringSessionKeepsIndexNeverExpiringWhenAnotherRemains" + UUID.randomUUID();
		ArcusSession neverExpiring1 = saveSessionWithPrincipal(principalName, Duration.ofSeconds(-1));
		ArcusSession neverExpiring2 = saveSessionWithPrincipal(principalName, Duration.ofSeconds(-1));
		saveSessionWithPrincipal(principalName, Duration.ofSeconds(60));

		this.repository.deleteById(neverExpiring1.getId());

		assertEquals(0, getIndexAttributes(principalName).getExpireTime());
		assertThat(this.repository.findByPrincipalName(principalName)).containsKey(neverExpiring2.getId());
	}

	@Test
	void deleteLastNeverExpiringSessionRemovesIndex() throws ExecutionException, InterruptedException {
		String principalName = "deleteLastNeverExpiringSessionRemovesIndex" + UUID.randomUUID();
		ArcusSession neverExpiring = saveSessionWithPrincipal(principalName, Duration.ofSeconds(-1));

		this.repository.deleteById(neverExpiring.getId());

		assertNull(getIndexAttributes(principalName));
	}

	@Test
	void deleteNeverExpiringSessionsWhenAllSessionsNeverExpire() throws ExecutionException, InterruptedException {
		String principalName = "deleteNeverExpiringSessionsWhenAllSessionsNeverExpire" + UUID.randomUUID();
		ArcusSession neverExpiring1 = saveSessionWithPrincipal(principalName, Duration.ofSeconds(-1));
		ArcusSession neverExpiring2 = saveSessionWithPrincipal(principalName, Duration.ofSeconds(-1));

		this.repository.deleteById(neverExpiring1.getId());

		assertEquals(0, getIndexAttributes(principalName).getExpireTime());
		assertThat(this.repository.findByPrincipalName(principalName).keySet())
				.containsExactly(neverExpiring2.getId());

		this.repository.deleteById(neverExpiring2.getId());

		assertNull(getIndexAttributes(principalName));
	}

	@Test
	void changeMaxInactiveIntervalFromNegativeRenewsIndexExpireTime() throws ExecutionException, InterruptedException {
		String principalName = "changeMaxInactiveIntervalFromNegativeRenewsIndexExpireTime" + UUID.randomUUID();
		ArcusSession saved = saveSessionWithPrincipal(principalName, Duration.ofSeconds(-1));
		assertEquals(0, getIndexAttributes(principalName).getExpireTime());

		ArcusSession session = this.repository.findById(saved.getId());
		session.setMaxInactiveInterval(Duration.ofSeconds(60));
		this.repository.save(session);

		assertThat(getIndexAttributes(principalName).getExpireTime()).isBetween(1, 60 + 300 + 1);
		assertThat(this.repository.findByPrincipalName(principalName).keySet()).containsExactly(saved.getId());
	}

	@Test
	void changeMaxInactiveIntervalToNegativeMakesIndexNeverExpire() throws ExecutionException, InterruptedException {
		String principalName = "changeMaxInactiveIntervalToNegativeMakesIndexNeverExpire" + UUID.randomUUID();
		ArcusSession saved = saveSessionWithPrincipal(principalName, Duration.ofSeconds(60));
		assertThat(getIndexAttributes(principalName).getExpireTime()).isPositive();

		ArcusSession session = this.repository.findById(saved.getId());
		session.setMaxInactiveInterval(Duration.ofSeconds(-1));
		this.repository.save(session);

		assertEquals(0, getIndexAttributes(principalName).getExpireTime());
	}

	@Test
	void findByPrincipalNameWhenNeverExpiringSessionIsMissingRenewsIndexExpireTime()
			throws ExecutionException, InterruptedException {
		String principalName = "findByPrincipalNameWhenNeverExpiringSessionIsMissing" + UUID.randomUUID();
		ArcusSession neverExpiring = saveSessionWithPrincipal(principalName, Duration.ofSeconds(-1));
		ArcusSession finite = saveSessionWithPrincipal(principalName, Duration.ofSeconds(60));
		// session data is removed without going through the repository (e.g. evicted)
		this.arcusClientPool.delete(this.repository.getSessionKey(neverExpiring.getId())).get();

		assertThat(this.repository.findByPrincipalName(principalName).keySet()).containsExactly(finite.getId());
		assertThat(getIndexAttributes(principalName).getExpireTime()).isBetween(1, 60 + 300 + 1);
	}

	private ArcusSession saveSessionWithPrincipal(String principalName, Duration maxInactiveInterval) {
		ArcusSession session = this.repository.createSession();
		session.setMaxInactiveInterval(maxInactiveInterval);
		session.setAttribute(INDEX_NAME, principalName);
		this.repository.save(session);
		return session;
	}

	private CollectionAttributes getIndexAttributes(String principalName)
			throws ExecutionException, InterruptedException {
		return this.arcusClientPool.asyncGetAttr(this.repository.getPrincipalKey(principalName)).get();
	}

	@Test
	void setMaxInactiveIntervalZero() {
		ArcusSession toSave = this.repository.createSession();
		toSave.setMaxInactiveInterval(Duration.ofSeconds(0));

		this.repository.save(toSave);

		assertThat(this.repository.findById(toSave.getId())).isNull();
	}

	@Test
	void setMaxInactiveIntervalZeroWithPrincipalIndex() throws ExecutionException, InterruptedException {
		String principalName = "setMaxInactiveIntervalZeroWithPrincipalIndex" + UUID.randomUUID();
		ArcusSession toSave = this.repository.createSession();
		toSave.setMaxInactiveInterval(Duration.ofSeconds(0));
		toSave.setAttribute(INDEX_NAME, principalName);

		this.repository.save(toSave);

		CollectionAttributes attrForIndex = this.arcusClientPool
				.asyncGetAttr(this.repository.getPrincipalKey(principalName)).get();
		assertThat(this.repository.findById(toSave.getId())).isNull();
		assertFalse(this.repository.findByPrincipalName(principalName).containsKey(toSave.getId()));
		assertEquals(1, attrForIndex.getCount());
	}

	@Test
	void setMaxInactiveIntervalOneMillis() throws ExecutionException, InterruptedException {
		String principalName = "setMaxInactiveIntervalOneMillis" + UUID.randomUUID();
		ArcusSession toSave = this.repository.createSession();
		toSave.setMaxInactiveInterval(Duration.ofMillis(1));
		toSave.setAttribute(INDEX_NAME, principalName);

		this.repository.save(toSave);

		CollectionAttributes attrForIndex = this.arcusClientPool
				.asyncGetAttr(this.repository.getPrincipalKey(principalName)).get();
		assertThat(this.repository.findById(toSave.getId())).isNull();
		assertFalse(this.repository.findByPrincipalName(principalName).containsKey(toSave.getId()));
		assertEquals(1, attrForIndex.getCount());
	}

	@Test
	void setMaxInactiveIntervalNegativeAndChangeId() {
		ArcusSession toSave = this.repository.createSession();
		toSave.setMaxInactiveInterval(Duration.ofSeconds(-10));

		this.repository.save(toSave);

		String originalId = toSave.getId();
		toSave.changeSessionId();

		assertThatNoException().isThrownBy(() -> this.repository.save(toSave));

		assertThat(this.repository.findById(originalId)).isNull();
		ArcusSession newSession = this.repository.findById(toSave.getId());
		assertThat(newSession).isNotNull();
		assertEquals(-10, newSession.getMaxInactiveInterval().getSeconds());
	}

	@Test
	void doNotRemoveIndexBTreeWhenOtherSessionRemained() throws ExecutionException, InterruptedException {
		String principalName = "doNotRemoveIndexBTreeWhenOtherSessionRemained" + UUID.randomUUID();
		ArcusSession session1 = this.repository.createSession();
		session1.setAttribute(INDEX_NAME, principalName);
		session1.setMaxInactiveInterval(Duration.ofSeconds(60));
		this.repository.save(session1);

		ArcusSession session2 = this.repository.createSession();
		session2.setAttribute(INDEX_NAME, principalName);
		session2.setMaxInactiveInterval(Duration.ZERO);
		this.repository.save(session2);

		Map<String, ArcusSession> sessions = this.repository.findByIndexNameAndIndexValue(INDEX_NAME, principalName);
		CollectionAttributes attributes = this.arcusClientPool.asyncGetAttr(this.repository.getPrincipalKey(principalName)).get();

		assertEquals(1, sessions.size());
		assertTrue(sessions.containsKey(session1.getId()));
		assertNotNull(attributes);
		assertTrue(attributes.getExpireTime() >= 360);
	}

	@Test
	void findByPrincipalName() {
		String principalName = "findByPrincipalName" + UUID.randomUUID();
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(INDEX_NAME, principalName);

		this.repository.save(toSave);

		Map<String, ArcusSession> findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME,
				principalName);

		assertThat(findByPrincipalName).hasSize(1);
		assertThat(findByPrincipalName.keySet()).containsOnly(toSave.getId());

		this.repository.deleteById(toSave.getId());

		findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME, principalName);

		assertThat(findByPrincipalName).hasSize(0);
		assertThat(findByPrincipalName.keySet()).doesNotContain(toSave.getId());
	}

	@Test
	void findByPrincipalNameExpireRemovesIndex() {
		String principalName = "findByPrincipalNameExpireRemovesIndex" + UUID.randomUUID();
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(INDEX_NAME, principalName);
		toSave.setMaxInactiveInterval(Duration.ofMillis(1));

		this.repository.save(toSave);

		Map<String, ArcusSession> findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME,
				principalName);

		assertThat(findByPrincipalName).hasSize(0);
		assertThat(findByPrincipalName.keySet()).doesNotContain(toSave.getId());
	}

	@Test
	void findByPrincipalNameNoPrincipalNameChange() {
		String principalName = "findByPrincipalNameNoPrincipalNameChange" + UUID.randomUUID();
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(INDEX_NAME, principalName);

		this.repository.save(toSave);

		toSave.setAttribute("other", "value");
		this.repository.save(toSave);

		Map<String, ArcusSession> findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME,
				principalName);

		assertThat(findByPrincipalName).hasSize(1);
		assertThat(findByPrincipalName.keySet()).containsOnly(toSave.getId());
	}

	@Test
	void findByPrincipalNameNoPrincipalNameChangeReload() {
		String principalName = "findByPrincipalNameNoPrincipalNameChangeReload" + UUID.randomUUID();
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(INDEX_NAME, principalName);

		this.repository.save(toSave);

		toSave = this.repository.findById(toSave.getId());

		toSave.setAttribute("other", "value");
		this.repository.save(toSave);

		Map<String, ArcusSession> findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME,
				principalName);

		assertThat(findByPrincipalName).hasSize(1);
		assertThat(findByPrincipalName.keySet()).containsOnly(toSave.getId());
	}

	@Test
	void findByDeletedPrincipalName() {
		String principalName = "findByDeletedPrincipalName" + UUID.randomUUID();
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(INDEX_NAME, principalName);

		this.repository.save(toSave);

		toSave.setAttribute(INDEX_NAME, null);
		this.repository.save(toSave);

		Map<String, ArcusSession> findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME,
				principalName);

		assertThat(findByPrincipalName).isEmpty();
	}

	@Test
	void findByChangedPrincipalName() {
		String principalName = "findByChangedPrincipalName" + UUID.randomUUID();
		String principalNameChanged = "findByChangedPrincipalName" + UUID.randomUUID();
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(INDEX_NAME, principalName);

		this.repository.save(toSave);

		toSave.setAttribute(INDEX_NAME, principalNameChanged);
		this.repository.save(toSave);

		Map<String, ArcusSession> findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME,
				principalName);
		assertThat(findByPrincipalName).isEmpty();

		findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME, principalNameChanged);

		assertThat(findByPrincipalName).hasSize(1);
		assertThat(findByPrincipalName.keySet()).containsOnly(toSave.getId());
	}

	@Test
	void findByDeletedPrincipalNameReload() {
		String principalName = "findByDeletedPrincipalName" + UUID.randomUUID();
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(INDEX_NAME, principalName);

		this.repository.save(toSave);

		ArcusSession getSession = this.repository.findById(toSave.getId());
		getSession.setAttribute(INDEX_NAME, null);
		this.repository.save(getSession);

		Map<String, ArcusSession> findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME,
				principalName);

		assertThat(findByPrincipalName).isEmpty();
	}

	@Test
	void findByChangedPrincipalNameReload() {
		String principalName = "findByChangedPrincipalName" + UUID.randomUUID();
		String principalNameChanged = "findByChangedPrincipalName" + UUID.randomUUID();
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(INDEX_NAME, principalName);

		this.repository.save(toSave);

		ArcusSession getSession = this.repository.findById(toSave.getId());

		getSession.setAttribute(INDEX_NAME, principalNameChanged);
		this.repository.save(getSession);

		Map<String, ArcusSession> findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME,
				principalName);
		assertThat(findByPrincipalName).isEmpty();

		findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME, principalNameChanged);

		assertThat(findByPrincipalName).hasSize(1);
		assertThat(findByPrincipalName.keySet()).containsOnly(toSave.getId());
	}

	@Test
	void findBySecurityPrincipalName() {
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(SPRING_SECURITY_CONTEXT, this.context);

		this.repository.save(toSave);

		Map<String, ArcusSession> findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME,
				getSecurityName());

		assertThat(findByPrincipalName).hasSize(1);
		assertThat(findByPrincipalName.keySet()).containsOnly(toSave.getId());

		this.repository.deleteById(toSave.getId());

		findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME, getSecurityName());

		assertThat(findByPrincipalName).hasSize(0);
		assertThat(findByPrincipalName.keySet()).doesNotContain(toSave.getId());
	}

	@Test
	void findBySecurityPrincipalNameExpireRemovesIndex() {
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(SPRING_SECURITY_CONTEXT, this.context);
		toSave.setMaxInactiveInterval(Duration.ofMillis(1));

		this.repository.save(toSave);

		Map<String, ArcusSession> findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME,
				getSecurityName());

		assertThat(findByPrincipalName).hasSize(0);
		assertThat(findByPrincipalName.keySet()).doesNotContain(toSave.getId());
	}

	@Test
	void findByPrincipalNameNoSecurityPrincipalNameChange() {
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(SPRING_SECURITY_CONTEXT, this.context);

		this.repository.save(toSave);

		toSave.setAttribute("other", "value");
		this.repository.save(toSave);

		Map<String, ArcusSession> findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME,
				getSecurityName());

		assertThat(findByPrincipalName).hasSize(1);
		assertThat(findByPrincipalName.keySet()).containsOnly(toSave.getId());
	}

	@Test
	void findByPrincipalNameNoSecurityPrincipalNameChangeReload() {
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(SPRING_SECURITY_CONTEXT, this.context);

		this.repository.save(toSave);

		toSave = this.repository.findById(toSave.getId());

		toSave.setAttribute("other", "value");
		this.repository.save(toSave);

		Map<String, ArcusSession> findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME,
				getSecurityName());

		assertThat(findByPrincipalName).hasSize(1);
		assertThat(findByPrincipalName.keySet()).containsOnly(toSave.getId());
	}

	@Test
	void findByDeletedSecurityPrincipalName() {
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(SPRING_SECURITY_CONTEXT, this.context);

		this.repository.save(toSave);

		toSave.setAttribute(SPRING_SECURITY_CONTEXT, null);
		this.repository.save(toSave);

		Map<String, ArcusSession> findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME,
				getSecurityName());

		assertThat(findByPrincipalName).isEmpty();
	}

	@Test
	void findByChangedSecurityPrincipalName() {
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(SPRING_SECURITY_CONTEXT, this.context);

		this.repository.save(toSave);

		toSave.setAttribute(SPRING_SECURITY_CONTEXT, this.changedContext);
		this.repository.save(toSave);

		Map<String, ArcusSession> findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME,
				getSecurityName());
		assertThat(findByPrincipalName).isEmpty();

		findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME, getChangedSecurityName());

		assertThat(findByPrincipalName).hasSize(1);
		assertThat(findByPrincipalName.keySet()).containsOnly(toSave.getId());
	}

	@Test
	void findByDeletedSecurityPrincipalNameReload() {
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(SPRING_SECURITY_CONTEXT, this.context);

		this.repository.save(toSave);

		ArcusSession getSession = this.repository.findById(toSave.getId());
		getSession.setAttribute(INDEX_NAME, null);
		this.repository.save(getSession);

		Map<String, ArcusSession> findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME,
				getChangedSecurityName());

		assertThat(findByPrincipalName).isEmpty();
	}

	@Test
	void findByChangedSecurityPrincipalNameReload() {
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(SPRING_SECURITY_CONTEXT, this.context);

		this.repository.save(toSave);

		ArcusSession getSession = this.repository.findById(toSave.getId());

		getSession.setAttribute(SPRING_SECURITY_CONTEXT, this.changedContext);
		this.repository.save(getSession);

		Map<String, ArcusSession> findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME,
				getSecurityName());
		assertThat(findByPrincipalName).isEmpty();

		findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME, getChangedSecurityName());

		assertThat(findByPrincipalName).hasSize(1);
		assertThat(findByPrincipalName.keySet()).containsOnly(toSave.getId());
	}

	@Test
	void changeSessionIdWhenSessionExpiresThenRemovesAllPrincipalIndexIds() {
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(SPRING_SECURITY_CONTEXT, this.context);

		this.repository.save(toSave);
		String usernameSessionKey = "ArcusIndexedSessionRepositoryITests_index_" + INDEX_NAME + ":" + getSecurityName();

		ArcusSession findById = this.repository.findById(toSave.getId());
		String originalFindById = findById.getId();

		Map<String, ArcusSession> sessions = this.repository.findByPrincipalName(getSecurityName());
		assertThat(sessions.keySet()).contains(originalFindById);

		String changeSessionId = findById.changeSessionId();
		findById.setAttribute(SPRING_SECURITY_CONTEXT, this.context);

		this.repository.save(findById);

		sessions = this.repository.findByPrincipalName(getSecurityName());
		assertThat(sessions.keySet()).doesNotContain(originalFindById);
		assertThat(sessions.keySet()).contains(changeSessionId);

		findById.setMaxInactiveInterval(Duration.ofMillis(1));
		this.repository.save(findById);

		assertThat(this.repository.findByIndexNameAndIndexValue(
				FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, usernameSessionKey))
				.isEmpty();
	}

	@Test
	void changeSessionIdWhenPrincipalNameChangesThenNewPrincipalMapsToNewSessionId() {
		String principalName = "findByChangedPrincipalName" + UUID.randomUUID();
		String principalNameChanged = "findByChangedPrincipalName" + UUID.randomUUID();
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(INDEX_NAME, principalName);

		this.repository.save(toSave);

		ArcusSession findById = this.repository.findById(toSave.getId());
		String changeSessionId = findById.changeSessionId();
		findById.setAttribute(INDEX_NAME, principalNameChanged);
		this.repository.save(findById);

		Map<String, ArcusSession> findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME,
				principalName);
		assertThat(findByPrincipalName).isEmpty();

		findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME, principalNameChanged);

		assertThat(findByPrincipalName).hasSize(1);
		assertThat(findByPrincipalName.keySet()).containsOnly(changeSessionId);
	}

	@Test
	void changeSessionIdWhenPrincipalNameChangesFromNullThenIndexShouldNotBeCreated() {
		String principalName = null;
		String principalNameChanged = "findByChangedPrincipalName" + UUID.randomUUID();
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(INDEX_NAME, principalName);

		this.repository.save(toSave);

		ArcusSession findById = this.repository.findById(toSave.getId());
		String changeSessionId = findById.changeSessionId();
		findById.setAttribute(INDEX_NAME, principalNameChanged);
		this.repository.save(findById);

		Map<String, ArcusSession> findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME,
				principalName);
		assertThat(findByPrincipalName).isEmpty();

		findByPrincipalName = this.repository.findByIndexNameAndIndexValue(INDEX_NAME, principalNameChanged);

		assertThat(findByPrincipalName).hasSize(1);
		assertThat(findByPrincipalName.keySet()).containsOnly(changeSessionId);
	}

	@Test
	void changeSessionIdWhenOnlyChangeId() {
		String attrName = "changeSessionId";
		String attrValue = "changeSessionId-value";
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(attrName, attrValue);

		this.repository.save(toSave);

		ArcusSession findById = this.repository.findById(toSave.getId());

		assertThat(findById.<String>getAttribute(attrName)).isEqualTo(attrValue);

		String originalFindById = findById.getId();
		String changeSessionId = findById.changeSessionId();

		this.repository.save(findById);

		assertThat(this.repository.findById(originalFindById)).isNull();

		ArcusSession findByChangeSessionId = this.repository.findById(changeSessionId);

		assertThat(findByChangeSessionId.<String>getAttribute(attrName)).isEqualTo(attrValue);
	}

	@Test
	void changeSessionIdWhenChangeTwice() {
		ArcusSession toSave = this.repository.createSession();

		this.repository.save(toSave);

		String originalId = toSave.getId();
		String changeId1 = toSave.changeSessionId();
		String changeId2 = toSave.changeSessionId();

		this.repository.save(toSave);

		assertThat(this.repository.findById(originalId)).isNull();
		assertThat(this.repository.findById(changeId1)).isNull();
		assertThat(this.repository.findById(changeId2)).isNotNull();
	}

	@Test
	void changeSessionIdWhenSetAttributeOnChangedSession() {
		String attrName = "changeSessionId";
		String attrValue = "changeSessionId-value";

		ArcusSession toSave = this.repository.createSession();

		this.repository.save(toSave);

		ArcusSession findById = this.repository.findById(toSave.getId());

		findById.setAttribute(attrName, attrValue);

		String originalFindById = findById.getId();
		String changeSessionId = findById.changeSessionId();

		this.repository.save(findById);

		assertThat(this.repository.findById(originalFindById)).isNull();

		ArcusSession findByChangeSessionId = this.repository.findById(changeSessionId);

		assertThat(findByChangeSessionId.<String>getAttribute(attrName)).isEqualTo(attrValue);
	}

	@Test
	void changeSessionIdWhenHasNotSaved() {
		ArcusSession toSave = this.repository.createSession();
		String originalId = toSave.getId();
		String changedSessionId = toSave.changeSessionId();

		this.repository.save(toSave);

		assertThat(toSave.getId()).isEqualTo(changedSessionId);
		assertThat(this.repository.findById(toSave.getId())).isNotNull();
		assertThat(this.repository.findById(originalId)).isNull();
	}

	@Test
	void changeSessionIdSaveTwice() {
		ArcusSession toSave = this.repository.createSession();
		String originalId = toSave.getId();
		toSave.changeSessionId();

		this.repository.save(toSave);
		this.repository.save(toSave);

		assertThat(this.repository.findById(toSave.getId())).isNotNull();
		assertThat(this.repository.findById(originalId)).isNull();
	}

	@Test
	void changeSessionIdFailIfSessionIsDeleted() {
		String principalName = "changeSessionIdFailIfSessionIsDeleted" + UUID.randomUUID();
		ArcusSession toSave = this.repository.createSession();
		toSave.setAttribute(INDEX_NAME, principalName);
		String sessionId = toSave.getId();
		this.repository.save(toSave);
		assertThat(this.repository.findByIndexNameAndIndexValue(INDEX_NAME, principalName).size()).isEqualTo(1);

		this.repository.deleteById(sessionId);

		toSave.changeSessionId();
		assertThrows(ArcusSystemException.class, () -> this.repository.save(toSave));

		assertThat(this.repository.findById(toSave.getId())).isNull();
		assertThat(this.repository.findById(sessionId)).isNull();
		assertThat(this.repository.findByIndexNameAndIndexValue(INDEX_NAME, principalName).size()).isEqualTo(0);
	}

	@Test
	void changeSessionIdSaveConcurrently() {
		ArcusSession toSave = this.repository.createSession();
		String originalId = toSave.getId();
		this.repository.save(toSave);

		ArcusSession copy1 = this.repository.findById(originalId);
		ArcusSession copy2 = this.repository.findById(originalId);

		copy1.changeSessionId();
		this.repository.save(copy1);
		copy2.changeSessionId();
		assertThrows(ArcusSystemException.class, () -> this.repository.save(copy2));

		assertThat(this.repository.findById(originalId)).isNull();
		assertThat(this.repository.findById(copy1.getId())).isNotNull();
		assertThat(this.repository.findById(copy2.getId())).isNull();
	}

	@Test
	void saveChangeSessionIdWhenOriginalKeyMissThenSkip() {
		ArcusSession toSave = this.repository.createSession();
		String sessionId = toSave.getId();

		this.repository.save(toSave);
		ArcusSession session = this.repository.findById(sessionId);
		this.repository.deleteById(sessionId);
		session.changeSessionId();

		assertThrows(ArcusSystemException.class,() -> this.repository.save(session));
	}

	private String getSecurityName() {
		return this.context.getAuthentication().getName();
	}

	private String getChangedSecurityName() {
		return this.changedContext.getAuthentication().getName();
	}

	@Configuration
	@EnableArcusIndexedHttpSession(prefix = "ArcusIndexedSessionRepositoryITests")
	static class Config extends BaseConfig {
	}
}
