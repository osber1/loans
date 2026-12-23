package io.osvaldas.backoffice.infra.security

import static com.github.tomakehurst.wiremock.client.WireMock.get as stubGet
import static com.github.tomakehurst.wiremock.client.WireMock.okJson
import static com.github.tomakehurst.wiremock.client.WireMock.post as stubPost
import static io.osvaldas.api.clients.Status.ACTIVE
import static jakarta.servlet.DispatcherType.ERROR
import static org.springframework.http.HttpHeaders.ACCEPT
import static org.springframework.http.HttpHeaders.AUTHORIZATION
import static org.springframework.http.HttpHeaders.WWW_AUTHENTICATE
import static org.springframework.http.HttpMethod.DELETE
import static org.springframework.http.HttpMethod.GET
import static org.springframework.http.HttpMethod.POST
import static org.springframework.http.HttpMethod.PUT
import static org.springframework.http.HttpStatus.FORBIDDEN
import static org.springframework.http.HttpStatus.OK
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE
import static org.springframework.http.HttpStatus.UNAUTHORIZED
import static org.springframework.http.MediaType.APPLICATION_JSON
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup

import java.time.Instant

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.RequestPostProcessor
import org.springframework.web.context.WebApplicationContext

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.PlainJWT
import com.nimbusds.jwt.SignedJWT

import io.osvaldas.api.risk.validation.RiskValidationResponse
import io.osvaldas.backoffice.infra.rest.AbstractControllerSpec
import io.osvaldas.backoffice.repositories.entities.Client

@TestPropertySource(properties = 'spring.security.oauth2.resourceserver.jwt.jwk-set-uri=${risk.checker.url}/certs')
class SecuritySpec extends AbstractControllerSpec {

    static final String ISSUER = 'http://localhost:8180/realms/loans'

    static final String PROTECTED_URI = '/api/v1/clients'

    static final String PROBLEM_JSON = 'application/problem+json'

    static final String KEY_ID = 'key'

    static final RSAKey KEY = newKey(KEY_ID)

    static final Map<String, Object> ADMIN = [realm_access: [roles: ['admin']]]

    static final Map<String, Object> CLIENT = [realm_access: [roles: ['client']], preferred_username: CLIENT_ID]

    @Autowired
    WebApplicationContext context

    MockMvc anonymousMvc

    void setup() {
        anonymousMvc = webAppContextSetup(context).apply(springSecurity()).build()
        wireMock.stubFor(stubGet('/certs').willReturn(okJson(new JWKSet(KEY).toString())))
    }

    void 'should answer #status to a token with #roles'() {
        when:
            MockHttpServletResponse response = callWith(token(claims))
        then:
            response.status == status.value()
        where:
            roles                 | claims                                      || status
            'the admin role'      | ADMIN                                       || OK
            'admin among others'  | [realm_access: [roles: ['other', 'admin']]] || OK
            'another role'        | [realm_access: [roles: ['other']]]          || FORBIDDEN
            'the client role'     | CLIENT                                      || FORBIDDEN
            'no role in the list' | [realm_access: [roles: []]]                 || FORBIDDEN
            'no list of roles'    | [realm_access: [:]]                         || FORBIDDEN
            'no realm access'     | [:]                                         || FORBIDDEN
            'admin as a scope'    | [scope: 'admin']                            || FORBIDDEN
    }

    void 'should describe the missing role as a problem'() {
        when:
            MockHttpServletResponse response = callWith(token([:]))
        then:
            isProblem(response, FORBIDDEN)
            response.getHeader(WWW_AUTHENTICATE).startsWith('Bearer')
    }

    void 'should refuse a token that #reason'() {
        when:
            MockHttpServletResponse response = callWith(refusedToken)
        then:
            isProblem(response, UNAUTHORIZED)
            response.getHeader(WWW_AUTHENTICATE).contains('error="invalid_token"')
        where:
            reason                     | refusedToken
            'is expired'               | token(ADMIN + [exp: Instant.now().minusSeconds(120).epochSecond])
            'has another issuer'       | token(ADMIN + [iss: 'http://keycloak:8080/realms/loans'])
            'has no issuer'            | token(ADMIN + [iss: null])
            'is signed by another key' | token(ADMIN, newKey(KEY_ID))
            'has changed claims'       | withClaimsOf(token(ADMIN), token([:]))
            'is not signed'            | new PlainJWT(claims(ADMIN)).serialize()
            'is not a JWT'             | 'garbage'
            'has forbidden characters' | 'not a token'
    }

    void 'should ask for a token on #method #uri'() {
        when:
            MockHttpServletResponse response = callWithoutToken(method, uri)
        then:
            isProblem(response, UNAUTHORIZED)
            response.getHeader(WWW_AUTHENTICATE).startsWith('Bearer')
        where:
            method | uri
            GET    | PROTECTED_URI
            PUT    | PROTECTED_URI
            GET    | '/api/v1/clients/id'
            DELETE | '/api/v1/clients/id'
            POST   | '/api/v1/clients/id/login-email'
            GET    | '/api/v1/clients/status'
            DELETE | '/api/v1/clients/id/activation'
            GET    | '/api/v1/loans'
            POST   | '/api/v1/loans'
            POST   | '/api/v1/loans/extensions'
            GET    | '/api/v1/revisions/clients/id'
            GET    | '/error'
            GET    | '/unknown'
            GET    | '/application'
            GET    | '/login'
            POST   | '/login'
            POST   | '/logout'
    }

    void 'should let only clients use #method #path'() {
        given:
            Client client = clientRepository.save(buildClient(CLIENT_ID, [buildLoanWithoutId(100.0)] as Set, ACTIVE))
            String uri = path.replace('{loanId}', "${client.loans.first().id}")
            wireMock.stubFor(stubPost('/api/v1/validation')
                .willReturn(okJson(objectMapper.writeValueAsString(RiskValidationResponse.passed()))))
        expect:
            isProblem(callWithoutToken(method, uri), UNAUTHORIZED)
            isProblem(callWith(token(ADMIN), method, uri), FORBIDDEN)
            callWith(token(CLIENT), method, uri).status == OK.value()
        where:
            method | path
            GET    | '/api/v1/me'
            GET    | '/api/v1/me/loans'
            POST   | '/api/v1/me/loans'
            GET    | '/api/v1/me/loans/{loanId}'
            POST   | '/api/v1/me/loans/{loanId}/extensions'
    }

    void 'should refuse a client on #method #uri'() {
        given:
            clientRepository.save(activeClientWithId)
        expect:
            isProblem(callWith(token(CLIENT), method, uri), FORBIDDEN)
        where:
            method | uri
            GET    | PROTECTED_URI
            PUT    | PROTECTED_URI
            GET    | "/api/v1/clients/${CLIENT_ID}"
            DELETE | "/api/v1/clients/${CLIENT_ID}"
            GET    | '/api/v1/clients/status?status=ACTIVE'
            GET    | "/api/v1/loans?clientId=${CLIENT_ID}"
            POST   | "/api/v1/loans?clientId=${CLIENT_ID}"
            GET    | '/api/v1/loans/1'
            POST   | '/api/v1/loans/extensions?loanId=1'
            GET    | "/api/v1/revisions/clients/${CLIENT_ID}"
            GET    | "/api/v1/revisions/loans/${LOAN_ID}"
            GET    | '/api/v1/unknown'
    }

    void 'should answer a problem instead of a login page to a browser'() {
        when:
            MockHttpServletResponse response = anonymousMvc.perform(get('/unknown').header(ACCEPT, 'text/html'))
                .andReturn().response
        then:
            isProblem(response, UNAUTHORIZED)
    }

    void 'should not ask for a token on #method #uri'() {
        expect:
            !(callWithoutToken(method, uri).status in [UNAUTHORIZED.value(), FORBIDDEN.value()])
        where:
            method | uri
            POST   | '/api/v1/clients'
            GET    | '/api/v1/clients/id/activation?token=token'
            POST   | '/api/v1/clients/id/activation?token=token'
            GET    | '/swagger-ui.html'
            GET    | '/swagger-ui/index.html'
            GET    | '/swagger-ui/oauth2-redirect.html'
            GET    | '/v3/api-docs'
            GET    | '/v3/api-docs.yaml'
            GET    | '/v3/api-docs/swagger-config'
            GET    | '/login-demo.html'
            GET    | '/'
            GET    | '/app'
            GET    | '/app/'
            GET    | '/app/index.html'
            GET    | '/actuator'
            GET    | '/actuator/health'
            GET    | '/actuator/prometheus'
            POST   | '/actuator/loggers/io.osvaldas'
    }

    void 'should not ask for a token on the error dispatch'() {
        when:
            RequestPostProcessor errorDispatch = { call ->
                call.dispatcherType = ERROR
                call
            }
            MockHttpServletResponse response = anonymousMvc.perform(get('/error').with(errorDispatch))
                .andReturn().response
        then:
            !(response.status in [UNAUTHORIZED.value(), FORBIDDEN.value()])
    }

    void 'should answer that the service is unavailable when the keys of Keycloak cannot be fetched'() {
        given: 'a key that is not cached yet'
            wireMock.resetAll()
        when:
            MockHttpServletResponse response = callWith(token(ADMIN, newKey('new-key')))
        then:
            isProblem(response, SERVICE_UNAVAILABLE)
            response.getHeader(WWW_AUTHENTICATE) == null
    }

    void 'should tell the login demo page where Keycloak is'() {
        expect:
            readJson('/.well-known/oauth-protected-resource').authorization_servers == [ISSUER]
    }

    void 'should let Swagger UI log in with the code flow and PKCE'() {
        when:
            Map<String, ?> description = readJson('/v3/api-docs')
            String schemeName = description.security.first().keySet().first()
            Map<String, ?> scheme = description.components.securitySchemes[schemeName]
        then:
            scheme.type == 'oauth2'
            scheme.flows.keySet() == ['authorizationCode'] as Set
            scheme.flows.authorizationCode.authorizationUrl == "${ISSUER}/protocol/openid-connect/auth"
            scheme.flows.authorizationCode.tokenUrl == "${ISSUER}/protocol/openid-connect/token"
        and:
            readJson('/v3/api-docs/swagger-config').oauth2RedirectUrl ==
                'http://localhost:8080/swagger-ui/oauth2-redirect.html'
        and:
            String initializer = read('/swagger-ui/swagger-initializer.js')
            initializer.contains('"clientId":"loans-web"')
            initializer.contains('"usePkceWithAuthorizationCodeGrant":true')
            !initializer.contains('clientSecret')
    }

    private static RSAKey newKey(String id) {
        new RSAKeyGenerator(2048).keyID(id).generate()
    }

    private static String token(Map<String, Object> extraClaims, RSAKey key = KEY) {
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.keyID).build()
        SignedJWT jwt = new SignedJWT(header, claims(extraClaims))
        jwt.sign(new RSASSASigner(key))
        jwt.serialize()
    }

    private static JWTClaimsSet claims(Map<String, Object> extraClaims) {
        JWTClaimsSet.parse([sub: 'user', iss: ISSUER, exp: Instant.now().plusSeconds(300).epochSecond] + extraClaims)
    }

    private static String withClaimsOf(String claimsToken, String signedToken) {
        List<String> parts = signedToken.tokenize('.')
        [parts[0], claimsToken.tokenize('.')[1], parts[2]].join('.')
    }

    private boolean isProblem(MockHttpServletResponse response, HttpStatus status) {
        response.status == status.value() &&
            response.contentType.startsWith(PROBLEM_JSON) &&
            objectMapper.readValue(response.contentAsString, Map).status == status.value()
    }

    private MockHttpServletResponse callWith(String token, HttpMethod method = GET, String uri = PROTECTED_URI) {
        anonymousMvc.perform(request(method, uri)
            .header(AUTHORIZATION, "Bearer ${token}")
            .content(objectMapper.writeValueAsString(buildLoanRequest(100.00)))
            .contentType(APPLICATION_JSON))
            .andReturn().response
    }

    private MockHttpServletResponse callWithoutToken(HttpMethod method, String uri) {
        anonymousMvc.perform(request(method, uri)).andReturn().response
    }

    private Map<String, ?> readJson(String uri) {
        objectMapper.readValue(read(uri), Map)
    }

    private String read(String uri) {
        anonymousMvc.perform(get("http://localhost:8080${uri}")).andReturn().response.contentAsString
    }

}
