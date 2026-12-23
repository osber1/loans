package io.osvaldas.backoffice.infra.rest

import static org.springframework.http.HttpHeaders.CACHE_CONTROL
import static org.springframework.http.HttpStatus.FOUND
import static org.springframework.http.HttpStatus.OK
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

import org.springframework.mock.web.MockHttpServletResponse

class WebsiteSpec extends AbstractControllerSpec {

    void 'should redirect #uri to the website'() {
        when:
            MockHttpServletResponse response = read(uri)
        then:
            response.status == FOUND.value()
            response.redirectedUrl == '/app/'
        where:
            uri << ['/', '/app']
    }

    void 'should serve the website without letting the browser keep its page'() {
        when:
            MockHttpServletResponse response = readPage()
        then:
            response.status == OK.value()
            response.contentType.startsWith('text/html')
            response.contentAsString.contains('<div id="root">')
            response.getHeader(CACHE_CONTROL).contains('no-store')
    }

    void 'should let the browser keep the files with a hash in their name'() {
        given:
            List<String> files = readPage().contentAsString.findAll('/app/assets/[^"]+')
        expect:
            files.any { it.endsWith('.js') }
            files.any { it.endsWith('.css') }
            files.every {
                MockHttpServletResponse response = read(it)
                response.status == OK.value() &&
                    response.getHeader(CACHE_CONTROL) == 'max-age=31536000, public, immutable'
            }
    }

    private MockHttpServletResponse readPage() {
        read(read('/app/').forwardedUrl)
    }

    private MockHttpServletResponse read(String uri) {
        mockMvc.perform(get(uri)).andReturn().response
    }

}
