# OpenAPI rules

Contents: operation, headers, schemas, responses and errors, example.

## Operation

- `operationId`: camelCase verb + noun, unique in the file (`createCustomer`). It becomes the Java method name.
- Exactly one tag, declared in the top-level `tags`. With `useTags`, a second tag generates a second interface that
  declares the same route.
- Include a `summary`, and a `description` for rules the schema cannot express ("email is unique, ignoring case").
- For paths you get to choose: `/api/v1/` + plural kebab-case nouns, with ids as path parameters.
- Collections need pagination (`limit` with a maximum, plus a cursor or page). An unbounded list is an outage in waiting.
- Adding an operation or an optional field is compatible. Removing or renaming a field, adding a required request
  field, or tightening a limit breaks clients; do not do that to an existing operation without the user's agreement.

## Headers

Declare request headers as `in: header` parameters under `components/parameters`, and `$ref` them so that operations share
one definition. Do not declare `Content-Type`, `Accept` or `Authorization` as parameters: OpenAPI ignores them there. Use the
`content` map and `securitySchemes` instead.

Constrain headers as you would body fields. A correlation id is written to logs, so give it a `maxLength` and a pattern such
as `^[A-Za-z0-9._-]+$`, which stops forged log lines.

## Schemas

- Name them `<Verb><Noun>Request` and `<Noun>Response`. Keep request and response separate, so that server-owned fields
  (`id`, `status`, `createdAt`) cannot be submitted.
- List `required` explicitly. When the user gives only sample JSON, infer types and treat every request field as required
  unless told otherwise, and say so in the report.
- Bound everything: `maxLength`, `minimum`/`maximum`, `maxItems`, matching the database column sizes.
- `minLength: 1` still accepts `"   "`. For text that must have content, add `pattern: '.*\S.*'`.
- Bean Validation matches a `pattern` against the whole string, while OpenAPI tools search within it. Write patterns that
  mean the same both ways, with `^...$`.
- Formats: `uuid`, `date`, `date-time` (UTC), `email`. Use `enum` for closed sets, as a named schema.
- **Money**: `type: number` without `format`, which generates `BigDecimal`. `format: double` or `float` loses cents. Pair it with
  a currency field (`pattern: '^[A-Z]{3}$'`). If the contract sends amounts as strings or minor units, keep that.
- Use realistic but invented `example` values, never real personal data.

## Responses and errors

| Code | Use |
|---|---|
| 200 / 201 / 202 / 204 | Read or update / created, with a `Location` header / accepted for later processing / no body |
| 400 | Malformed JSON, missing header, failed validation |
| 401 / 403 | Not authenticated / not allowed |
| 404 | The resource in the path does not exist |
| 409 | Valid request that clashes with current state: duplicate, wrong status, reused idempotency key |
| 422 | Business rule rejection, only if the contract uses it |
| 500 | Unexpected failure. Documented, but never thrown on purpose |

- If the user supplied error bodies, model exactly those. If the service already has an error schema that differs, use the
  supplied one for this endpoint and point out the inconsistency.
- Otherwise copy `assets/problem-components.yaml` into `components` (RFC 9457 problem details plus a stable `code`). Clients
  branch on `code`, so a message can be reworded without breaking them.
- Define error responses once under `components/responses` and `$ref` them.

## Example

```yaml
  /api/v1/customers:
    post:
      tags:
        - Customer
      operationId: createCustomer
      summary: Register a new customer
      parameters:
        - $ref: '#/components/parameters/IdempotencyKey'
      requestBody:
        required: true
        content:
          application/json:
            schema:
              $ref: '#/components/schemas/CreateCustomerRequest'
      responses:
        '201':
          description: The customer was created
          headers:
            Location:
              description: URL of the new customer
              schema:
                type: string
                format: uri-reference
          content:
            application/json:
              schema:
                $ref: '#/components/schemas/CustomerResponse'
        '400':
          $ref: '#/components/responses/BadRequest'
        '409':
          $ref: '#/components/responses/Conflict'
        '500':
          $ref: '#/components/responses/InternalServerError'
```
