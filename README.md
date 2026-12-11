# Spring Session Arcus

Spring Session Arcus provides an API and implementations for managing user's session information with Arcus.
This makes it easier to support highly available clustered sessions.
For now, it only provides HttpSession, and it will be extended to support WebFlux in the future.

> [!NOTE]
> Session events are not supported in Spring Session Arcus. Unlike Redis which provides key expiration notifications,
> Arcus does not have a key expiration alert mechanism. While it would be possible to support SessionCreatedEvent and
> SessionDeletedEvent, we decided not to support any session events to maintain consistency and avoid partial event support.

# Getting Started

## Requirements

- Java 17 or later
- Spring Boot 3.2 / Spring Session 3.2 or later
- ARCUS Java Client 1.16.0 or later (the collection transcoder API is required)

## Dependency
- Add dependency to use Spring Session Arcus.
  Spring Session Arcus includes ARCUS Java Client 1.16.3 (`com.jam2in.arcus:arcus-java-client`) as a dependency,
  so you don't need to add it to your project.
  To use another version, declare `com.jam2in.arcus:arcus-java-client` in your project.

**Gradle**
```groovy
implementation 'com.jam2in.arcus:spring-session-data-arcus:0.1.0'
```

**Maven**
```xml
<dependency>
    <groupId>com.jam2in.arcus</groupId>
    <artifactId>spring-session-data-arcus</artifactId>
    <version>0.1.0</version>
</dependency>
```

## ArcusSessionRepository vs ArcusIndexedSessionRepository

Spring Session Arcus provides two session repositories.

- `ArcusSessionRepository`: stores each session in Arcus with its expiration time and finds the session by session id.
  This is the default.
- `ArcusIndexedSessionRepository`: also indexes sessions by principal name in a B+tree,
  so you can find all sessions of a user. Use it to manage each user's sessions across devices or browsers,
  e.g. to implement "logout from all devices".

## Configuration

Set the `spring.session.arcus` properties.
Spring Session Arcus creates an `ArcusClientPool` and a session repository from them.

```yml
spring:
  session:
    timeout: 30m
    arcus:
      address: 127.0.0.1:2181
      service-code: test
      repository-type: default
```

| Property | Default | Description |
|---|---|---|
| `spring.session.timeout` | `server.servlet.session.timeout` (30 minutes) | Session timeout. |
| `spring.session.arcus.address` | `127.0.0.1:2181` | ZooKeeper address of the Arcus cluster. |
| `spring.session.arcus.service-code` | | Arcus service code. Spring Session Arcus creates an `ArcusClientPool` only when you set it. |
| `spring.session.arcus.pool-size` | `4` | Number of clients in the `ArcusClientPool`. |
| `spring.session.arcus.repository-type` | `default` | `default` (`ArcusSessionRepository`) or `indexed` (`ArcusIndexedSessionRepository`). |
| `spring.session.arcus.prefix` | `spring_session` | Prefix of the session keys. It cannot contain `:`. |
| `spring.session.arcus.flush-mode` | `on-save` | When to write session changes to Arcus. `on-save` or `immediate`. |
| `spring.session.arcus.save-mode` | `on-set-attribute` | Which session changes to save. `on-set-attribute`, `on-get-attribute` or `always`. |

> [!WARNING]
> Spring Session Arcus does not create a session repository if another `SessionRepository` bean is registered,
> e.g. by another Spring Session implementation such as `spring-session-data-redis`.

### Session Timeout (maxInactiveInterval)

Spring Session Arcus follows Spring Session for the maximum inactivity interval of a session,
whether you set it by `spring.session.timeout`, the annotation or `HttpSession#setMaxInactiveInterval(int)`.

| maxInactiveInterval | Behavior |
|---|---|
| Positive (e.g. `60`) | The session expires the given seconds after its last access. |
| `0` | The session expires immediately. It is removed from Arcus right after it is saved, so the next request cannot find it. |
| Negative (e.g. `-1`) | The session never expires. Its Arcus expiration time is set to 0. |

> [!CAUTION]
> In the Servlet API, `HttpSession#setMaxInactiveInterval(0)` means the session never times out,
> but in Spring Session it means the session expires immediately.
> Use a negative value such as `-1` for a never-expiring session.
> See the warning in [Index](#index) before you use never-expiring sessions with `ArcusIndexedSessionRepository`.

### ArcusClientPool and Collection Transcoder

Spring Session Arcus creates the `ArcusClientPool` with a `SerializingTranscoder`
that serializes every collection element with JDK serialization.

> [!IMPORTANT]
> With the default `ArcusClientPool`, every object you store in the session must implement `Serializable`.

To use another transcoder, register your own `ArcusClientPool` bean and set its collection transcoder.
Spring Session Arcus then uses the bean instead of creating one.

- Enable `forceSerializeForCollection` of the collection transcoder.
  Otherwise, Spring Session Arcus fails to create the session repository with `IllegalArgumentException`.
- The transcoder must serialize every session attribute, including the Spring Security `SecurityContext`.
- If you register multiple `ArcusClientPool` beans, mark the bean for Spring Session with `@SpringSessionArcusClientPool`.

If you set neither `service-code` nor an `ArcusClientPool` bean, Spring Session Arcus does not create a session repository.

## Using ArcusIndexedSessionRepository

Set `spring.session.arcus.repository-type` to `indexed`.
`ArcusIndexedSessionRepository` indexes sessions by the principal name.
The principal name is resolved by `PrincipalNameIndexResolver` by default, in the following order.

1. The `FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME` session attribute (must be a `String`)
2. The name of the `Authentication` in the Spring Security `SecurityContext` stored in the session

So if you use Spring Security's default session management, no additional code is required.
Otherwise, set the index attribute to the session by yourself.
This is an example login filter that shows how to add index attribute to the session.
You can also register your own `IndexResolver<Session>` bean to change how the principal name is resolved.

```java
public class LoginFilter extends UsernamePasswordAuthenticationFilter {

  @Override
  public Authentication attemptAuthentication(HttpServletRequest request,
                                              HttpServletResponse response) throws AuthenticationException {
    // ...
  }

  @Override
  protected void successfulAuthentication(HttpServletRequest request,
                                          HttpServletResponse response,
                                          FilterChain chain,
                                          Authentication authResult) {
    // Add index attribute to the session
    request.getSession().setAttribute(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, authResult.getName());
    try {
      response.setContentType(MediaType.TEXT_PLAIN_VALUE);
      response.getWriter().write("login success");
    } catch (Exception e) {
      logger.error(e.getMessage(), e);
    }
  }

  @Override
  protected void unsuccessfulAuthentication(HttpServletRequest request,
                                            HttpServletResponse response,
                                            AuthenticationException failed) throws IOException {
    // ...
  }
}
```

### Finding All Sessions of Specific User

`ArcusIndexedSessionRepository` provides a method to find all sessions of a user.

```java
@Autowired
public FindByIndexNameSessionRepository<? extends Session> sessions;

public Collection<? extends Session> getSessions(Principal principal) {
    Collection<? extends Session> usersSessions = this.sessions.findByPrincipalName(principal.getName()).values();
    return usersSessions;
}

public void removeSession(Principal principal, String sessionIdToDelete) {
    Set<String> usersSessionIds = this.sessions.findByPrincipalName(principal.getName()).keySet();
    if (usersSessionIds.contains(sessionIdToDelete)) {
        this.sessions.deleteById(sessionIdToDelete);
    }
}
```

## Customizing the Session Repository

The session repository uses the following beans if they are registered.

- `SessionIdGenerator`: generates session ids. The default is `UuidSessionIdGenerator`.
- `IndexResolver<Session>`: resolves the principal name for `ArcusIndexedSessionRepository`.
  The default is `PrincipalNameIndexResolver`.
- `SessionRepositoryCustomizer<ArcusSessionRepository>` or `SessionRepositoryCustomizer<ArcusIndexedSessionRepository>`:
  customizes the session repository after it is created,
  e.g. `setArcusSessionMapper(...)` to change how the stored map is converted to a session.

## Using Annotation

Instead of the properties, you can add `@EnableArcusHttpSession` (`ArcusSessionRepository`)
or `@EnableArcusIndexedHttpSession` (`ArcusIndexedSessionRepository`) to a configuration class.

```java
@Configuration
@EnableArcusIndexedHttpSession(maxInactiveIntervalInSeconds = 3600)
public class SessionConfig {
}
```

The annotation has the following attributes.
Spring Session Arcus ignores `spring.session.arcus.repository-type`, `prefix`, `flush-mode`, `save-mode` and `spring.session.timeout`
in this case, but still creates the `ArcusClientPool` from `address`, `service-code` and `pool-size`.

- `maxInactiveIntervalInSeconds`: session timeout in seconds. The default is 1800 (30 minutes).
- `prefix`: prefix of the session keys. The default is `spring_session`. It resolves placeholders such as `${...}`.
- `flushMode`: when to write session changes to Arcus. The default is `FlushMode.ON_SAVE`.
- `saveMode`: which session changes to save. The default is `SaveMode.ON_SET_ATTRIBUTE`.

# Storage Details

## Session

Arcus stores each session in a map, so you can retrieve it by using `mop get <key> 0 0` command.
Session attributes are optional and can be added or removed by HttpSession API.
With the default `ArcusClientPool`, Arcus stores every element value as a JDK serialized `byte[]`.
This includes session attributes, `maxInactiveInterval`, `creationTime` and `lastAccessedTime`.
The example below shows each serialized value in angle brackets instead of the actual bytes.
```bash
> mop get spring_session:3b190928-a109-459f-bed2-7e2f42a7839c 0 0
VALUE 1 5
# <field> <bytes> <data>
sessionAttr:principal 12 <JDK serialized "user1">
sessionAttr:authorities 245 <JDK serialized ["ROLE_ADMIN"]>
maxInactiveInterval 81 <JDK serialized 1800>
creationTime 82 <JDK serialized 1718884376109L>
lastAccessedTime 82 <JDK serialized 1718884376109L>
END
```

Arcus manages the expiration time of the session, and you can retrieve it by using `getattr <key> expiretime` command.
When the session is saved, the expiration time is set to Unix time, which is the saved time plus the maximum
inactivity interval, and `getattr` shows the remaining seconds until the session expires.
If the maximum inactivity interval is negative, the expiration time is set to 0 which means the session never expires.
```bash
> getattr spring_session:3b190928-a109-459f-bed2-7e2f42a7839c expiretime
ATTR expiretime=1800
END
```

## Index

`ArcusIndexedSessionRepository` stores session IDs by principal name in a B+tree,
so you can retrieve them by using `bop get` command.
The B+tree uses SHA-224 hashed session IDs as bkeys and stores an eflag representing the session expiration time.
Each element stores the session ID serialized in the same way as session data.
When sessions are found by principal name, elements whose eflag (expiration time) has passed
and elements whose session no longer exists are removed from the index.
The index B+tree has an expiration time set to the latest session expiration plus 300 seconds (5 minutes) as a safety margin.
If a never-expiring session (negative maxInactiveInterval) is indexed, the expiration time of the index B+tree is set to 0,
so the index B+tree does not expire before the session.
The index B+tree can have up to 4000 elements, so up to 4000 sessions can be indexed by a principal name.
Saving one more session of the same principal fails with `ArcusSystemException`.

> [!WARNING]
> Once a never-expiring session is indexed, the expiration time of the index B+tree stays 0.
> The index B+tree remains in Arcus until it is evicted, even after the never-expiring session is removed.
```bash
> bop get spring_session_index_org.springframework.session.FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME:user1 0x00..0xFFFFFF
VALUE 1 2
# <bkey> <eflag> <bytes> <data>
0x455ABE... 0x0000000068F08721 43 <JDK serialized "5fd36e3e-9940-4199-90f7-fa31054f319d">
0x5AB18E... 0x0000000068F0873E 43 <JDK serialized "ed444f81-f1cb-4f2a-a2c3-e1ea1337a234">
END
```
