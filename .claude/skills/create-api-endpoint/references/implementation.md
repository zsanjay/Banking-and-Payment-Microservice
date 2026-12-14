# Implementation

Contents: layout, controller, errors, service and persistence, idempotency, correlation id, security, tests.

The stack is Spring Boot 4 on Java 21. Boot 4 moved things, so copy imports from existing code over memory: Jackson is
`tools.jackson.*` (only its annotations stay in `com.fasterxml.jackson.annotation`), `@WebMvcTest` is in
`org.springframework.boot.webmvc.test.autoconfigure`, and mocks use `@MockitoBean`.

## Layout

Package by feature under the module's base package, as the `health` package does. For example, under
`com.zsanjay.banking.customer`: `customers/` (controller, service, repository), `error/`, `idempotency/`.
Dependencies come in through the constructor. Classes in `assets/` use `__BASE_PACKAGE__` as a placeholder: replace it,
and adapt them to anything the service already has instead of adding a second version.

## Controller

```java
@RestController
public class CustomerController implements CustomerApi {

    private final CustomerService customerService;

    public CustomerController(CustomerService customerService) {
        this.customerService = customerService;
    }

    @Override
    public ResponseEntity<CustomerResponse> createCustomer(String idempotencyKey, CreateCustomerRequest request) {
        CustomerResponse customer = customerService.create(idempotencyKey, request);
        return ResponseEntity.created(URI.create(PATH_CREATE_CUSTOMER + "/" + customer.getId())).body(customer);
    }
}
```

Do not repeat mapping or validation annotations. They are inherited from the interface, and Bean Validation rejects an
override that redefines parameter constraints.

## Errors

If the service has no `@RestControllerAdvice`, copy `assets/error/`. It returns problem details matching
`problem-components.yaml`; change the body it builds if the contract supplies another shape. Two things are easy to miss:

- The generated interface is `@Validated`, so an invalid **header, query or path parameter** raises
  `ConstraintViolationException`, not the `MethodArgumentNotValidException` that an invalid body raises. Without its own
  handler it becomes a 500.
- Extending `ResponseEntityExceptionHandler` keeps 404, 405 and 415 correct. A bare `@ExceptionHandler(Exception.class)`
  without it turns all of those into 500.

Log unexpected exceptions once, in the handler, at error level. Expected 4xx results are not errors, so do not log them
as such. For another outcome (404, 422), add an exception class like `ConflictException` and a handler method.

## Service and persistence

- Use Spring Data JPA: an `@Entity` and an interface extending `JpaRepository`. If the module has no JPA yet, add
  `spring-boot-starter-data-jpa` (it replaces `spring-boot-starter-jdbc`) and these settings:

```yaml
spring:
  datasource:
    hikari:
      data-source-properties:
        logServerErrorDetail: false   # keeps column values, such as a duplicate email, out of exceptions and logs
  jpa:
    open-in-view: false
    hibernate:
      ddl-auto: validate              # Flyway owns the schema, Hibernate only checks it
logging:
  level:
    org.hibernate.orm.jdbc.error: "off"   # expected conflicts; the exception handler logs the unexpected
```

- If the module has no migrations and the endpoint needs a table, add `spring-boot-starter-flyway`,
  `org.flywaydb:flyway-database-postgresql` (runtime), and `src/main/resources/db/migration/V<n>__<what>.sql`. Never edit a
  migration that may have been applied; add the next one. Never let Hibernate create or update tables.
- Entities: never return one from a controller, map it to the generated response model. Give them a protected no-argument
  constructor and no public setters. A record works as an `@Embeddable`. Use `@Enumerated(EnumType.STRING)`, and map
  associations `LAZY`.
- Ids: `@GeneratedValue(strategy = GenerationType.UUID)`, and do not assign the id yourself. Spring Data decides between
  insert and update by whether the id (or a wrapper-typed `@Version`) is null, so an assigned one can turn `save` into a
  `merge`.
- `@Version` gives optimistic locking on anything updated. Use a primitive `long`; initialise it if the contract does not
  start at 0.
- Use `@Transactional` on the public service method that covers the whole operation. Do not call other services over HTTP
  inside it, because a slow peer would hold locks and connections.
- Enforce uniqueness with a named unique index. Checking with `existsBy...` first is a race: two requests can both see
  "not found". Use `saveAndFlush`, because plain `save` may only fail at commit, outside the `try`, and read the constraint
  name instead of parsing the message:

```java
class Snippet {
    public void exceptionSnippet() {
        try {
            return customers.saveAndFlush(customer);
        } catch (
                DataIntegrityViolationException e) {
            if (e.getCause() instanceof ConstraintViolationException c && "uq_customer_email".equals(c.getConstraintName())) {
                throw new ConflictException("EMAIL_ALREADY_EXISTS", "A customer with this email already exists");
            }
            throw e;
        }
    }
}
```

  `ConstraintViolationException` here is `org.hibernate.exception`, not the Bean Validation one. After a failed flush the
  transaction is aborted, so do not query or carry on in it.
- For balances and status changes, use a conditional `@Modifying @Query` update (`... SET balance = balance - :amount
  WHERE id = :id AND balance >= :amount`) and check the row count, or load the row with `@Lock(PESSIMISTIC_WRITE)`. A plain
  read, change and save loses updates unless the entity has `@Version` and the conflict is handled. A `@Modifying` query
  bypasses loaded entities and `@Version`, so increment the version in it and do not reuse an entity loaded before it.
- Native queries only where JPQL cannot express the operation, such as `ON CONFLICT`. Always use named parameters.
- Redis is not JPA. Use a Spring Data Redis repository (`CrudRepository` on a `@RedisHash`), and put counters in an atomic
  custom method, because `save` is read-then-write. `customer-service`'s `ratelimit` package is an example. With both
  modules present, extend `JpaRepository` for tables so that each repository is assigned to the right store.
- Columns: `numeric(19,4)` for money, `timestamptz` for instants, `uuid` for public ids (sequential ids can be enumerated).
  PostgreSQL keeps microseconds, so truncate an `OffsetDateTime` to `ChronoUnit.MICROS` if you return the value you stored.

## Idempotency

GET, PUT and DELETE should be naturally repeatable. POST is not: a client that times out will retry, and in a bank that
can mean paying twice. If the contract has an `Idempotency-Key` header, it has to work, not just be accepted:

1. Copy `assets/idempotency/`, and give the migration the next version number. Keep the native `claim` query: a
   failed `save` would abort the transaction, and the original response could not be read.
2. Call it inside the service's transaction:

```java
@Transactional
public CustomerResponse create(String key, CreateCustomerRequest request) {
    return idempotency.execute("createCustomer", key, request, CustomerResponse.class, () -> insert(request));
}
```

A repeat with the same body returns the original response, the same key with a different body gives 409, and a failure
rolls back and frees the key. Once callers are authenticated, add the caller's identity to the key, so that one client
cannot read another's stored response. Stored responses can hold personal data, so mention that old rows need a cleanup job.

If a POST that creates something or moves money has no such header, do not add one silently. Recommend it in the report.

## Correlation id

If the contract has one, handle it once per service in a `OncePerRequestFilter`: accept the header only if it matches the
spec's pattern, otherwise generate an id; put it in the MDC; return it as a response header; and clear the MDC in `finally`.

## Security

Follow what the module has. If it has no authentication, do not bolt a scheme onto one endpoint. Say in the report that
the endpoint is open, especially if it exposes personal data or moves money. Once there is a caller identity, check that
the caller owns the resource as well as that they are logged in.

## Tests

`@WebMvcTest(XController.class)` picks up the `@RestControllerAdvice`, so error bodies are tested for real. Mock the service.

For the database, add these in test scope (versions come from Spring Boot): `org.springframework.boot:spring-boot-testcontainers`,
`org.testcontainers:testcontainers-postgresql`, `org.testcontainers:testcontainers-junit-jupiter`.

```java
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class CreateCustomerIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
}
```

`PostgreSQLContainer` is in `org.testcontainers.postgresql`. Use the image version from `docker-compose.yml`. Name the class
`*Test`: an `*IT` class never runs here, because the failsafe plugin is not configured. With idempotency, test a replay, a reused key with another
body, and several concurrent requests with one key creating a single row.
