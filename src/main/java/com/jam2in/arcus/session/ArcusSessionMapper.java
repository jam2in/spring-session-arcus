package com.jam2in.arcus.session;

import org.springframework.session.MapSession;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

public class ArcusSessionMapper {
    private final String sessionId;
    static public final String LAST_ACCESSED_TIME_KEY = "lastAccessedTime";
    static public final String CREATION_TIME_KEY = "createdAt";
    static public final String MAX_INACTIVE_INTERNAL_KEY = "maxInactiveInternal";
    static public final String ATTRIBUTES_PREFIX ="attr:";
    public ArcusSessionMapper(String id){
        this.sessionId = id;
    }

    public MapSession mapToMapSession(Map<String, Object> session){
        MapSession cached = new MapSession(sessionId);
        cached.setMaxInactiveInterval((Duration) session.get(MAX_INACTIVE_INTERNAL_KEY));
        cached.setCreationTime((Instant) session.get(CREATION_TIME_KEY));
        cached.setLastAccessedTime((Instant) session.get(LAST_ACCESSED_TIME_KEY));
        session.forEach((key, value)->{
            if(key.startsWith(ATTRIBUTES_PREFIX))
                cached.setAttribute(key.substring(ATTRIBUTES_PREFIX.length()), value);
        });
        return cached;
    }

    @Override
    public boolean equals(Object obj) {
        if(obj instanceof ArcusSessionMapper)
            return ((ArcusSessionMapper) obj).sessionId.equals(sessionId);
        return false;
    }
}
