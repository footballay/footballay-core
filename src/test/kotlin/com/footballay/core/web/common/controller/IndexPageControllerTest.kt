package com.footballay.core.web.common.controller

import com.footballay.core.config.AppEnvironmentVariable
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestTemplate

class IndexPageControllerTest {
    private val restTemplate = RestTemplate()
    private val server = MockRestServiceServer.bindTo(restTemplate).build()
    private val envVar = AppEnvironmentVariable().apply { setFOOTBALLAY_STATIC_DOMAIN("static.test") }
    private val controller = IndexPageController(restTemplate, envVar)

    @Test
    @DisplayName("static 서버에서 받은 메인 페이지를 HTML로 반환한다")
    fun returnsMainPageFromStaticServer() {
        val html = "<html>main</html>"
        server
            .expect(requestTo("https://static.test/footballay/mainpage/index.html"))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess(html, MediaType.TEXT_HTML))

        val response = controller.footballayIndexPage()

        assertThat(response.statusCode).isEqualTo(HttpStatus.OK)
        assertThat(response.headers.contentType).isEqualTo(MediaType("text", "html", Charsets.UTF_8))
        assertThat(response.body).isEqualTo(html)
        server.verify()
    }
}
