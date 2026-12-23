# Loans Application

## Status

![loans workflow](https://github.com/osber1/loans/actions/workflows/pipeline.yml/badge.svg)
[![codecov](https://codecov.io/gh/osber1/loans/branch/main/graph/badge.svg?token=2KOECLUD4M)](https://codecov.io/gh/osber1/loans)
[![sonarcloud](https://sonarcloud.io/api/project_badges/measure?project=osber1_loans&metric=sqale_rating)](https://sonarcloud.io/project/overview?id=osber1_loans)

A demo project for registering clients and lending them money. Docker Compose, Kubernetes, Vault and monitoring live in
[osber1/loans-infra](https://github.com/osber1/loans-infra), together with the links and logins for every UI.

> The open actuator endpoints and the demo credentials in the configuration are intentional, so the stack can be explored
> easily. Do not reuse them for anything real.

## Modules

| Module                 | Description                                                                            |
|------------------------|----------------------------------------------------------------------------------------|
| `back-office`          | Spring Boot application (port 8080): clients, loans, postpones and their change history |
| `client-web`           | React website for clients, built into the back-office and served under `/app/`         |
| `risk-checker`         | Spring Boot application (port 8081): validates loan requests for the back-office       |
| `notification-service` | Spring Boot application (port 8082): consumes RabbitMQ messages and sends emails       |
| `api`                  | Shared library: request/response DTOs, exceptions, validation annotations, utils       |
| `amqp`                 | Shared library: RabbitMQ configuration and message producer                            |
| `acceptance-tests`     | Cucumber end-to-end scenarios that run against a running back-office                   |

## Startup

You need Docker and Java 25. Gradle downloads Node for the website itself.

1) In the `scripts` folder of the infra repository run `./start-infra.sh` to start all dependencies.
2) Run `./gradlew bootRun --parallel` to start the three applications.

Then try it in [Swagger UI](http://localhost:8080/swagger-ui.html):

1) Select "Authorize" and log in as `admin` / `admin`. Leave the client secret empty. The login lasts 5 minutes.
2) Register a client, open the activation link from the email in [Mailpit](http://localhost:8025) and confirm the activation.
   A second email has a link to choose a password.
3) Take a loan.
4) Postpone the loan.

### Login

Back-office accepts only requests with a token from [Keycloak](http://localhost:8180) that has the `admin` role. Without a
valid token the answer is 401, without the role 403. `guest` / `guest` is a user without the role.

A client gets a login with the `client` role when they activate their account, and Keycloak emails them a link to choose a
password. The link works for 24 hours. `POST /api/v1/clients/{id}/login-email` sends it again, and creates the login if there is
none. It also switches a login back on. Changing or deleting a client also changes their login or switches it off, so all of this
needs Keycloak to be running. The email of a deleted client stays taken in Keycloak until staff change it with
`PUT /api/v1/clients`.

The addresses under `/api/v1/me` are for clients instead: they need the `client` role and an active client. A client sees
only their own details and loans there, and can take or postpone a loan. Sending one of those two requests again with the same
`Idempotency-Key` header gives the first result instead of another loan or postpone.

These work without a login: the website, registering a client, the activation pages, Swagger UI, `/login-demo.html` and the
actuator.

To see how a login with Keycloak works, open the [step by step login page](http://localhost:8080/login-demo.html).

## Build and test

```shell
./gradlew build                      # check + application jars
./gradlew check                      # tests, Checkstyle, CodeNarc, SpotBugs, JaCoCo coverage verification, website checks
./gradlew :back-office:test          # tests of a single module
./gradlew :back-office:bootRun       # run a single application
./gradlew bootBuildImage             # build the application images
```

The `back-office` and `notification-service` tests use Testcontainers, so Docker has to be running.

The images are named `osvasldas97/<module>:1.0-SNAPSHOT`. `DOCKERHUB_USERNAME` changes the user, and `--publishImage`
pushes them with `DOCKERHUB_USERNAME` and `DOCKERHUB_TOKEN`.

### Acceptance tests

The scenarios need the whole stack, so they are not part of `check` or CI. Start it (see the infra repository) and run:

```shell
./gradlew :acceptance-tests:acceptanceTest
```

| Gradle property          | Environment variable      | Default                 |
|--------------------------|---------------------------|-------------------------|
| `acceptance.baseUri`     | `ACCEPTANCE_BASE_URI`     | `http://localhost:8080` |
| `acceptance.mailpitUri`  | `ACCEPTANCE_MAILPIT_URI`  | `http://localhost:8025` |
| `acceptance.keycloakUri` | `ACCEPTANCE_KEYCLOAK_URI` | `http://localhost:8180` |

The HTML report is written to `acceptance-tests/build/reports/cucumber/cucumber.html`.

### Error Prone

[Error Prone](https://errorprone.info) and [Error Prone Support](https://error-prone.picnic.tech) run on every Java
compilation with the rules in `config/error-prone/rules.gradle` and **rewrite the sources in place**. Review and commit the
changes after a build: CI fails if its own build changes any file.

## CI

`.github/workflows/pipeline.yml` runs `./gradlew check sonar`, uploads coverage to Codecov and scans the repository with
Trivy. On `main` it also pushes the application images to Docker Hub. It needs the repository secrets `SONAR_TOKEN`,
`CODECOV_TOKEN`, `DOCKERHUB_USERNAME` and `DOCKERHUB_TOKEN`.
