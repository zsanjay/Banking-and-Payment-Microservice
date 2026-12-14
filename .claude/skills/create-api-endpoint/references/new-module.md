# New submodule

Each service is a Maven module with its own spec, port, database and credentials. Use the newest existing service as the
template, and copy its files instead of writing them from memory, so versions and plugin options stay aligned.

For `payment-service`, with base package `com.zsanjay.banking.payment`:

1. **Root `pom.xml`**: add `<module>payment-service</module>`.
2. **`payment-service/pom.xml`**: copy a sibling's. Change `artifactId`, `name`, `inputSpec`, `apiPackage` and `modelPackage`,
   and keep the generator's `configOptions`. Drop dependencies the service does not need.
3. **`PaymentServiceApplication`** in the base package.
4. **`application.yml`**: the next free port (check every service), its own `spring.application.name`, and its own variable prefix
   (`PAYMENT_DB_HOST` ...). Never point it at another service's database.
5. **`docker-compose.yml`**: a `payment-db` service with its own volume, credentials and the next free host port, bound to
   `127.0.0.1` like the others.
6. **Spec** `src/main/resources/openapi/payment-service-api.yaml`: `info`, `servers` with the new port, the `Health` tag and
   `GET /api/v1/health`, copied from the sibling.
7. **Health controller and its test**, copied and repackaged, so the service can be probed like the others.

Run `mvn -pl payment-service -am verify` and `docker compose config -q` before adding the endpoint, so that a scaffolding mistake is not
mistaken for an endpoint bug.

Error handling and idempotency classes are copied into each service: services deploy independently, and a shared library
would couple their releases. Suggest one if the user minds the duplication, but do not create it unasked.

## New controller in an existing module

Declare a new tag in the spec, named after the controller without its suffix, then create the class in its own feature package.
