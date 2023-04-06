package com.jam2in.arcus.session;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.collection.CollectionAttributes;
import net.spy.memcached.collection.ElementValueType;
import org.springframework.session.*;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;

@Slf4j
@Component
@RequiredArgsConstructor
public class ArcusSessionRepository implements SessionRepository<ArcusSessionRepository.ArcusSession> {
    final private ArcusClientPool arcusClientPool;
    static final String DEFAULT_KEY_NAMESPACE = "arcus-session:";

    public void setSaveMode(SaveMode saveMode) {
        this.saveMode = saveMode;
    }

    public void setFlushMode(FlushMode flushMode) {
        this.flushMode = flushMode;
    }

    private SaveMode saveMode = SaveMode.ON_SET_ATTRIBUTE;

    private FlushMode flushMode = FlushMode.ON_SAVE;

    @Override
    public ArcusSession createSession() {
        MapSession session = new MapSession();
        log.debug(String.format("created arcus session with %s", session.getId()));
        ArcusSession arcusSession = new ArcusSession(session, true);
        return arcusSession;
    }

    @Override
    public void save(ArcusSession session) {
        session.save();
        log.debug(String.format("saved arcus session with %s", session.getId()));
    }

    @Override
    public ArcusSession findById(String id) {
        Map<String, Object> map = null;
        try {
            map = arcusClientPool.asyncMopGet(DEFAULT_KEY_NAMESPACE +id,false, false).get();
        } catch (InterruptedException | ExecutionException e) {
            throw new RuntimeException(e);
        }
        if(map == null)
            return null;
        MapSession session = new ArcusSessionMapper(id).mapToMapSession(map);
        return new ArcusSession(session, false);
    }

    @Override
    public void deleteById(String id) {
        ArcusSession session = findById(id);
        if(session == null)throw new IllegalArgumentException("session doesn't exists");
        arcusClientPool.asyncMopDelete(id, true);
    }

    final class ArcusSession implements Session{
        final private MapSession cached;
        final private Map<String, Object> delta = new HashMap<>();
        private boolean isNew;
        private String originalId;
        public ArcusSession(MapSession cached, boolean isNew){
            this.cached = cached;
            this.isNew = isNew;
            this.originalId = cached.getId();
            if(isNew){
                delta.put(ArcusSessionMapper.CREATION_TIME_KEY, cached.getCreationTime());
                delta.put(ArcusSessionMapper.MAX_INACTIVE_INTERNAL_KEY, cached.getMaxInactiveInterval());
                delta.put(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, cached.getLastAccessedTime());
            }
        }

        public void saveDelta(){
            String key = getSessionKey(getId());
            CollectionAttributes collectionAttributes = new CollectionAttributes();
            Duration inactiveInternal = (Duration) delta.get(ArcusSessionMapper.MAX_INACTIVE_INTERNAL_KEY);
            collectionAttributes.setExpireTime(durationToSecondInt(inactiveInternal));
            ArcusSession session = ArcusSessionRepository.this.findById(getId());
            if(session == null){
                ArcusSessionRepository.this.arcusClientPool.asyncMopCreate(key, ElementValueType.OTHERS, collectionAttributes);
                log.debug(String.format("session saved in arcus with id %s", key));
            }

            delta.forEach((attributeKey, value)->
                    ArcusSessionRepository.this.arcusClientPool.asyncMopInsert(key,
                            ArcusSessionMapper.ATTRIBUTES_PREFIX+attributeKey, value, null));
        }

        private int durationToSecondInt(Duration duration){
            return Long.valueOf(duration.getSeconds()).intValue();
        }

        private void save(){
            saveChangeSessionId();
            saveDelta();
            if(isNew)isNew = false;
        }

        private void saveChangeSessionId(){
            if(!originalId.equals(cached.getId())){
                String sessionKey = getSessionKey(cached.getId());
                ArcusSessionRepository.this.deleteById(sessionKey);
            }
            originalId = cached.getId();
        }

        private String getSessionKey(String id){
            return ArcusSessionRepository.DEFAULT_KEY_NAMESPACE + id;
        }

        @Override
        public String getId() {
            return this.cached.getId();
        }

        @Override
        public String changeSessionId() {
            return this.cached.changeSessionId();
        }

        @Override
        public <T> T getAttribute(String attributeName) {
            return null;
        }

        @Override
        public Set<String> getAttributeNames() {
            return null;
        }

        @Override
        public void setAttribute(String attributeName, Object attributeValue) {
            cached.setAttribute(attributeName, attributeValue);
            delta.put(ArcusSessionMapper.ATTRIBUTES_PREFIX+ attributeName, attributeValue);
        }

        @Override
        public void removeAttribute(String attributeName) {

        }

        @Override
        public Instant getCreationTime() {
            return cached.getCreationTime();
        }

        @Override
        public void setLastAccessedTime(Instant lastAccessedTime) {
            cached.setLastAccessedTime(lastAccessedTime);
            delta.put(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, lastAccessedTime);
        }

        @Override
        public Instant getLastAccessedTime() {
            return cached.getLastAccessedTime();
        }

        @Override
        public void setMaxInactiveInterval(Duration interval) {
            cached.setMaxInactiveInterval(interval);
            this.delta.put(ArcusSessionMapper.MAX_INACTIVE_INTERNAL_KEY, interval);
        }

        @Override
        public Duration getMaxInactiveInterval() {
            return cached.getMaxInactiveInterval();
        }

        @Override
        public boolean equals(Object obj) {
            if(!(obj instanceof Session session))return false;
            return session.getId().equals(cached.getId());
        }

        @Override
        public boolean isExpired() {
            return false;
        }
    }
}
