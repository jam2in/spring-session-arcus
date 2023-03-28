package com.jam2in.arcus.session;

import net.spy.memcached.ArcusClient;
import net.spy.memcached.ConnectionFactoryBuilder;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

//@ExtendWith(MockitoExtension.class)
class ArcusSessionRepositoryTest {

    static private ArcusSessionRepository sessionRepository;

    @BeforeAll
    static public void set(){
        sessionRepository = new ArcusSessionRepository(ArcusClient.createArcusClientPool("127.0.0.1:2181","test", new ConnectionFactoryBuilder(), 10));
    }
    @Test
    void createSession() {
        ArcusSessionRepository.ArcusSession session = sessionRepository.createSession();
        assertNotNull(session);
        assertNotNull(session.getId());
        assertNotNull(session.getCreationTime());
        assertNotNull(session.getMaxInactiveInterval());
        assertNotNull(session.getLastAccessedTime());
        ArcusSessionRepository.ArcusSession otherSession = sessionRepository.createSession();
        assertNotEquals(session, otherSession);
    }

    @Test
    void save() {
        ArcusSessionRepository.ArcusSession session = sessionRepository.createSession();
        assertDoesNotThrow(()->sessionRepository.save(session));
        sessionRepository.deleteById(session.getId());
    }

    @Test
    void findById() {
        ArcusSessionRepository.ArcusSession session = sessionRepository.createSession();
        assertNull(sessionRepository.findById(session.getId()));
        sessionRepository.save(session);
        ArcusSessionRepository.ArcusSession foundSession = sessionRepository.findById(session.getId());
        assertEquals(session, foundSession);
    }

    @Test
    void deleteById() {
        ArcusSessionRepository.ArcusSession session = sessionRepository.createSession();
        assertThrows(IllegalArgumentException.class, ()->sessionRepository.deleteById(session.getId()));
        ArcusSessionRepository.ArcusSession byId = sessionRepository.findById(session.getId());
        assertNull(byId);
    }
}