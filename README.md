# Spring Session Arcus

Spring Session Arcus provides an API and implementations for managing user's session information with Arcus.
This could be make it easier to support high available clustered sessions.
For now, it only provides HttpSession .


# Getting Started

## Dependency
- add following dependency to use Spring Session Arcus.

**Gradle**
```groovy
implementation 'com.jam2in.arcus:spring-session-arcus:0.1.0'
```

**Maven**
```xml
<dependency>
    <groupId>com.jam2in.arcus</groupId>
    <artifactId>spring-session-arcus</artifactId>
    <version>0.1.0</version>
</dependency>
```

## Configuration

To use Spring Session Arcus, you need to register beans or properties.
Before describing how to configure, let's look at the differences from ArcusSessionRepository and ArcusIndexedSessionRepository.

## ArcusSessionRepository vs ArcusIndexedSessionRepository

- `ArcusSessionRepository` and `ArcusIndexedSessionRepository` have differences in how they manage sessions.
- `ArcusSessionRepository`: This is basic implementation that stores session information in Arcus without indexing.
  Each session is mapped to a unique session id and stored with expiration time.
  When a session needs to be retrieved, the repository find the session by session id from Arcus.
- `ArcusIndexedSessionRepository` : This is extended implementation that provides indexing and session events.
  In favor of indexing, it allows advanced session management.
  For example, it can be used to find all sessions of a user and expire all of them.
  Session events can be also useful to track and handle session creation, deletion, and expiration.
  It maintains separated set data structure to store session indexing and to remove expired session periodically.
  Real session data will not be expired right after max inactive interval.
  Instead, it will be deleted by a scheduled cronjob every minute by default.

## Configure ArcusSessionRepository

**Using Spring Boot Properties(yml)**

If you're using Spring Boot, you can configure the `ArcusSessionRepository` by setting properties.
> [!WARNING]
> This could not be applied if you have dependencies on other Spring Session implementations.
```yml
spring:
  session:
    arcus:
      repository-type: default
      prefix: prod-auth
      flush-mode: on-save
      save-mode: on-set-attribute
```

And you must register ArcusClientPool bean in the configuration class for connection with Arcus server.
```java
@Configuration
public class ArcusConfig {
  @Bean
  public ArcusClientPool arcusClientPool() {
    String zkAddress = "localhost:2181";
    String serviceCode = "test";
    int poolSize = 8;

    return ArcusClient.createArcusClientPool(zkAddress, serviceCode, new ConnectionFactoryBuilder(), poolSize);
  }
}
```

**Using Annotation**

You can configure the `ArcusSessionRepository` by using `@EnableArcusHttpSession` annotation.
```java
@Configuration
@EnableArcusHttpSession
public class ArcusConfig {
  @Bean
  public ArcusClientPool arcusClientPool() {
    String zkAddress = "localhost:2181";
    String serviceCode = "test";
    int poolSize = 8;

    return ArcusClient.createArcusClientPool(zkAddress, serviceCode, new ConnectionFactoryBuilder(), poolSize);
  }
}
```

## Configure ArcusIndexedSessionRepository

**Using Spring Boot properties(yml)**

If you're using Spring Boot, you can configure the `ArcusIndexedSessionRepository` by setting properties.
> [!WARNING]
> This could not be applied if you have dependencies on other Spring Session implementations.
```yml
spring:
  session:
    arcus:
      repository-type: indexed
      prefix: prod-auth
      flush-mode: on-save
      save-mode: on-set-attribute
      cleanup-cron: 0 * * * * * # Only supported when repository-type is set to INDEXED.
```

And you must register ArcusClientPool bean in the configuration class for connection with Arcus server.
```java
@Configuration
public class ArcusConfig {
  @Bean
  public ArcusClientPool arcusClientPool() {
    String zkAddress = "localhost:2181";
    String serviceCode = "test";
    int poolSize = 8;

    return ArcusClient.createArcusClientPool(zkAddress, serviceCode, new ConnectionFactoryBuilder(), poolSize);
  }
}
```

After setting up the configuration, you should add index attribute to the session.
This is an example login filter integrated with Spring Security that shows how to add index attribute to the session.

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
    request.getSession().setAttribute(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, authResult.getPrincipal());
    try {
      response.getWriter().write("login success");
      response.setContentType(MediaType.APPLICATION_JSON_VALUE);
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

**Using Annotation**

You can configure the `ArcusIndexedSessionRepository` by using `@EnableArcusIndexedHttpSession` annotation.
```java
@Configuration
@EnableArcusIndexedHttpSession
public class ArcusConfig {
  @Bean
  public ArcusClientPool arcusClientPool() {
    String zkAddress = "localhost:2181";
    String serviceCode = "test";
    int poolSize = 8;

    return ArcusClient.createArcusClientPool(zkAddress, serviceCode, new ConnectionFactoryBuilder(), poolSize);
  }
}
```

As same as configuring with Spring Boot properties, you should add index attribute to the session.
You can reference above example login filter integrated with Spring Security that shows how to add index attribute to the session.

## Listening to Session Events

To do some kind of processing depending on the session lifecycle,
use `ArcusIndexedSessionRepository` and get session events from a listener like below.

```java
@Component
public class SessionEventListener {

    @EventListener
    public void processSessionCreatedEvent(SessionCreatedEvent event) {
        // do the necessary work
    }

    @EventListener
    public void processSessionDeletedEvent(SessionDeletedEvent event) {
        // do the necessary work
    }

    @EventListener
    public void processSessionDestroyedEvent(SessionDestroyedEvent event) {
        // do the necessary work
    }

    @EventListener
    public void processSessionExpiredEvent(SessionExpiredEvent event) {
        // do the necessary work
    }

}
```

## Finding All Sessions of Specific User

By retrieving all sessions of a user, managing each user's sessions across devices or browsers can be easier.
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

# API Documentation

## ArcusSessionRepository

### Instantiating a `ArcusSessionRepository`
The following example shows how to create a new instance:
```java
String zkAddress = "localhost:2181";
String serviceCode = "test";
int poolSize = 8;

ArcusClientPool arcusClientPool = ArcusClient.createArcusClientPool(zkAddress, serviceCode, new ConnectionFactoryBuilder(), poolSize);
ObjectMapper objectMapper = new ObjectMapper();

ArcusSessionRepository repository = new ArcusSessionRepository(arcusClientPool, objectMapper);
```
For additional information on how to create a ArcusClientPool, see the Arcus Java Client Reference.

### Using `@EnableArcusHttpSession`
The simplest way to create a new ArcusSessionRepository is to use the `@EnableArcusHttpSession` annotation.
You can use the following attributes to customize the configuration:

- maxInactiveIntervalInSeconds: The amount of time before the session expires, in seconds. The default is 1800 seconds (30 minutes).
- prefix: The prefix to use for the session keys
- flushMode: Allow specifying when the session data is written to Arcus. The default is only when `save` is invoked on ArcusSessionRepository.
- saveMode: Allow specifying when the session data is saved to Arcus. The default is only when session attributes are changed.

### Storage Details
Arcus stores session information into a map structure, so it can be retrieved by using `mop get <key> 0 0` command.
The example of session data is shown below. session attributes are optional and can be added or removed by HttpSession API.
```bash
> mop get spring_session_sessions:3b190928-a109-459f-bed2-7e2f42a7839c 0 0
VALUE 0 5
sessionAttr:principal 24 java.lang.String|"user1"
sessionAttr:authorities 65 java.util.Collections$UnmodifiableRandomAccessList|["ROLE_ADMIN"]
maxInactiveInterval 22 java.lang.Integer|1800
creationTime 28 java.lang.Long|1718884376109
lastAccessedTime 28 java.lang.Long|1718884376109
END
```

Expire time of session data is managed by Arcus itself, and it can be retrieved by using `getattr <key> expiretime` command.
The expiration time is set to Unix time, which is the last access time plus the maximum inactivity interval.
```bash
> getattr spring_session_sessions:3b190928-a109-459f-bed2-7e2f42a7839c expiretime
```

## ArcusIndexedSessionRepository

### Instantiating a `ArcusIndexedSessionRepository`
The following example shows how to create a new instance:
```java
String zkAddress = "localhost:2181";
String serviceCode = "test";
int poolSize = 8;

ArcusClientPool arcusClientPool = ArcusClient.createArcusClientPool(zkAddress, serviceCode, new ConnectionFactoryBuilder(), poolSize);
ObjectMapper objectMapper = new ObjectMapper();

ArcusIndexedSessionRepository repository = new ArcusIndexedSessionRepository(arcusClientPool, objectMapper);
```
For additional information on how to create a ArcusClientPool, see the Arcus Java Client Reference.

### Using `@EnableArcusIndexedHttpSession`
The simplest way to create a new ArcusIndexedSessionRepository is to use the `@EnableArcusIndexedHttpSession` annotation.
You can use the following attributes to customize the configuration:

- maxInactiveIntervalInSeconds: The amount of time before the session expires, in seconds
- prefix: The prefix to use for the session keys
- flushMode: Allow specifying when the session data is written to Arcus. The default is only when `save` is invoked on ArcusSessionRepository.
- saveMode: Allow specifying when the session data is saved to Arcus. The default is only when session attributes are changed.
- cleanupCron: The cron expression for expired session cleanup job. The default is runs every minute.

### Storage Details

**Session Information**

Arcus stores session information into a map structure, so it can be retrieved by using `mop get <key> 0 0` command.
The example of session data is shown below. session attributes are optional and can be added or removed by HttpSession API.
```bash
> mop get spring_session_sessions:aa267e38-8cce-475d-b775-1a0e16a9e896 0 0
VALUE 0 6
sessionAttr:principal 24 java.lang.String|"user1"
sessionAttr:org.springframework.session.FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME 24 java.lang.String|"user1"
sessionAttr:authorities 65 java.util.Collections$UnmodifiableRandomAccessList|["ROLE_ADMIN"]
maxInactiveInterval 22 java.lang.Integer|1800
creationTime 28 java.lang.Long|1718932448041
lastAccessedTime 28 java.lang.Long|1718932532297
END
```

Expire time of session data is managed by Arcus itself, and it can be retrieved by using `getattr <key> expiretime` command.
The expiration time is set to Unix time, which is the last access time plus the maximum inactivity interval.
```bash
> getattr spring_session_sessions:aa267e38-8cce-475d-b775-1a0e16a9e896 expiretime
```

**Index Information**

Arcus stores session ids by index into a set structure, and it can be retrieved by using `sop get` command.
If there's no sessions for the index by deletion, the index set will be removed automatically.
This will not be expired in normal case, but it can be removed by cache eviction.
```bash
> sop get spring_session_index_org.springframework.session.FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME:user1 0
VALUE 0 2
36 5fd36e3e-9940-4199-90f7-fa31054f319d
36 ed444f81-f1cb-4f2a-a2c3-e1ea1337a234
END
```

**Expiration Information**

Arcus stores session IDs in a set structure where session IDs should be expired by a cron job, and can be retrieved using the `sop get` command.
This set is created by rounding the expiration time of the session to the nearest minute.
The set will be retrieved by the cron job and after deleting all expired session, this set will be finally removed.
```bash
sop get spring_session_expirations:1718945460000 0
VALUE 0 1
36 34fd5332-1b93-4d3a-bdee-79daa2f564ff
END
```

### Session Events

- `SessionCreatedEvent`
  - Publish when a session is created for the first connected user.
- `SessionDeletedEvent`
  - Publish when user invalidate the session.
- `SessionExpiredEvent`
  - Publish when the session expired and deleted from Arcus by cronjob. Despite this event published, session could not be deleted normally by Arcus error.
- `SessionDestroyedEvent`
  - This event is triggered when SessionDeletedEvent or SessionExpiredEvent published.

## @SpringSessionArcusClientPool

This is a Qualifier that specifies which ArcusClientPool bean to use in Spring Session
when multiple `ArcusClientPool` beans registered.

# Spring Security Integration
- To integrate with Spring Security Basic Implementation, `SecurityJackson2Modules` must be registered in `ObjectMapper`.
  If you use custom security filters, this not be required.
    ```java
    @Configuration
    public class SessionConfig {
        @Bean
        ObjectMapper objectMapper() {
            ObjectMapper objectMapper = new ObjectMapper();
            objectMapper.registerModules(SecurityJackson2Modules.getModules(this.getClass().getClassLoader()));
            return objectMapper;
        }
    }
    ```

