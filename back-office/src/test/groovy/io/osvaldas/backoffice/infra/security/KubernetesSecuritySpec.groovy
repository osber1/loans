package io.osvaldas.backoffice.infra.security

import static org.springframework.http.HttpHeaders.AUTHORIZATION
import static org.springframework.http.HttpStatus.OK
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.web.context.WebApplicationContext

import io.osvaldas.backoffice.infra.rest.AbstractControllerSpec

@ActiveProfiles('k8s')
class KubernetesSecuritySpec extends AbstractControllerSpec {

    @Autowired
    WebApplicationContext context

    void 'should not ask for a token when the authorization is #authorization'() {
        given:
            MockMvc anonymousMvc = webAppContextSetup(context).apply(springSecurity()).build()
        expect:
            anonymousMvc.perform(get('/api/v1/clients').header(AUTHORIZATION, authorization))
                .andReturn().response.status == OK.value()
        where:
            authorization << ['', 'Bearer ignored']
    }

}
