# Spring Session Arcus

Spring Session Arcus는 사용자의 세션 정보를 관리하기 위한 구현체를 제공하여 Arcus를 통해 세션 정보를 관리할 수 있도록 합니다.

### Guide

- 다음과 같이 설정 클래스에 `@EnableArcusHttpSession` 어노테이션을 추가합니다.

```java

@Configuration(proxyBeanMethods = false)
@EnableArcusHttpSession
public class SecurityConfiguration {
}
```

- Arcus 서버 연결 정보는 application.yml 파일에 아래와 같이 설정합니다.

```yaml
arcus:
  host-ports: 127.0.0.1:2181
  service-code: test
  pool-size: 4
```

- 설정 정보들이 정상적으로 등록되었다면, HttpSession을 사용할 때 Arcus에 세션 정보가 저장됩니다.

### Sample

- 본 Repository에서는 Spring Session Arcus의 사용법에 대한 이해를 돕기 위해 간단한 샘플 코드를 제공합니다.
- spring-session-sample 모듈의 애플리케이션을 실행시켜 간단하게 Spring Session Data Arcus를 테스트해볼 수 있습니다.

1. `docker-compose.yml`을 실행하여 ZooKeeper와 Arcus를 실행시킵니다.
2. `SampleApplication` 파일을 실행시킵니다.
3. 아래의 API를 사용하여 테스트할 수 있습니다.

- 회원 가입

```http request
POST /auth/join
```

| Parameter  | Type     | Description            |
|:-----------|:---------|:-----------------------|
| `username` | `string` | **Required**. 사용자 이름   |
| `password` | `string` | **Required**. 사용자 비밀번호 |
| `roles`    | `array`  | **Required**. 사용자 권한   |

- 로그인

```http request
POST /auth/login
```

| Parameter  | Type     | Description            |
|:-----------|:---------|:-----------------------|
| `username` | `string` | **Required**. 사용자 이름   |
| `password` | `string` | **Required**. 사용자 비밀번호 |

- 로그아웃

```http request
POST /auth/logout
```

- 어드민 사용자 정보 조회 (ADMIN ROLE이 없는 사용자는 조회 불가)

```http request
GET /auth/users/me/admin
```

- 게스트 사용자 정보 조회 (GUEST ROLE이 없는 사용자는 조회 불가)

```http request
GET /auth/users/me/guest
```

