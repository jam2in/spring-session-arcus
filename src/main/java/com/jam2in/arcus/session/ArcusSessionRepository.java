package com.jam2in.arcus.session;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.collection.CollectionAttributes;
import net.spy.memcached.collection.CollectionResponse;
import net.spy.memcached.collection.ElementValueType;
import net.spy.memcached.internal.CollectionFuture;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.session.*;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;

import java.time.Duration;
import java.time.Instant;
import java.util.AbstractMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Component
public class ArcusSessionRepository implements SessionRepository<ArcusSessionRepository.ArcusSession> {
    @Autowired
    private ObjectMapper objectMapper;
    final private ArcusClientPool arcusClientPool;
    public static final String DEFAULT_KEY_NAMESPACE = "spring:session";
    private Duration defaultMaxInactiveInterval = Duration.ofSeconds(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS);

    private String keyNamespace = DEFAULT_KEY_NAMESPACE + ":";

    private FlushMode flushMode = FlushMode.ON_SAVE;

    private SaveMode saveMode = SaveMode.ON_SET_ATTRIBUTE;

    public ArcusSessionRepository(ArcusClientPool arcusClientPool) {
        Assert.notNull(arcusClientPool, "arcusClientPool mut not be null");
        this.arcusClientPool = arcusClientPool;
    }

    /**
     * Set the maximum inactive interval in seconds between requests before newly created
     * sessions will be invalidated. A negative time indicates that the session will never
     * time out. The default is 30 minutes.
     * @param defaultMaxInactiveInterval the default maxInactiveInterval
     */
    public void setDefaultMaxInactiveInterval(Duration defaultMaxInactiveInterval) {
        Assert.notNull(defaultMaxInactiveInterval, "defaultMaxInactiveInterval must not be null");
        this.defaultMaxInactiveInterval = defaultMaxInactiveInterval;
    }

    /**
     * Set the Arcus key namespace.
     * @param namespace the Arcus key namespace
     */
    public void setArcusKeyNamespace(String namespace) {
        Assert.hasText(namespace, "namespace must not be empty");
        this.keyNamespace = namespace.trim() + ":";
    }

    /**
     * Set the flush mode.
     * @param flushMode the flush mode
     */
    public void setFlushMode(FlushMode flushMode) {
        Assert.notNull(flushMode, "flushMode must not be null");
        this.flushMode = flushMode;
    }

    /**
     * Set the save mode.
     * @param saveMode the save mode
     */
    public void setSaveMode(SaveMode saveMode) {
        Assert.notNull(saveMode, "saveMode must not be null");
        this.saveMode = saveMode;
    }
    @Override
    public ArcusSession createSession() {
        MapSession cached = new MapSession();
        cached.setMaxInactiveInterval(this.defaultMaxInactiveInterval);
        ArcusSession session = new ArcusSession(cached, true);
        session.flushIfRequired();
        return session;
    }
    @Override
    public void save(ArcusSession session) {
        if (!session.isNew) {
            String key = getSessionKey(session.hasChangedSessionId() ? session.originalSessionId : session.getId());
            Boolean sessionExists = null;
            try {
                Map<String, Object> map = toDeserializedMap(this.arcusClientPool.asyncMopGet(key, false, false).get());
                sessionExists =  map != null && !map.isEmpty();
            } catch (InterruptedException | ExecutionException e) {
                e.printStackTrace();
                throw new RuntimeException(e);
            }
            if (!sessionExists) {
                throw new IllegalStateException("Session was invalidated");
            }
        }
        session.save();
    }
    private Map<String, Object> toDeserializedMap(Map<String, Object> serializedMap){
        Map<String, Object> resultMap = new HashMap<>();
        if (serializedMap != null) {
            serializedMap.entrySet().forEach(entry -> {
                try {
                    resultMap.put(entry.getKey(), fromJson(entry.getValue().toString()));
                } catch (JsonProcessingException | ClassNotFoundException e) {
                    e.printStackTrace();
                    throw new RuntimeException(e);
                }
            });
        }
        return resultMap;

    }
    @Override
    public ArcusSession findById(String sessionId) {
        String key = getSessionKey(sessionId);
        Map<String, Object> entries = null;
        try {
             entries = toDeserializedMap(this.arcusClientPool.asyncMopGet(key,false,false).get());
        } catch (InterruptedException | ExecutionException e) {
            e.printStackTrace();
            throw new RuntimeException(e);
        }
        if (entries == null || entries.isEmpty()) {
            return null;
        }
        MapSession session = new ArcusSessionMapper(sessionId).apply(entries);
        if (session.isExpired()) {
            deleteById(sessionId);
            return null;
        }
        return new ArcusSession(session, false);
    }

    @Override
    public void deleteById(String sessionId) {
        String key = getSessionKey(sessionId);
        try {
            this.arcusClientPool.delete(key).get();
        } catch (InterruptedException | ExecutionException e) {
            e.printStackTrace();
            throw new RuntimeException(e);
        }
    }

    public ArcusClientPool getArcusClientPool() {
        return this.arcusClientPool;
    }

    private String getSessionKey(String sessionId) {
        return this.keyNamespace + "sessions:" + sessionId;
    }

    private static String getAttributeKey(String attributeName) {
        return ArcusSessionMapper.ATTRIBUTE_PREFIX + attributeName;
    }

    /**
     * An internal {@link Session} implementation used by this {@link SessionRepository}.
     */
    final class ArcusSession implements Session {

        private final MapSession cached;

        private final Map<String, Object> delta = new HashMap<>();

        private boolean isNew;

        private String originalSessionId;

        ArcusSession(MapSession cached, boolean isNew) {
            this.cached = cached;
            this.isNew = isNew;
            this.originalSessionId = cached.getId();
            if (this.isNew) {
                this.delta.put(ArcusSessionMapper.CREATION_TIME_KEY, cached.getCreationTime().toEpochMilli());
                this.delta.put(ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY,
                        Long.valueOf(cached.getMaxInactiveInterval().getSeconds()));
                this.delta.put(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, cached.getLastAccessedTime().toEpochMilli());
            }
            if (this.isNew || (ArcusSessionRepository.this.saveMode == SaveMode.ALWAYS)) {
                getAttributeNames().forEach((attributeName) -> this.delta.put(getAttributeKey(attributeName),
                        cached.getAttribute(attributeName)));
            }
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
            T attributeValue = this.cached.getAttribute(attributeName);
            if (attributeValue != null && ArcusSessionRepository.this.saveMode.equals(SaveMode.ON_GET_ATTRIBUTE)) {
                this.delta.put(getAttributeKey(attributeName), attributeValue);
            }
            return attributeValue;
        }

        @Override
        public Set<String> getAttributeNames() {
            return this.cached.getAttributeNames();
        }

        @Override
        public void setAttribute(String attributeName, Object attributeValue) {
            this.cached.setAttribute(attributeName, attributeValue);
            this.delta.put(getAttributeKey(attributeName), attributeValue);
            flushIfRequired();
        }

        @Override
        public void removeAttribute(String attributeName) {
            setAttribute(attributeName, null);
        }

        @Override
        public Instant getCreationTime() {
            return this.cached.getCreationTime();
        }

        @Override
        public void setLastAccessedTime(Instant lastAccessedTime) {
            this.cached.setLastAccessedTime(lastAccessedTime);
            this.delta.put(ArcusSessionMapper.LAST_ACCESSED_TIME_KEY, getLastAccessedTime().toEpochMilli());
            flushIfRequired();
        }

        @Override
        public Instant getLastAccessedTime() {
            return this.cached.getLastAccessedTime();
        }

        @Override
        public void setMaxInactiveInterval(Duration interval) {
            this.cached.setMaxInactiveInterval(interval);
            this.delta.put(ArcusSessionMapper.MAX_INACTIVE_INTERVAL_KEY, Long.valueOf(getMaxInactiveInterval().getSeconds()));
            flushIfRequired();
        }

        @Override
        public Duration getMaxInactiveInterval() {
            return this.cached.getMaxInactiveInterval();
        }

        @Override
        public boolean isExpired() {
            return this.cached.isExpired();
        }

        private void flushIfRequired() {
            if (ArcusSessionRepository.this.flushMode == FlushMode.IMMEDIATE) {
                save();
            }
        }

        private boolean hasChangedSessionId() {
            return !getId().equals(this.originalSessionId);
        }

        private void save() {
            saveChangeSessionId();
            saveDelta();
            if (this.isNew) {
                this.isNew = false;
            }
        }

        private void saveChangeSessionId() {
            if (hasChangedSessionId()) {
                if (!this.isNew) {
                    String originalSessionIdKey = getSessionKey(this.originalSessionId);
                    String sessionIdKey = getSessionKey(getId());
                    try {
                        Map<String, Object> original = toDeserializedMap(ArcusSessionRepository.this.arcusClientPool.asyncMopGet(originalSessionIdKey, true, false).get());
                        CollectionAttributes collectionAttributes = new CollectionAttributes();
                        collectionAttributes.setExpireTime((int) defaultMaxInactiveInterval.getSeconds());
                        original.entrySet().stream().map((entry)->{
                            try {
                                String valueJson = toJson(entry.getValue());
                                return ArcusSessionRepository.this.arcusClientPool.asyncMopInsert(sessionIdKey, entry.getKey(), valueJson,collectionAttributes);
                            } catch (JsonProcessingException e) {
                                e.printStackTrace();
                                throw new RuntimeException(e);
                            }
                        }).forEach((future) -> {
                            try {
                                if (!future.get()) {
                                    log.info("{}", future.getOperationStatus());
                                }
                            } catch (InterruptedException | ExecutionException e) {
                                e.printStackTrace();
                                throw new RuntimeException(e);
                            }
                        });
                    } catch (InterruptedException | ExecutionException e) {
                        e.printStackTrace();
                        throw new RuntimeException(e);
                    }
                }
                this.originalSessionId = getId();
            }
        }

        private void saveDelta(){
            if (this.delta.isEmpty()) {
                return;
            }
            String key = getSessionKey(getId());
            CollectionAttributes collectionAttributes = new CollectionAttributes();
            collectionAttributes.setExpireTime((int) defaultMaxInactiveInterval.getSeconds());
            ArcusSession session = findById(getId());
            if(session == null) {
                try {
                    arcusClientPool.asyncMopCreate(key, ElementValueType.STRING, collectionAttributes).get();
                } catch (InterruptedException | ExecutionException e) {
                    e.printStackTrace();
                    throw new RuntimeException(e);
                }
            }
            this.delta.forEach((dkey, value)->{
                Boolean response = null;
                try {
                    String valueJson = toJson(value);
                    response = ArcusSessionRepository.this.arcusClientPool.asyncMopInsert(key, dkey, valueJson, collectionAttributes).get();
                    if(!response)
                        ArcusSessionRepository.this.arcusClientPool.asyncMopUpdate(key,dkey,valueJson).get();

                    ArcusSessionRepository.this.arcusClientPool.asyncSetAttr(key, collectionAttributes).get();
                } catch (InterruptedException | JsonProcessingException | ExecutionException e) {
                    e.printStackTrace();
                    throw new RuntimeException(e);
                }

            });
            this.delta.clear();
        }
    }

    private String toJson(Object target) throws JsonProcessingException {
        if (target != null) {
            return target.getClass().getName() + "|" + objectMapper.writeValueAsString(target);
        } else {
            return null;
        }
    }
    private Object fromJson(String target) throws JsonProcessingException, ClassNotFoundException {
        int i = target.indexOf("|");
        String typeString = target.substring(0, i);
        Class<?> aClass = Class.forName(typeString);
        try {
            return objectMapper.readValue(target.substring(i + 1), aClass);
        } catch (Exception e) {
            throw e;
        }
    }
}
