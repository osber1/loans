package io.osvaldas.backoffice.infra.rest

import static org.springframework.http.HttpStatus.OK
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

import org.springframework.mock.web.MockHttpServletResponse

class LoginDemoPageSpec extends AbstractControllerSpec {

    void 'should serve the login demo page when Keycloak sends the browser back with a code'() {
        when:
            MockHttpServletResponse response = mockMvc.perform(get('/login-demo.html')
                .param('code', 'code')
                .param('state', 'state'))
                .andReturn().response
        then:
            response.status == OK.value()
            response.contentType.startsWith('text/html')
            response.contentAsString.contains('<title>Login step by step</title>')
    }

}
