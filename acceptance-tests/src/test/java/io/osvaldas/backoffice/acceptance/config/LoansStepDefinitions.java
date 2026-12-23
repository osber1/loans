package io.osvaldas.backoffice.acceptance.config;

import static io.osvaldas.backoffice.acceptance.config.Operations.buildLoanRequest;
import static io.osvaldas.backoffice.acceptance.config.Operations.buildRegisterClientRequest;
import static io.restassured.RestAssured.given;
import static java.math.BigDecimal.ZERO;
import static java.math.BigDecimal.valueOf;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.osvaldas.api.clients.ClientRegisterRequest;
import io.osvaldas.api.clients.ClientResponse;
import io.osvaldas.api.loans.LoanResponse;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

public class LoansStepDefinitions {

    private static final String BASE_URI = configured("acceptance.baseUri", "ACCEPTANCE_BASE_URI", "http://localhost:8080");

    private static final String MAILPIT_URI = configured("acceptance.mailpitUri", "ACCEPTANCE_MAILPIT_URI", "http://localhost:8025");

    private static final String KEYCLOAK_URI = configured("acceptance.keycloakUri", "ACCEPTANCE_KEYCLOAK_URI", "http://localhost:8180");

    private static final Pattern PASSWORD_LINK = Pattern.compile("/realms/loans/login-actions/action-token\\?key=");

    private static final int EMAIL_ATTEMPTS = 20;

    private static final long EMAIL_POLL_MILLIS = 500;

    private String clientId;

    private String clientEmail;

    private long loanId;

    @Given("client is registered")
    public void clientIsRegistered() {
        ClientRegisterRequest registerRequest = buildRegisterClientRequest();
        Response response = request()
            .body(registerRequest)
            .post("/api/v1/clients");

        responseSuccess(response);

        clientId = response.as(ClientResponse.class).id();
        clientEmail = registerRequest.email();
    }

    @Given("client is activated")
    public void clientIsActivated() {
        request()
            .queryParam("token", activationTokenFromEmail())
            .post("/api/v1/clients/{clientId}/activation", clientId)
            .then().assertThat().statusCode(200);
    }

    @Given("client gets an email to choose a password")
    public void clientGetsPasswordEmail() {
        findInEmail(PASSWORD_LINK, "password");
    }

    @When("loan is taken with amount {int}")
    public void loanIsTakenWithAmount(int amount) {
        adminRequest()
            .queryParam("clientId", clientId)
            .body(buildLoanRequest(valueOf(amount)))
            .post("/api/v1/loans")
            .then().assertThat().statusCode(200);
    }

    @Then("loan is given")
    public void loanIsGiven() {
        Response response = adminRequest()
            .queryParam("clientId", clientId)
            .get("/api/v1/loans");

        responseSuccess(response);

        LoanResponse loanResponse = firstLoan(response);

        loanId = loanResponse.id();
        assertThat(loanResponse.amount()).isNotEqualTo(ZERO);
    }

    @When("extension is taken")
    public void extensionIsTaken() {
        adminRequest()
            .queryParam("loanId", loanId)
            .post("/api/v1/loans/extensions")
            .then().assertThat().statusCode(200);
    }

    @Then("extension is given")
    public void extensionIsGiven() {
        Response response = adminRequest()
            .queryParam("clientId", clientId)
            .get("/api/v1/loans");

        responseSuccess(response);

        assertThat(firstLoan(response).loanPostpones()).isNotEmpty();
    }

    private LoanResponse firstLoan(Response response) {
        LoanResponse[] loans = response.as(LoanResponse[].class);
        assertThat(loans).as("loans of client %s", clientId).isNotEmpty();
        return loans[0];
    }

    private String activationTokenFromEmail() {
        return findInEmail(
            Pattern.compile("/clients/" + Pattern.quote(clientId) + "/activation\\?token=([\\w-]+)"), "activation").group(1);
    }

    private MatchResult findInEmail(Pattern link, String description) {
        for (int attempt = 0; attempt < EMAIL_ATTEMPTS; attempt++) {
            List<String> messageIds = given()
                .baseUri(MAILPIT_URI)
                .queryParam("query", "to:\"%s\"".formatted(clientEmail))
                .get("/api/v1/search")
                .jsonPath()
                .getList("messages.ID", String.class);
            for (String messageId : messageIds) {
                Matcher matcher = link.matcher(emailHtml(messageId));
                if (matcher.find()) {
                    return matcher;
                }
            }
            sleep();
        }
        throw new AssertionError("No %s email for %s found in %s".formatted(description, clientEmail, MAILPIT_URI));
    }

    private static String emailHtml(String messageId) {
        return given()
            .baseUri(MAILPIT_URI)
            .get("/api/v1/message/{messageId}", messageId)
            .jsonPath()
            .getString("HTML");
    }

    private static void sleep() {
        try {
            Thread.sleep(EMAIL_POLL_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static String configured(String property, String environmentVariable, String defaultValue) {
        String fromProperty = System.getProperty(property);
        if (fromProperty != null && !fromProperty.isBlank()) {
            return fromProperty;
        }
        String fromEnvironment = System.getenv(environmentVariable);
        if (fromEnvironment != null && !fromEnvironment.isBlank()) {
            return fromEnvironment;
        }
        return defaultValue;
    }

    private static RequestSpecification request() {
        return given()
            .header("Content-Type", "application/json")
            .baseUri(BASE_URI);
    }

    private static RequestSpecification adminRequest() {
        return request().auth().oauth2(adminToken());
    }

    private static String adminToken() {
        return given()
            .baseUri(KEYCLOAK_URI)
            .auth().preemptive().basic("acceptance-test", "acceptance-test-secret")
            .formParam("grant_type", "client_credentials")
            .post("/realms/loans/protocol/openid-connect/token")
            .then().assertThat().statusCode(200)
            .extract().path("access_token");
    }

    private static void responseSuccess(Response response) {
        response.then()
            .assertThat().statusCode(200);
    }
}
