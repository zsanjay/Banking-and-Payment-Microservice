---
name: create-api-endpoint
description: Create a production-grade REST API endpoint in this Spring Boot multi-module banking project, API first - the OpenAPI spec is written first, then the controller, service, persistence, error handling and tests. Use this whenever the user wants to add, create, build or expose an endpoint, API, route, operation or controller, or supplies a contract (path, HTTP method, request headers, request body, response body, status codes, 400/409/500 errors), even if they never mention OpenAPI or say "skill". Also use it when the endpoint belongs in a submodule/microservice or controller that does not exist yet, since it covers creating those.
model: sonnet
---

# Create an API endpoint (API first)

The OpenAPI spec in each service is the source of truth. `openapi-generator-maven-plugin` turns it into a Java
interface and models during the build, and the controller implements that interface. So a contract change is always a
spec change first: hand-written `@RequestMapping`s or DTOs would let the code and the published contract drift apart.

## Input

| Input | If missing |
|---|---|
| Path, HTTP method | Ask |
| Request body, success response body and code | Ask, unless the method has none (GET/DELETE request, 204) |
| Submodule (e.g. `customer-service`) | Use the only plausible existing one, otherwise ask |
| Controller (e.g. `CustomerController`) | Use the one already serving that resource, otherwise derive it from the path |
| Request headers | Assume none beyond the content type |
| Error responses (400, 409, 500 ...) and bodies | Use the service's existing error shape, otherwise `assets/problem-components.yaml` |
| What triggers a 409, and other business rules | Infer if obvious (unique email), otherwise ask |

Ask everything in one go, and only for what blocks you. State the other assumptions in the final report.

**The supplied contract is authoritative.** Keep its paths, field names, casing, types, codes and error bodies exactly,
even where you would have designed it differently: other teams may already be coding against it. If something looks wrong
(a verb in the path, 200 for a creation, a payment without an idempotency key), implement what was asked and raise it in
the report. The exception is a response the endpoint cannot avoid, such as 404 for a lookup by id: document it in the
spec, because an undocumented response is worse, and say you added it.

## Workflow

Do not re-read this skill's reference or asset files if their content is already in the conversation. Service code
can change between requests, so still check its current state.

### 1. Look at what exists

Read the root `pom.xml`, and the target module's `pom.xml`, spec (`src/main/resources/openapi/<module>-api.yaml`),
`application.yml`, controllers, error handling, migrations and tests. Existing conventions win over this skill's
defaults. Check that the path + method and the `operationId` are not already taken.

If the submodule does not exist, follow `references/new-module.md` first, then come back.

### 2. Write the spec

Read `references/openapi-rules.md`, then add the operation, its schemas and all its responses to the module's spec. Put
it under the tag that gives the right interface: the generator names the interface `<Tag>Api`, so `CustomerController`
uses tag `Customer` and implements `CustomerApi`. For an existing controller, reuse the tag it already implements.

### 3. Generate, and read the result

```bash
mvn -q -pl <module> generate-sources
```

This validates the spec too. Read the generated `<Tag>Api.java` before writing the controller: required parameters are
moved ahead of optional ones, so the order can differ from the spec. Never edit anything under `target/`.

### 4. Implement

Read `references/implementation.md`. In short:

- **Controller**: implements the generated interface, translates HTTP to a service call and back, nothing else.
- **Service**: business rules and the transaction. Signals failures with exceptions, never with `ResponseEntity`.
- **Repository**: a Spring Data JPA interface on an entity. Schema changes go in a new Flyway migration.
- **Errors**: one `@RestControllerAdvice` per service maps exceptions to the documented error body.

Implement real behaviour. If a rule cannot be determined, ask; a stub returning sample data looks finished and is not.

### 5. Test

- A `@WebMvcTest` with a mocked service: one test for **each response code in the spec**, asserting status, content type
  and body. For 500, make the mock throw with a recognisable message and assert the message is absent from the response.
- If an entity, query or migration was added, a Testcontainers test against real PostgreSQL covering the success path and every database-driven
  conflict. Mocks cannot show that a unique constraint or a lock works.

### 6. Verify

```bash
mvn -pl <module> -am verify
```

Then walk through this list against the actual diff:

- [ ] Every supplied header, field, code and error body is in the spec, spelled as given
- [ ] Every response in the spec is reachable and tested, and the code returns no undocumented one
- [ ] String, number and array inputs have bounds
- [ ] No stack trace, SQL or exception message reaches a client, and no personal data, token or account number is logged
- [ ] Multi-step writes share one transaction, and uniqueness is enforced by the database
- [ ] Retrying the request is safe, or the report says it is not
- [ ] Existing operations are unchanged, and existing tests pass
- [ ] Docker-dependent tests ran: look for `Skipped` in the output, because they skip silently without Docker

### 7. Report

Keep it short: the endpoint and where it lives, files changed, test results as they were (including skipped tests), a
`curl` example, assumptions and additions to the contract, and concerns such as a missing idempotency key or missing
authentication. Do not commit unless asked.
