# CLAUDE.md

See [README.md](README.md) for the modules, startup and CI. The deployment setups are in
[osber1/loans-infra](https://github.com/osber1/loans-infra).

## Commands

* `./gradlew check` runs the tests and static checks. It needs Docker for Testcontainers.
* `./gradlew :back-office:test --tests '*ClientServiceSpec'` runs a single spec. In `back-office` even a unit spec needs Docker.
* `./gradlew :back-office:websiteCheck` runs the types, linter and tests of `client-web`; `npm run check` there does the same.
* `./gradlew :acceptance-tests:acceptanceTest` needs the whole stack running, so `check` skips it. Run it after changing an
  endpoint, the activation email or the messaging.

## Gotchas

* If Testcontainers can't find Docker because `/var/run/docker.sock` is missing, as with Rancher Desktop without admin access:

  ```shell
  export DOCKER_HOST=unix://$HOME/.rd/docker.sock TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
  ```

* Every Java compilation lets Error Prone rewrite the sources. Check `git diff` after a build and commit the result, or CI fails.
* The database schema comes only from Liquibase. Add a new `changeSet` with a rollback to
  `back-office/src/main/resources/db/changelog/db.changelog-master.xml`; never edit an existing one.
* The services don't declare RabbitMQ queues, exchanges or policies. They are defined in `loans-infra`, and
  `AbstractIntegrationSpec` in `notification-service` and `AbstractControllerSpec` in `back-office` repeat them.
* Emails go through the outbox (`NotificationOutboxService`), so a message is saved together with the client and sent afterwards.
* Test images (`SharedPostgres`, `AbstractControllerSpec`, `AbstractIntegrationSpec`) should match the versions in `loans-infra`.
* Only incoming HTTP requests start a trace, and actuator requests never do. This is set in `RequestTracingAutoConfiguration`
  in `api`.
* Settings for Docker and Kubernetes are in the `docker` and `k8s` profiles.

## Conventions

* Code is Java in `domain` (logic), `infra` (REST, configuration) and `repositories`. Shared DTOs and exceptions go in `api`.
* Tests are Spock specs in Groovy, named `*Spec`, and extend the module's `Abstract*Spec` where it fits.
* Throw a subclass of `ApiRequestException` for an error the client should see.
* Comment only the reason for something that isn't obvious. Don't restate the code.
* Library versions belong in `gradle/libs.versions.toml`.
* Keep PR descriptions to a few lines. PRs are squash-merged.
